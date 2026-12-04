package hanamaru.frontend.appServices

import hanamaru.frontend.api.ApiClient
import hanamaru.frontend.model.*
import hanamaru.frontend.utils.AppStreams

import com.raquo.laminar.api.L.*

class SettingsService(bus: AppBus, apiClient: ApiClient) {

  bus.commands.events.foreach {
    case command @ AppCommand.LoadSettings =>
      AppStreams.runOnce(apiClient.settings()) {
        case Right(settings) => bus.publish(AppEvent.SettingsLoaded(settings))
        case Left(reason)    =>
          bus.publish(AppEvent.RequestFailed(command, reason))
      }
    case command @ AppCommand.CheckLlamaCpp =>
      AppStreams.runOnce(apiClient.latestLlamaCpp()) {
        case Right(release) => bus.publish(AppEvent.LlamaCppChecked(release))
        case Left(reason)   =>
          bus.publish(AppEvent.RequestFailed(command, reason))
      }
    case command @ AppCommand.UpdateLlamaCpp =>
      AppStreams.runOnce(apiClient.updateLlamaCpp()) {
        case Right(update) =>
          bus.publish(AppEvent.LlamaCppUpdated(update))
          // the tutor launched again: its state followed until it is ready
          bus.send(AppCommand.CheckServer)
        case Left(reason) =>
          bus.publish(AppEvent.RequestFailed(command, reason))
      }
    case _ => ()
  }(using unsafeWindowOwner)
}
