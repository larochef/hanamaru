package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.writing.CharacterStrokes

import com.raquo.laminar.api.L.*

/** A step drawn from a character's strokes (`drawn`), once they are loaded: its
  * actions with it.
  */
class StrokesStep(
    bus: AppBus,
    character: String,
    drawn: CharacterStrokes => ExerciseStep
) extends ExerciseStep {

  // the same strokes loaded again elsewhere leave the step as it is
  private val loaded: Signal[Option[Either[String, ExerciseStep]]] = bus
    .request(AppCommand.LoadStrokes(character)) {
      case AppEvent.StrokesLoaded(strokes) if strokes.character == character =>
        strokes
    }
    .map(Some(_))
    .startWith(None)
    .distinct
    .map(_.map(_.map(drawn)))

  val actions: Signal[ExerciseFrame.Actions] = loaded.flatMapSwitch {
    case Some(Right(step)) => step.actions
    case _                 => Val(ExerciseFrame.Actions.None)
  }

  override lazy val node: HtmlElement = div(
    cls := "strokes-of",
    child.maybe <-- loaded.map(_.map {
      case Right(step)  => step.node
      case Left(reason) =>
        p(
          cls := "is-failed",
          Tr(
            s"The strokes could not be loaded: $reason",
            s"Les traits n'ont pas pu être chargés : $reason"
          )
        )
    })
  )
}
