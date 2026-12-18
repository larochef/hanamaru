package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.kana.Kana
import hanamaru.shared.writing.WritingStep

import com.raquo.laminar.api.L.*

/** A kana met for the first time in a session, before it is asked: shown stroke
  * by stroke, then, with the stylus, written over its model; then `introduced`,
  * for it to be asked, written from memory with the stylus, else read, as every
  * kana is.
  */
class NewKanaLesson(
    bus: AppBus,
    kana: Kana,
    stylus: Boolean,
    introduced: () => Unit
) extends ExerciseStep {

  private enum Stage {
    case Shown, Guided
  }

  private val stage = Var(Stage.Shown)

  private def heading: HtmlElement = div(
    cls := "character-heading",
    span(cls := "character-model", lang := "ja", kana.character),
    div(
      KanaReading(kana, "character-reading"),
      span(cls := "character-script", Tr("new kana", "nouveau kana"))
    )
  )

  // without the stylus, only shown
  private def shown: ExerciseStep = {
    val shownHow: ExerciseStep =
      if (stylus)
        WritingPractice(
          bus,
          kana.character,
          DrawingEnd.GoOnAnyTime(() => stage.set(Stage.Guided))
        )
      else
        StrokesStep(
          bus,
          kana.character,
          StrokeDemonstration(_, DrawingEnd.GoOnAnyTime(introduced))
        )
    StepOf(div(heading, shownHow.node), shownHow.actions)
  }

  private def guided: ExerciseStep = {
    val writing = StrokesStep(
      bus,
      kana.character,
      WritingExercise(
        bus,
        _,
        WritingStep.Guided,
        DrawingEnd.GoOnOnceWritten(introduced)
      )
    )
    StepOf(
      div(
        heading,
        p(
          cls := "placement-prompt",
          Tr("Write it over its model.", "Écris-le sur son modèle.")
        ),
        writing.node
      ),
      writing.actions
    )
  }

  private val steps = StepsOf(stage.signal.map {
    case Stage.Shown  => shown
    case Stage.Guided => guided
  })

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  override lazy val node: HtmlElement =
    div(cls := "new-kana-lesson", steps.node)
}
