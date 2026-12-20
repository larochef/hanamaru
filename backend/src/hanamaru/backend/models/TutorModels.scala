package hanamaru.backend.models

/** A model the tutor can be: its file and its multi-token prediction head in a
  * Hugging Face repository, and the tokens of context it is given.
  */
final case class ModelChoice(
    repository: String,
    file: String,
    draft: Option[String],
    context: Int = 16384
)

/** The models Hanamaru chooses from, by the memory of the graphics card: the
  * best tutor that fits whole in it, beside what the screen takes. A model
  * partly in the computer's memory would be too slow to answer the learner.
  */
object TutorModels {

  /** The models with the memory (MiB) a card is to have for each, the best
    * first: for cards sold with 20, 16 and 8 GB, which say a little less. On
    * the card, they take about 17, 14.3 and 5.8 GiB.
    */
  private val byMemory: List[(Int, ModelChoice)] = List(
    19500 -> gemma26B("UD-Q4_K_XL"),
    15000 -> gemma26B("UD-IQ4_XS"),
    7500 -> ModelChoice(
      "unsloth/gemma-4-12b-it-GGUF",
      "gemma-4-12b-it-UD-IQ3_XXS.gguf",
      Some("MTP/mtp-gemma-4-12b-it-Q8_0.gguf"),
      context = 8192
    )
  )

  /** The best tutor there is: the one chosen when the memory is not known. */
  val best: ModelChoice = byMemory.head._2

  /** The best tutor for a card of `memory` MiB; none when it is too small. */
  def fitting(memory: Int): Option[ModelChoice] =
    byMemory.collectFirst { case (needed, model) if memory >= needed => model }

  /** The multi-token prediction head of a model Hanamaru knows. */
  def headOf(repository: String, file: String): Option[String] =
    byMemory
      .map(_._2)
      .find(model => model.repository == repository && model.file == file)
      .flatMap(_.draft)

  private def gemma26B(quantised: String): ModelChoice = ModelChoice(
    "unsloth/gemma-4-26b-a4b-it-GGUF",
    s"gemma-4-26B-A4B-it-$quantised.gguf",
    Some("MTP/mtp-gemma-4-26B-A4B-it-Q8_0.gguf")
  )
}
