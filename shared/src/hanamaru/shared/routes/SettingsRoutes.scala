package hanamaru.shared.routes

import hanamaru.shared.settings.*

import sttp.tapir.*
import sttp.tapir.json.jsoniter.*

object SettingsRoutes {

  /** The llama.cpp build serving the tutor, and the tutor's model. */
  val settings: PublicEndpoint[Unit, String, Settings, Any] =
    Routes.baseRoute.get
      .in("settings")
      .errorOut(Routes.refused)
      .out(jsonBody[Settings])

  /** The newest llama.cpp build published on GitHub. */
  val latestLlamaCpp: PublicEndpoint[Unit, String, LlamaRelease, Any] =
    Routes.baseRoute.get
      .in("settings" / "llama-cpp" / "latest")
      .errorOut(Routes.refused)
      .out(jsonBody[LlamaRelease])

  /** The newest llama.cpp build fetched, and serving the tutor from then on. */
  val updateLlamaCpp: PublicEndpoint[Unit, String, LlamaUpdate, Any] =
    Routes.baseRoute.post
      .in("settings" / "llama-cpp" / "update")
      .errorOut(Routes.refused)
      .out(jsonBody[LlamaUpdate])
}
