package hanamaru.shared.settings

import hanamaru.shared.ModelState

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import sttp.tapir.Schema

/** Where the tutor's server comes from: kept up to date by Hanamaru, or pinned
  * in the settings file (`file`) to a build of one's own (`path`).
  */
enum LlamaSource {
  case Kept
  case Pinned(path: String, file: String)
}

/** The llama.cpp build serving the tutor (none while none serves, or its number
  * unknown), and where it comes from.
  */
final case class LlamaCpp(build: Option[Int], source: LlamaSource)

/** The tutor's model: its Hugging Face repository and file, its multi-token
  * prediction head if it has one, and where it stands.
  */
final case class TutorModel(
    repository: String,
    file: String,
    mtp: Option[String],
    state: ModelState
)

/** What the settings page shows. */
final case class Settings(llamaCpp: LlamaCpp, model: TutorModel)

/** The newest llama.cpp build published, and whether it is newer than the one
  * serving.
  */
final case class LlamaRelease(build: Int, newer: Boolean)

/** What asking for the newest llama.cpp build did: nothing newer, or fetched
  * and serving the tutor from now on, or nothing when the server is pinned.
  */
enum LlamaUpdate {
  case UpToDate(build: Int)
  case Updated(build: Int)
  case Pinned(path: String, file: String)
}

object LlamaSource {
  given Schema[LlamaSource] = Schema.derived
}

object LlamaCpp {
  given Schema[LlamaCpp] = Schema.derived
}

object TutorModel {
  given Schema[TutorModel] = Schema.derived
}

object Settings {
  given JsonValueCodec[Settings] = JsonCodecMaker.make
  given Schema[Settings] = Schema.derived
}

object LlamaRelease {
  given JsonValueCodec[LlamaRelease] = JsonCodecMaker.make
  given Schema[LlamaRelease] = Schema.derived
}

object LlamaUpdate {
  given JsonValueCodec[LlamaUpdate] = JsonCodecMaker.make
  given Schema[LlamaUpdate] = Schema.derived
}
