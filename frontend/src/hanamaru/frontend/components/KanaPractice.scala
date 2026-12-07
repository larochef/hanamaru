package hanamaru.frontend.components

import hanamaru.frontend.i18n.{Delays, Tr}
import hanamaru.frontend.model.*
import hanamaru.shared.ReferenceDataState
import hanamaru.shared.kana.Kana
import hanamaru.shared.writing.*

import com.raquo.laminar.api.L.*

/** One kana practised: the character in the textbook style, its reading, and
  * its strokes, shown, then written guided, then from memory. Written from
  * memory, it is a review of the kana's writing.
  */
class KanaPractice(bus: AppBus, shown: Signal[Option[Kana]])
    extends ExerciseStep {

  private val ready: Signal[Boolean] = bus.events.events
    .collect { case AppEvent.ServerChecked(status) =>
      status.strokes == ReferenceDataState.Ready
    }
    .startWith(false)

  // Which step is shown is the page's own: each kana starts with the
  // demonstration.
  private val step = Var(WritingStep.Demonstration)

  private val strokes: Signal[Option[AppResult[CharacterStrokes]]] =
    shown
      .combineWith(ready)
      .flatMapSwitch {
        case (Some(kana), true) =>
          bus
            .request(AppCommand.LoadStrokes(kana.character)) {
              case AppEvent.StrokesLoaded(strokes)
                  if strokes.character == kana.character =>
                strokes
            }
            .map(Some(_))
        case _ => EventStream.fromValue(None)
      }
      .startWith(None)

  private val exercise: Signal[Option[ExerciseStep]] =
    strokes.combineWith(step.signal).map { (loaded, shownStep) =>
      loaded.map {
        case Right(strokes) =>
          shownStep match {
            case WritingStep.Demonstration => StrokeDemonstration(strokes)
            case _                         =>
              val exercise =
                WritingExercise(bus, strokes, shownStep, DrawingEnd.StartAgain)
              StepOf(
                exercise.node.amend(
                  child.maybe <-- recorded(exercise.attempts)
                ),
                exercise.actions
              )
          }
        case Left(reason) =>
          StepOf(
            p(
              cls := "is-failed",
              Tr(
                s"The strokes could not be loaded: $reason",
                s"Les traits n'ont pas pu être chargés : $reason"
              )
            ),
            Val(ExerciseFrame.Actions.None)
          )
      }
    }

  val actions: Signal[ExerciseFrame.Actions] = exercise.flatMapSwitch(
    _.fold(Val(ExerciseFrame.Actions.None))(_.actions)
  )

  // each attempt kept, and when the character comes back if it was a review
  private def recorded(
      attempts: EventStream[WritingAttempt]
  ): EventStream[Option[HtmlElement]] =
    attempts.flatMapSwitch(attempt =>
      bus
        .request(AppCommand.RecordWriting(attempt)) {
          case AppEvent.WritingRecorded(`attempt`, review) => review
        }
        .map {
          case Right(None)         => None
          case Right(Some(review)) =>
            Some(
              p(
                cls := "next-review",
                Tr("Next review: ", "Prochaine révision : ") +
                  Delays.until(review.due)
              )
            )
          case Left(reason) =>
            Some(
              p(
                cls := "is-failed",
                Tr(
                  s"The attempt could not be kept: $reason",
                  s"L'essai n'a pas pu être gardé : $reason"
                )
              )
            )
        }
    )

  private def stepTabs: HtmlElement = div(
    cls := "step-tabs",
    WritingStep.values.toList.map(each =>
      button(
        cls("is-selected") <-- step.signal.map(_ == each),
        WritingPractice.stepName(each),
        onClick.mapTo(each) --> step.writer
      )
    )
  )

  // From memory, the character itself is hidden: its reading is the prompt.
  private def heading(kana: Kana): HtmlElement = div(
    cls := "character-heading",
    span(
      cls := "character-model",
      lang := "ja",
      visibility <-- step.signal.map(each =>
        if (each == WritingStep.FromMemory) "hidden" else "visible"
      ),
      kana.character
    ),
    div(
      KanaReading(kana, "character-reading")
    )
  )

  override lazy val node: HtmlElement = div(
    cls := "kana-practice",
    shown.changes.mapTo(WritingStep.Demonstration) --> step.writer,
    child.maybe <-- shown.map(_.map(heading)),
    stepTabs,
    child.maybe <-- exercise.map(_.map(_.node))
  )
}
