package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.*

import com.raquo.laminar.api.L.*

/** What keeps the server from serving fully: its reference data being
  * downloaded on first start or failed, its tutor's model not set up, missing
  * or failed. Nothing once all is well.
  */
class ServerNotice(bus: AppBus) extends ReactiveElement {

  private def referenceData(
      name: String,
      state: ReferenceDataState
  ): Option[HtmlElement] =
    state match {
      case ReferenceDataState.Ready     => None
      case ReferenceDataState.Preparing =>
        Some(
          p(
            Tr(
              s"Preparing the reference data ($name), once only…",
              s"Préparation des données de référence ($name), une seule fois…"
            )
          )
        )
      case ReferenceDataState.Failed(reason) =>
        Some(
          p(
            cls := "is-failed",
            Tr(
              s"The reference data ($name) could not be prepared: $reason",
              s"Les données de référence ($name) n'ont pas pu être préparées : $reason"
            )
          )
        )
    }

  private def model(state: ModelState): Option[HtmlElement] = state match {
    case ModelState.Starting | ModelState.Ready => None
    case ModelState.Downloading(name, percent)  =>
      Some(
        p(
          Tr(
            "The tutor's model is being downloaded, the first time only: ",
            "Le modèle du tuteur se télécharge, la première fois seulement : "
          ),
          code(name),
          Tr(s", $percent%.", s", $percent %.")
        )
      )
    case ModelState.Failed(reason) =>
      Some(
        p(
          cls := "is-failed",
          Tr(
            s"The tutor could not be started: $reason",
            s"Le tuteur n'a pas pu démarrer : $reason"
          )
        )
      )
  }

  private def notices(status: ServerStatus): List[HtmlElement] =
    referenceData("KanjiVG", status.strokes).toList ++
      referenceData("JMdict", status.dictionary).toList ++
      referenceData("Sudachi", status.analyser).toList ++
      referenceData("KANJIDIC2", status.kanji).toList ++
      model(status.model).toList

  override lazy val node: HtmlElement = div(
    cls := "notice",
    children <-- bus
      .request(AppCommand.CheckServer) { case AppEvent.ServerChecked(status) =>
        status
      }
      .map {
        case Right(status) => notices(status)
        case Left(reason)  => List(p(cls := "is-failed", reason))
      }
  )
}
