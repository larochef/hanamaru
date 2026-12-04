package hanamaru.backend.models

import hanamaru.shared.ModelState
import hanamaru.shared.settings.*

import java.net.{ServerSocket, URI}
import java.net.http.{HttpClient, HttpRequest}
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.{Files, Path}
import java.time.Duration
import java.util.concurrent.TimeUnit
import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

import com.typesafe.scalalogging.Logger
import ox.discard

/** The tutor's model, served by `llama-server` (llama.cpp) as a process of its
  * own: launched as the backend starts, on a free port of this machine only,
  * watched until it answers, launched again if it stops, stopped with the
  * backend. What it writes goes to its log file, not to the backend's. The
  * server is the one set (`llama.server`), kept as it is; none set, the newest
  * of llama.cpp's builds (`builds`), fetched as the backend starts when a newer
  * one is published, the previous one serving when it cannot.
  */
final class LlamaServer(
    settings: LocalSettings,
    settingsFile: Path,
    huggingFace: HuggingFaceCache,
    builds: LlamaBuilds,
    logs: Path,
    http: HttpClient
) {
  private val logger = Logger("hanamaru.backend.models")

  private val defaultRepository = "unsloth/gemma-4-26b-a4b-it-GGUF"
  private val defaultFile = "gemma-4-26B-A4B-it-UD-Q4_K_XL.gguf"
  // the default model's multi-token prediction head, beside it
  private val defaultDraft = "MTP/mtp-gemma-4-26B-A4B-it-Q8_0.gguf"
  private val defaultContext = 16384
  private val alias = "tutor"
  private val readyTimeout = Duration.ofMinutes(5)
  private val attempts = 3
  private val pause = Duration.ofSeconds(5)
  // how long a newer build may take to come before the one here serves; with
  // none here, how long one may take at all
  private val updateWait = Duration.ofMinutes(1)
  private val firstBuildWait = Duration.ofMinutes(10)

  @volatile private var current: ModelState = ModelState.Starting
  @volatile private var process: Option[Process] = None
  @volatile private var stopping = false
  @volatile private var served: Option[URI] = None
  // the server launched last, and the model it serves
  @volatile private var launchedWith: Option[Path] = None
  @volatile private var servedModel: Option[Path] = None
  // the builds serving in turn, the newest first; asked to serve the newest
  // again (a newer one fetched)
  @volatile private var serving = false
  @volatile private var switching = false
  // the number of each server pinned, as it says it
  private val pinnedBuilds =
    scala.collection.concurrent.TrieMap[Path, Option[Int]]()

  def state: ModelState = current

  /** Where the model answers, once it is ready. */
  def uri: Option[URI] = served.filter(_ => current == ModelState.Ready)

  /** The name requests give the model. */
  def modelName: String = alias

  /** The model's file, as set or by default: what answers. */
  def modelFile: String =
    settings.get(LocalSettings.modelFile).getOrElse(defaultFile)

  private def log: Path = logs.resolve("llama-server.log")

  private def repository: String =
    settings.get(LocalSettings.modelRepository).getOrElse(defaultRepository)

  private def pinned: Option[Path] =
    settings.get(LocalSettings.llamaServer).map(Path.of(_))

  /** The llama.cpp build serving the tutor and where it comes from, and the
    * tutor's model, for the settings page.
    */
  def described: Settings =
    Settings(
      LlamaCpp(
        launchedWith.flatMap(buildOf),
        pinned.fold(LlamaSource.Kept)(path =>
          LlamaSource.Pinned(path.toString, settingsFile.toString)
        )
      ),
      TutorModel(
        repository,
        modelFile,
        draft.map(_.getFileName.toString),
        current
      )
    )

  // a build's number: by its folder when kept here, as it says it otherwise
  private def buildOf(server: Path): Option[Int] =
    Option(server.getParent)
      .flatMap(folder => LlamaBuilds.numberOf(folder.getFileName.toString))
      .orElse(pinnedBuilds.getOrElseUpdate(server, versionOf(server)))

  private def versionOf(server: Path): Option[Int] =
    try {
      val asked = ProcessBuilder(server.toString, "--version")
        .redirectErrorStream(true)
        .start()
      val said = String(asked.getInputStream.readAllBytes())
      asked.waitFor(10, TimeUnit.SECONDS).discard
      "build (\\d+)".r.findFirstMatchIn(said).flatMap(_.group(1).toIntOption)
    } catch { case NonFatal(_) => None }

  /** The newest llama.cpp build published, and whether it is newer than the one
    * serving; why none otherwise.
    */
  def latestRelease(): Either[String, LlamaRelease] =
    builds
      .latest()
      .map(release =>
        LlamaRelease(
          release.number,
          launchedWith.flatMap(buildOf).forall(_ < release.number)
        )
      )

  /** The newest llama.cpp build fetched and serving the tutor from now on (its
    * server launched again on it); nothing done when the server is pinned.
    */
  def updateLlamaCpp(): Either[String, LlamaUpdate] = synchronized {
    pinned match {
      case Some(path) =>
        Right(LlamaUpdate.Pinned(path.toString, settingsFile.toString))
      case None =>
        builds.update().flatMap {
          case Some(build) =>
            logger.info(s"llama.cpp b${build.number} fetched, as asked")
            servedModel.foreach { model =>
              if (serving) {
                switching = true
                process.foreach(_.destroy())
              } else
                Thread.ofVirtual().start(() => servedInTurn(model)).discard
            }
            Right(LlamaUpdate.Updated(build.number))
          case None =>
            builds.installed.headOption
              .map(newest => LlamaUpdate.UpToDate(newest.number))
              .toRight("no llama.cpp build here")
        }
    }
  }

  // the model's multi-token prediction head, as set, or the default model's;
  // none when it is not in the cache
  private def draft: Option[Path] = {
    settings
      .get(LocalSettings.modelDraft)
      .orElse(
        Option.when(
          repository == defaultRepository && modelFile == defaultFile
        )(
          defaultDraft
        )
      )
      .flatMap(huggingFace.file(repository, _))
  }

  /** Launches the server and keeps it running until `stop`; returns when it
    * cannot be launched, or has failed too many times in a row. Without the
    * model, nothing is fetched or launched.
    */
  def run(): Unit = {
    val name = modelFile
    (
      huggingFace.file(repository, name),
      settings.get(LocalSettings.llamaServer)
    ) match {
      case (None, _) =>
        current = ModelState.ModelMissing(s"$repository/$name")
        logger.info(
          s"No tutor model: $repository/$name is not in the Hugging Face cache"
        )
      case (_, Some(executable)) if !Files.isExecutable(Path.of(executable)) =>
        current = ModelState.Failed(s"$executable is not an executable file")
      case (Some(model), Some(executable)) =>
        servedModel = Some(model)
        supervised(Path.of(executable), model).discard
      case (Some(model), None) =>
        servedByBuilds(model)
    }
  }

  // the newest build, fetched first when a newer one is published; the
  // previous one when it cannot serve the model, the newest then blamed
  private def servedByBuilds(model: Path): Unit = {
    current = ModelState.Starting
    val updating = Thread.ofVirtual().start(() => updated())
    val waited = if (builds.installed.isEmpty) firstBuildWait else updateWait
    if (!updating.join(waited))
      logger.warn(
        "A newer llama.cpp build is still being fetched: the next start uses it"
      )
    servedInTurn(model)
  }

  // the newest build serving, the previous one when it cannot, the newest
  // then blamed; again from the newest when a newer one is fetched
  private def servedInTurn(model: Path): Unit = {
    serving = true
    servedModel = Some(model)
    try {
      var again = true
      while (again && !stopping) {
        switching = false
        builds.installed match {
          case Nil =>
            current = ModelState.Failed("no llama.cpp build could be fetched")
          case newest :: rest =>
            val served = supervised(newest.server, model)
            rest.headOption
              .filter(_ => !served && !stopping && !switching)
              .foreach { previous =>
                logger.warn(
                  s"llama.cpp b${newest.number} could not serve the model: b${previous.number} serves it"
                )
                supervised(
                  previous.server,
                  model,
                  onReady = () => builds.failed(newest)
                ).discard
              }
        }
        again = switching
      }
    } finally serving = false
  }

  private def updated(): Unit = builds.update() match {
    case Right(Some(build)) =>
      logger.info(s"llama.cpp b${build.number} fetched")
    case Right(None)  => ()
    case Left(reason) =>
      logger.warn(s"No newer llama.cpp build fetched: $reason")
  }

  def stop(): Unit = {
    stopping = true
    process.foreach { running =>
      running.destroy()
      if (!running.waitFor(10, TimeUnit.SECONDS)) {
        running.destroyForcibly()
      }
    }
  }

  // launched again after each stop it did not ask for, until it fails too
  // often in a row; whether it was ever ready (`onReady` told the first time)
  private def supervised(
      executable: Path,
      model: Path,
      onReady: () => Unit = () => ()
  ): Boolean = {
    var ready = false
    var failures = 0
    var going = true
    while (going && !stopping && !switching) {
      val outcome =
        try
          launched(
            executable,
            model,
            () => {
              if (!ready) onReady()
              ready = true
            }
          )
        catch {
          case NonFatal(error) =>
            Left(Option(error.getMessage).getOrElse(error.toString))
        }
      if (!stopping && !switching) {
        val failed = outcome.isLeft
        val reason = outcome.left.toOption.getOrElse("it stopped")
        if (failed && failures + 1 >= attempts) {
          current = ModelState.Failed(reason)
          logger.warn(
            s"The tutor model could not be served: $reason (see $log)"
          )
          going = false
        } else {
          current = ModelState.Starting
          logger.warn(s"The tutor model stopped: $reason; launching it again")
          Thread.sleep(pause.toMillis)
          failures = if (failed) failures + 1 else 0
        }
      }
    }
    ready
  }

  // Runs one server until it stops: Left when it never became ready.
  private def launched(
      executable: Path,
      model: Path,
      onReady: () => Unit
  ): Either[String, Unit] = {
    val port = freePort()
    val context = settings
      .get(LocalSettings.modelContext)
      .flatMap(_.toIntOption)
      .getOrElse(defaultContext)
    current = ModelState.Starting
    launchedWith = Some(executable)
    val started = System.nanoTime()
    val running = ProcessBuilder(
      LlamaServer
        .command(executable, model, draft, port, context, alias)
        .asJava
    ).redirectErrorStream(true)
      .redirectOutput(log.toFile)
      .start()
    process = Some(running)
    val uri = URI.create(s"http://127.0.0.1:$port")
    if (awaitReady(running, uri)) {
      served = Some(uri)
      current = ModelState.Ready
      onReady()
      val seconds = (System.nanoTime() - started) / 1e9
      val predicting = if (draft.nonEmpty) ", with its MTP head" else ""
      logger.info(
        f"Tutor model ready in $seconds%.1f s: ${model.getFileName}$predicting (${executable.getParent.getFileName})"
      )
      running.waitFor()
      served = None
      Right(())
    } else {
      running.destroyForcibly()
      Left(lastLine().getOrElse("it did not become ready"))
    }
  }

  private def awaitReady(running: Process, uri: URI): Boolean = {
    val deadline = System.nanoTime() + readyTimeout.toNanos
    val health = HttpRequest.newBuilder(uri.resolve("/health")).GET().build()
    def answers =
      try http.send(health, BodyHandlers.discarding()).statusCode() == 200
      catch { case NonFatal(_) => false }
    var ready = false
    while (
      !ready && running.isAlive && !stopping && System.nanoTime() < deadline
    ) {
      ready = answers
      if (!ready) Thread.sleep(500)
    }
    ready
  }

  private def lastLine(): Option[String] =
    Option
      .when(Files.exists(log))(Files.readAllLines(log))
      .flatMap(lines =>
        lines
          .toArray(Array.empty[String])
          .reverseIterator
          .map(_.trim)
          .find(_.nonEmpty)
      )

  private def freePort(): Int = Using.resource(ServerSocket(0))(_.getLocalPort)
}

object LlamaServer {

  /** How `llama-server` is launched: the model (and its multi-token prediction
    * head, `draft`, when there is one) on this machine only, at `port`.
    */
  def command(
      executable: Path,
      model: Path,
      draft: Option[Path],
      port: Int,
      context: Int,
      alias: String
  ): List[String] =
    List(
      executable.toString,
      "--model",
      model.toString,
      "--host",
      "127.0.0.1",
      "--port",
      port.toString,
      "--alias",
      alias,
      // every layer on the GPU, one request at a time
      "--gpu-layers",
      "999",
      "--parallel",
      "1",
      "--ctx-size",
      context.toString,
      // answers are read by the backend: no thinking aloud before them
      "--reasoning",
      "off",
      "--no-webui"
    ) ++ draft.toList.flatMap(head =>
      // the next token guessed by the head, checked by the model: about a
      // third faster for Gemma 4 (48 to 65 tokens a second), more tokens
      // guessed at once being taken less often
      List(
        "--spec-type",
        "draft-mtp",
        "--model-draft",
        head.toString,
        "--spec-draft-n-max",
        "1"
      )
    )
}
