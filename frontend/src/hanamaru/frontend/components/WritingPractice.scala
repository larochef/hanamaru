package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.writing.WritingStep

import com.raquo.laminar.api.L.*

/** A new character shown as it is written, stroke by stroke, and practised
  * freely as the learner likes: its strokes again, written over its model, or
  * from memory, as often as wanted, then what follows it (`end`). Practice
  * only: nothing of it is kept as a review, the lesson's own steps follow.
  */
class WritingPractice(
    bus: AppBus,
    character: String,
    end: DrawingEnd = DrawingEnd.StartAgain
) extends ExerciseStep {

  private val step = Var(WritingStep.Demonstration)

  private val shown: Signal[ExerciseStep] = step.signal.map(each =>
    StrokesStep(
      bus,
      character,
      strokes =>
        each match {
          case WritingStep.Demonstration => StrokeDemonstration(strokes, end)
          case _ => WritingExercise(bus, strokes, each, end)
        }
    )
  )

  val actions: Signal[ExerciseFrame.Actions] = shown.flatMapSwitch(_.actions)

  private def tabs: HtmlElement = div(
    cls := "step-tabs",
    WritingStep.values.toList.map(each =>
      button(
        cls("is-selected") <-- step.signal.map(_ == each),
        WritingPractice.stepName(each),
        onClick.mapTo(each) --> step.writer
      )
    )
  )

  override lazy val node: HtmlElement = div(
    cls := "writing-practice",
    tabs,
    child <-- shown.map(_.node)
  )
}

object WritingPractice {

  /** A writing step, as its tab names it. */
  def stepName(step: WritingStep): String = step match {
    case WritingStep.Demonstration => Tr("The strokes", "Les traits")
    case WritingStep.Guided        => Tr("Guided", "Guidé")
    case WritingStep.FromMemory    => Tr("From memory", "De mémoire")
  }
}
