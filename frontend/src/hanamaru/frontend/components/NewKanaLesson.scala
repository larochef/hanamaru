package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.kana.Kana
import hanamaru.shared.session.SessionAnswer
import hanamaru.shared.writing.WritingStep

import com.raquo.laminar.api.L.*

/** A kana met for the first time in a session: shown stroke by stroke, then,
  * with the stylus, written over its model and from memory, the first review of
  * its writing; without it, read, the first review of its reading.
  */
class NewKanaLesson(bus: AppBus, session: Long, kana: Kana, stylus: Boolean)
    extends ReactiveElement {

  private enum Stage {
    case Shown, Guided, FromMemory, Read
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
  private def shown: HtmlElement = div(
    heading,
    if (stylus)
      WritingPractice(
        bus,
        kana.character,
        DrawingEnd.GoOnAnyTime(() => stage.set(Stage.Guided))
      ).node
    else
      StrokesOf(
        bus,
        kana.character,
        StrokeDemonstration(
          _,
          DrawingEnd.GoOnAnyTime(() => stage.set(Stage.Read))
        ).node
      )
  )

  private def guided: HtmlElement = div(
    heading,
    p(
      cls := "placement-prompt",
      Tr("Write it over its model.", "Écris-le sur son modèle.")
    ),
    StrokesOf(
      bus,
      kana.character,
      WritingExercise(
        _,
        WritingStep.Guided,
        DrawingEnd.GoOnOnceWritten(() => stage.set(Stage.FromMemory))
      ).node
    )
  )

  private def fromMemory: HtmlElement = div(
    p(
      cls := "placement-prompt",
      Tr("Now from memory:", "Maintenant de mémoire :")
    ),
    KanaReading(kana, "placement-reading"),
    StrokesOf(
      bus,
      kana.character,
      strokes => {
        val exercise =
          WritingExercise(
            strokes,
            WritingStep.FromMemory,
            end = DrawingEnd.Done
          )
        exercise.node.amend(
          child.maybe <-- exercise.attempts.map(attempt =>
            Some(
              ContinueButton(() => answer(SessionAnswer.Writing(attempt))).node
            )
          )
        )
      }
    )
  )

  private def read: HtmlElement = {
    val question = ReadingQuestion(kana)
    question.node.amend(
      question.answers.map(reading =>
        SessionAnswer.Reading(kana.character, reading.typed, reading.millis)
      ) --> (answer(_))
    )
  }

  override lazy val node: HtmlElement = div(
    cls := "new-kana-lesson",
    child <-- stage.signal.map {
      case Stage.Shown      => shown
      case Stage.Guided     => guided
      case Stage.FromMemory => fromMemory
      case Stage.Read       => read
    }
  )
}
