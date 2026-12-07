package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.DrawnReviews
import hanamaru.shared.kana.Kana
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.session.SessionAnswer
import hanamaru.shared.writing.{WritingAttempt, WritingStep}

import com.raquo.laminar.api.L.*

/** A kana met for the first time in a session: shown stroke by stroke, then,
  * with the stylus, written over its model and from memory, the first review of
  * its writing; without it, read, the first review of its reading.
  */
class NewKanaLesson(bus: AppBus, session: Long, kana: Kana, stylus: Boolean)
    extends ExerciseStep {

  private enum Stage {
    case Shown, Guided, FromMemory, Read
    case Written(attempt: WritingAttempt)
  }

  private val stage = Var(Stage.Shown)

  private def answer(sessionAnswer: SessionAnswer): Unit =
    bus.send(AppCommand.AnswerSession(session, sessionAnswer))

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
          StrokeDemonstration(
            _,
            DrawingEnd.GoOnAnyTime(() => stage.set(Stage.Read))
          )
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
        DrawingEnd.GoOnOnceWritten(() => stage.set(Stage.FromMemory))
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

  private def fromMemory: ExerciseStep = {
    val writing = StrokesStep(
      bus,
      kana.character,
      strokes => {
        val exercise = WritingExercise(
          bus,
          strokes,
          WritingStep.FromMemory,
          end = DrawingEnd.Done,
          showCorrection = false
        )
        StepOf(
          exercise.node.amend(
            exercise.attempts --> (attempt => stage.set(Stage.Written(attempt)))
          ),
          exercise.actions
        )
      }
    )
    StepOf(
      div(
        p(
          cls := "placement-prompt",
          Tr("Now from memory:", "Maintenant de mémoire :")
        ),
        KanaReading(kana, "placement-reading"),
        writing.node
      ),
      writing.actions
    )
  }

  private def written(attempt: WritingAttempt): ExerciseStep = {
    val review = DrawnReviews.review(attempt)
    StepOf(
      AnswerResult(
        bus,
        review,
        KanaReading(kana, "placement-reading"),
        List(attempt),
        QuestionContext(
          AskedFrom.Correction,
          task = Some(
            s"Write the new kana ${kana.character} (${kana.romaji}) from memory"
          ),
          verdict = Some(AnswerResult.told(review))
        )
      ).node,
      Val(
        ExerciseFrame.Actions.Judged(
          review.judgement,
          () => answer(SessionAnswer.Writing(attempt)),
          Nil
        )
      )
    )
  }

  private def read: ExerciseStep = {
    val question = ReadingQuestion(kana)
    StepOf(
      question.node.amend(
        question.answers.map(reading =>
          SessionAnswer.Reading(kana.character, reading.typed, reading.millis)
        ) --> (answer(_))
      ),
      question.actions
    )
  }

  private val steps = StepsOf(stage.signal.map {
    case Stage.Shown            => shown
    case Stage.Guided           => guided
    case Stage.FromMemory       => fromMemory
    case Stage.Written(attempt) => written(attempt)
    case Stage.Read             => read
  })

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  override lazy val node: HtmlElement =
    div(cls := "new-kana-lesson", steps.node)
}
