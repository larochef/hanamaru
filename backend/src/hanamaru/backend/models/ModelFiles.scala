package hanamaru.backend.models

import hanamaru.backend.reference.Download

import java.io.IOException
import java.net.URI
import java.net.http.{HttpClient, HttpRequest}
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.*
import java.time.Duration
import scala.util.Using
import scala.util.control.NonFatal

import com.github.plokhotnyuk.jsoniter_scala.core.*
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker

/** The files of the models Hanamaru runs, in the Hugging Face cache of this
  * machine, which its applications share, so that such large files (17 GB) are
  * there once; fetched into it from Hugging Face (`hub`) when they are missing.
  * A file half fetched is gone on with, not begun again, and checked whole by
  * the SHA-256 Hugging Face gives.
  */
final class ModelFiles(
    huggingFace: HuggingFaceCache,
    http: HttpClient,
    hub: URI = ModelFiles.huggingFaceHub,
    pause: Duration = Duration.ofSeconds(5)
) {
  import ModelFiles.*

  // tries in a row that bring nothing more before a file is given up
  private val attempts = 5

  /** A repository's file on this machine, when it is there whole. */
  def file(repository: String, name: String): Option[Path] =
    huggingFace.file(repository, name)

  /** A repository's file, fetched when it is not here: `progress` is told the
    * percentage that is, now and then; why it could not be otherwise.
    */
  def fetched(
      repository: String,
      name: String,
      progress: Int => Unit
  ): Either[String, Path] =
    file(repository, name).map(Right(_)).getOrElse {
      try
        for {
          commit <- asked[Revision](
            s"/api/models/${inUri(repository)}/revision/main"
          )
            .map(_.sha)
          listed <- published(repository, commit, name)
          _ <- contentFetched(repository, commit, name, listed, progress)
        } yield huggingFace.placed(repository, commit, name, listed.sha256)
      catch {
        case NonFatal(error) =>
          Left(
            s"$name could not be fetched from $hub: ${Option(error.getMessage)
                .getOrElse(error.toString)}"
          )
      }
    }

  // the file's content in the cache, checked; there already when another
  // commit has the same
  private def contentFetched(
      repository: String,
      commit: String,
      name: String,
      listed: Listed,
      progress: Int => Unit
  ): Either[String, Unit] = {
    val content = huggingFace.content(repository, listed.sha256)
    val partial = huggingFace.incomplete(repository, listed.sha256)
    Files.createDirectories(content.getParent)
    val missing = listed.size - sizeOf(partial)
    val free = Files.getFileStore(content.getParent).getUsableSpace
    if (Files.exists(content)) Right(())
    else if (free < missing)
      Left(s"$name needs ${inGigabytes(missing)}, ${inGigabytes(free)} free")
    else {
      val from =
        hub.resolve(s"/${inUri(repository)}/resolve/$commit/${inUri(name)}")
      whole(from, partial, listed.size, progress)
      if (Download.sha256Of(partial) != listed.sha256) {
        Files.deleteIfExists(partial)
        Left(s"$name was not fetched as published: its SHA-256 differs")
      } else {
        Files.move(partial, content, StandardCopyOption.ATOMIC_MOVE)
        Right(())
      }
    }
  }

  // the file as Hugging Face lists it: its size and its SHA-256
  private def published(
      repository: String,
      commit: String,
      name: String
  ): Either[String, Listed] = {
    val inside = name.split('/').dropRight(1).map("/" + _).mkString
    asked[List[ListedEntry]](
      s"/api/models/${inUri(repository)}/tree/$commit${inUri(inside)}"
    ).flatMap(
      _.collectFirst { case ListedEntry(`name`, size, Some(lfs)) =>
        Listed(size, lfs.oid)
      }.toRight(s"$repository has no file $name")
    )
  }

  private def asked[A: JsonValueCodec](path: String): Either[String, A] = {
    val response = http.send(
      HttpRequest
        .newBuilder(hub.resolve(path))
        .timeout(answerTimeout)
        .GET()
        .build(),
      BodyHandlers.ofByteArray()
    )
    if (response.statusCode() == 200) Right(readFromArray[A](response.body()))
    else Left(s"${hub.resolve(path)} answered ${response.statusCode()}")
  }

  // the file fetched to its end, taken up again where it stopped when the
  // connection is lost
  private def whole(
      from: URI,
      partial: Path,
      size: Long,
      progress: Int => Unit
  ): Unit = {
    var failures = 0
    while (sizeOf(partial) < size) {
      val before = sizeOf(partial)
      try rest(from, partial, size, progress)
      catch {
        case lost: IOException =>
          failures = if (sizeOf(partial) > before) 1 else failures + 1
          if (failures >= attempts) throw lost
          Thread.sleep(pause.toMillis)
      }
    }
  }

  private def rest(
      from: URI,
      partial: Path,
      size: Long,
      progress: Int => Unit
  ): Unit = {
    val have = sizeOf(partial)
    val response = http.send(
      HttpRequest
        .newBuilder(from)
        .timeout(answerTimeout)
        .header("Range", s"bytes=$have-")
        .GET()
        .build(),
      BodyHandlers.ofInputStream()
    )
    Using.resource(response.body()) { input =>
      // 200: the range not understood, the file given from its start
      val resumed = response.statusCode() == 206
      if (!resumed && response.statusCode() != 200)
        throw IOException(s"$from answered ${response.statusCode()}")
      val how =
        if (resumed) StandardOpenOption.APPEND
        else StandardOpenOption.TRUNCATE_EXISTING
      Using.resource(
        Files.newOutputStream(
          partial,
          StandardOpenOption.CREATE,
          StandardOpenOption.WRITE,
          how
        )
      ) { output =>
        val buffer = new Array[Byte](1 << 20)
        var written = if (resumed) have else 0L
        var read = input.read(buffer)
        while (read >= 0) {
          output.write(buffer, 0, read)
          written += read
          progress((written * 100 / size).toInt)
          read = input.read(buffer)
        }
        if (written < size) throw IOException(s"$from stopped before its end")
        if (written > size) throw IOException(s"$from is longer than published")
      }
    }
  }

  private def sizeOf(file: Path): Long =
    if (Files.exists(file)) Files.size(file) else 0

  private def inUri(path: String): String = path.replace(" ", "%20")

  private def inGigabytes(bytes: Long): String = f"${bytes / 1e9}%.1f GB"
}

object ModelFiles {
  val huggingFaceHub: URI = URI.create("https://huggingface.co")

  // for an answer to begin, not for the file to come
  private val answerTimeout = Duration.ofSeconds(30)

  /** A large file's content, as Hugging Face names it: by its SHA-256. */
  final case class Lfs(oid: String)

  /** A file or folder of a repository, as Hugging Face lists them. */
  final case class ListedEntry(path: String, size: Long, lfs: Option[Lfs])

  /** A file as published. */
  final case class Listed(size: Long, sha256: String)

  /** Where a branch of a repository stands: its commit. */
  final case class Revision(sha: String)

  given JsonValueCodec[Revision] = JsonCodecMaker.make

  given JsonValueCodec[List[ListedEntry]] = JsonCodecMaker.make
}
