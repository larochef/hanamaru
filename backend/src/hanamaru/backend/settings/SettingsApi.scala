package hanamaru.backend.settings

import hanamaru.backend.models.LlamaServer
import hanamaru.shared.routes.SettingsRoutes

import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint

/** The settings page: the llama.cpp build serving the tutor, the newest one
  * published and fetching it, and the tutor's model.
  */
class SettingsApi(model: LlamaServer) {

  val endpoints: List[ServerEndpoint[Any, Identity]] = List(
    SettingsRoutes.settings.handleSuccess(_ => model.described),
    SettingsRoutes.latestLlamaCpp.handle(_ => model.latestRelease()),
    SettingsRoutes.updateLlamaCpp.handle(_ => model.updateLlamaCpp())
  )
}
