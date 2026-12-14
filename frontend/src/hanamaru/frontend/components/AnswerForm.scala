package hanamaru.frontend.components

import com.raquo.laminar.api.L.*

/** A question answered in a field ([[AnswerField]]), the same everywhere: what
  * is asked (`asked`), then the field; the answer, clicked or entered, sent
  * (`send`, which says whether it was taken: once only, [[ExerciseQuestion]])
  * once something is written, the button greyed till then; "I don't know"
  * (`dontKnow`) always there.
  */
class AnswerForm(
    field: AnswerField,
    send: String => Boolean,
    dontKnow: () => Unit,
    asked: Modifier[HtmlElement]*
) extends ExerciseStep {

  private def answered(): Unit =
    if (field.value.trim.nonEmpty && send(field.value)) field.sent()

  val actions: Signal[ExerciseFrame.Actions] = Val(
    ExerciseFrame.Actions.Answering(
      AnswerActions.GiveUp.Offered(dontKnow),
      () => answered(),
      field.filled
    )
  )

  override lazy val node: HtmlElement = div(
    asked,
    form(
      cls("written-answer") := field.framed,
      onSubmit.preventDefault --> (_ => answered()),
      field.node
    )
  )
}
