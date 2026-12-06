package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr

import com.raquo.laminar.api.L.*

/** The way on once a step is done, always in the same place: on a line under
  * the step, as the answer is given ([[AnswerActions]]), and focused, so that
  * Enter goes on; `beside`, what else may follow the step (start it again,
  * another series), before it, on the same line.
  */
class ContinueButton(go: () => Unit, beside: Modifier[HtmlElement]*)
    extends ReactiveElement {

  override lazy val node: HtmlElement = div(
    cls := "continue-actions",
    beside,
    button(
      typ := "button",
      cls := "primary answer-submit",
      Tr("Continue", "Continuer"),
      onMountFocus,
      onClick --> (_ => go())
    )
  )
}
