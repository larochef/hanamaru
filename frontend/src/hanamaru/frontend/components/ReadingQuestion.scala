package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.shared.kana.Kana

import scala.scalajs.js

import com.raquo.laminar.api.L.*

/** A reading given: typed in romaji, none for "I don't know", and how long it
  * took, in milliseconds.
  */
final case class TypedReading(typed: Option[String], millis: Double)

/** A kana shown, its reading typed in romaji, or "I don't know", in the form of
  * every answer ([[AnswerForm]]). The answer comes out of `answers`, once;
  * other ways out, as giving up a whole script, are the page's, given as `more`
  * and guarded by `claimAnswer`.
  */
class ReadingQuestion(kana: Kana, more: Modifier[HtmlElement]*)
    extends ExerciseStep {
  private val shownAt = js.Date.now()
  private var sent = false
  private val readings = EventBus[TypedReading]()

  val answers: EventStream[TypedReading] = readings.events

  /** Whether the question can still be answered, and from now on it cannot. */
  def claimAnswer(): Boolean = {
    val free = !sent
    sent = true
    free
  }

  private def send(typed: Option[String]): Boolean = {
    val taken = claimAnswer()
    if (taken) {
      readings.writer.onNext(TypedReading(typed, js.Date.now() - shownAt))
    }
    taken
  }

  private val form = AnswerForm(
    AnswerTextField(AnswerTextField.Kind.Romaji),
    typed => send(Some(typed)),
    () => send(None),
    cls := "reading-question",
    p(cls := "placement-prompt", Tr("How is it read?", "Comment se lit-il ?")),
    span(cls := "placement-kana", lang := "ja", kana.character)
  )

  val actions: Signal[ExerciseFrame.Actions] = form.actions

  override lazy val node: HtmlElement = form.node.amend(
    Option.when(more.nonEmpty)(div(cls := "placement-escapes", more))
  )
}
