package hanamaru.backend.models

import java.nio.file.Path
import java.util.concurrent.TimeUnit
import scala.util.control.NonFatal

import ox.discard

/** The memory of this machine's graphics card, in MiB, as llama.cpp sees it: on
  * a computer whose memory is shared with its GPU, the system's own figures say
  * much less than it can use.
  */
object GpuMemory {

  /** The memory `server` can use, none without a GPU; why it is not known
    * otherwise.
    */
  def seenBy(server: Path): Either[String, Option[Int]] =
    try {
      // the more it says, the better: whether a GPU has a memory of its own is
      // among the details
      val asked =
        ProcessBuilder(server.toString, "-lv", "5", "--list-devices")
          .redirectErrorStream(true)
          .start()
      val said = String(asked.getInputStream.readAllBytes())
      asked.waitFor(10, TimeUnit.SECONDS).discard
      read(said)
    } catch {
      case NonFatal(error) =>
        Left(Option(error.getMessage).getOrElse(error.toString))
    }

  private val device = """\s*Vulkan(\d+): .*\((\d+) MiB, \d+ MiB free\)\s*""".r
  private val shared = """ggml_vulkan: (\d+) = .*\| uma: 1 \|""".r

  /** The memory of the GPU the model would run on, from what llama.cpp says: a
    * card with a memory of its own before the processor's GPU, then the one
    * with the most.
    */
  def read(said: String): Either[String, Option[Int]] = {
    val lines = said.linesIterator.toList
    val listed =
      lines.dropWhile(_.trim != "Available devices:").drop(1)
    val sharing =
      lines.flatMap(shared.findFirstMatchIn(_)).map(_.group(1)).toSet
    val gpus = listed.collect { case device(number, mib) =>
      (!sharing(number), mib.toInt)
    }
    if (gpus.nonEmpty) Right(gpus.maxOption.map(_._2))
    else if (listed.exists(_.trim == "(none)")) Right(None)
    else Left("llama.cpp does not say which GPU it sees")
  }
}
