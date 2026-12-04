package hanamaru.backend.models

import hanamaru.backend.reference.Download

import java.io.IOException
import java.net.URI
import java.net.http.{HttpClient, HttpRequest}
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.*
import java.time.Duration
import java.util.Comparator
import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

import com.github.plokhotnyuk.jsoniter_scala.core.*
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker

/** The builds of llama.cpp's `llama-server` kept for this machine (`folder`),
  * as llama.cpp publishes them: its Vulkan build for Linux on x64, one a
  * commit. The newest published is fetched when it is not here yet, checked by
  * the SHA-256 GitHub gives (which guards against a broken download, not
  * against what was published), unpacked beside the others and moved into place
  * whole. The two newest are kept: the previous one serves when the newest
  * cannot, and a build that could not serve a model the previous one served is
  * never used or fetched again. The builds are listed at `releases`.
  */
final class LlamaBuilds(
    folder: Path,
    http: HttpClient,
    download: Download,
    releases: URI = LlamaBuilds.published
) {
  import LlamaBuilds.*

  private val failedFile = folder.resolve("failed")

  /** The builds here that can be used, the newest first. */
  def installed: List[Build] =
    if (!Files.isDirectory(folder)) Nil
    else
      Using
        .resource(Files.list(folder))(_.iterator().asScala.toList)
        .flatMap(path => numberOf(path.getFileName.toString).map(_ -> path))
        .map((number, path) => Build(number, path.resolve("llama-server")))
        .filter(build => Files.isExecutable(build.server))
        .filterNot(build => failedNumbers(build.number))
        .sortBy(-_.number)

  /** A build that could not serve a model its previous one served: never used,
    * nor fetched, again.
    */
  def failed(build: Build): Unit = {
    Files.createDirectories(folder)
    Files.writeString(
      failedFile,
      (failedNumbers + build.number).toList.sorted.mkString("\n") + "\n"
    )
  }

  private def failedNumbers: Set[Int] =
    if (!Files.exists(failedFile)) Set.empty
    else
      Files.readAllLines(failedFile).asScala.flatMap(_.trim.toIntOption).toSet

  /** The newest build published (`releases`); why none otherwise. */
  def latest(): Either[String, Release] =
    try {
      val response = http.send(
        HttpRequest
          .newBuilder(releases)
          .timeout(Duration.ofSeconds(15))
          .header("Accept", "application/vnd.github+json")
          .header("User-Agent", "hanamaru")
          .GET()
          .build(),
        BodyHandlers.ofString()
      )
      response.statusCode() match {
        case 200 =>
          newest(response.body())
            .toRight("no build of llama.cpp for Vulkan published")
        // GitHub answers so few requests an hour without an account
        case 403 | 429 =>
          Left(
            "GitHub refuses to answer for now (too many requests): try again in an hour"
          )
        case status => Left(s"$releases answered $status")
      }
    } catch {
      case NonFatal(error) =>
        Left(Option(error.getMessage).getOrElse(error.toString))
    }

  /** The newest build published, fetched when it is newer than every build here
    * (or failed): the one fetched, none when there was nothing newer; why not
    * otherwise.
    */
  def update(): Either[String, Option[Build]] =
    latest().flatMap { release =>
      if (
        (installed.map(_.number) ++ failedNumbers).exists(_ >= release.number)
      )
        Right(None)
      else
        try {
          val build = installedFrom(release)
          pruned()
          Right(Some(build))
        } catch {
          case NonFatal(error) =>
            Left(Option(error.getMessage).getOrElse(error.toString))
        }
    }

  // downloaded, checked, unpacked beside the others, and moved into place
  private def installedFrom(release: Release): Build = {
    Files.createDirectories(folder)
    val archive = folder.resolve(s"b${release.number}.tar.gz")
    val unpacked = Files.createTempDirectory(folder, s"b${release.number}-")
    try {
      download.fetched(release.uri, Some(release.sha256), archive)
      // its libraries are linked to each other by symbolic links, which the
      // system's tar keeps
      val tar = ProcessBuilder(
        "tar",
        "-xzf",
        archive.toString,
        "-C",
        unpacked.toString
      ).redirectErrorStream(true).start()
      val said = String(tar.getInputStream.readAllBytes()).trim
      if (tar.waitFor() != 0) throw IOException(s"tar failed: $said")
      val inside = unpacked.resolve(s"llama-b${release.number}")
      if (!Files.isExecutable(inside.resolve("llama-server")))
        throw IOException(s"no llama-server in ${release.uri}")
      val target = folder.resolve(nameOf(release.number))
      Files.move(inside, target, StandardCopyOption.ATOMIC_MOVE)
      Build(release.number, target.resolve("llama-server"))
    } finally {
      deleted(unpacked)
      Files.deleteIfExists(archive)
    }
  }

  // the two newest kept, the others (failed ones too) taken away
  private def pruned(): Unit = {
    val kept = installed.take(2).map(_.server.getParent).toSet
    Using
      .resource(Files.list(folder))(_.iterator().asScala.toList)
      .filter(path => numberOf(path.getFileName.toString).nonEmpty)
      .filterNot(kept)
      .foreach(deleted)
  }

  private def deleted(path: Path): Unit =
    if (Files.exists(path))
      Using
        .resource(Files.walk(path))(
          _.sorted(Comparator.reverseOrder()).iterator().asScala.toList
        )
        .foreach(Files.deleteIfExists)
}

object LlamaBuilds {

  /** A build here, by its number, and its server. */
  final case class Build(number: Int, server: Path)

  /** A build published: its number, its archive and the archive's SHA-256. */
  final case class Release(number: Int, uri: URI, sha256: String)

  /** Where llama.cpp's releases are listed, the newest first. */
  val published: URI =
    URI.create("https://api.github.com/repos/ggml-org/llama.cpp/releases")

  private val buildName = "b(\\d+)-vulkan".r
  private val tagName = "b(\\d+)".r

  private def nameOf(number: Int): String = s"b$number-vulkan"

  /** The number of a build kept here, by its folder's name. */
  def numberOf(name: String): Option[Int] = name match {
    case buildName(number) => number.toIntOption
    case _                 => None
  }

  final private case class Asset(
      name: String,
      browser_download_url: String,
      digest: Option[String] = None
  )
  final private case class Published(tag_name: String, assets: List[Asset])

  private given JsonValueCodec[List[Published]] = JsonCodecMaker.make

  /** The newest build listed (`json`, as GitHub lists releases) whose Vulkan
    * archive for Linux on x64 is there with its SHA-256: a release is listed
    * before its archives are all uploaded, and the newest release may be no
    * build at all (a version tag).
    */
  def newest(json: String): Option[Release] =
    readFromString[List[Published]](json)
      .flatMap(published =>
        published.tag_name match {
          case tagName(number) =>
            for {
              build <- number.toIntOption
              asset <- published.assets.find(
                _.name == s"llama-b$build-bin-ubuntu-vulkan-x64.tar.gz"
              )
              sha256 <- asset.digest
                .filter(_.startsWith("sha256:"))
                .map(_.stripPrefix("sha256:"))
            } yield Release(
              build,
              URI.create(asset.browser_download_url),
              sha256
            )
          case _ => None
        }
      )
      .maxByOption(_.number)
}
