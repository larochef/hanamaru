package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** The actions of an exercise, on one line, always in the same place: at the
  * bottom of its frame ([[ExerciseFrame]]), or under it when it is shown alone.
  * Once judged, the line says the verdict, in its colour and sign, and the way
  * on takes the focus, for Enter to go on, unless the learner is writing
  * elsewhere on the page (a question to the tutor); it is taken once.
  */
class ActionBar(actions: Signal[ExerciseFrame.Actions])
    extends ReactiveElement {
  import ExerciseFrame.*

  // focused, unless something written in has the focus
  private def focused: Modifier[HtmlElement] = onMountCallback { mounted =>
    val active = Option(dom.document.activeElement)
    val writing = active.exists(element =>
      element.tagName == "INPUT" || element.tagName == "TEXTAREA"
    )
    if (!writing) mounted.thisNode.ref.focus()
  }

  private def actionButton(action: Action): HtmlElement =
    button(
      typ := "button",
      cls := (action.emphasis match {
        case Emphasis.Primary => "primary answer-submit"
        case Emphasis.Plain   => "exercise-plain"
      }),
      Option.when(action.emphasis == Emphasis.Primary)(focused),
      action.label,
      onClick --> (_ => action.act())
    )

  // the way on, taken once: a second click, while the next exercise comes,
  // would pass it
  private def onward(next: () => Unit): HtmlElement = {
    val taken = Var(false)
    actionButton(
      Action(
        Tr("Continue", "Continuer"),
        () =>
          if (!taken.now()) {
            taken.set(true)
            next()
          },
        Emphasis.Primary
      )
    ).amend(disabled <-- taken.signal)
  }

  private def shown(now: Actions): List[HtmlElement] = now match {
    case Actions.Answering(giveUp, answer, ready) =>
      List(
        AnswerActions(giveUp, Some(answer), ready).node.amend(
          cls := "exercise-answering"
        )
      )
    case Actions.Waiting(what) =>
      List(span(cls := "exercise-said", span(cls := "spinner"), what))
    case Actions.Judged(judgement, next, beside) =>
      List(
        span(cls := "exercise-said", sign(judgement), " ", said(judgement))
      ) ++ beside.map(actionButton) :+ onward(next)
    case Actions.Choosing(choices) =>
      span(cls := "exercise-said") :: choices.map(actionButton)
    case Actions.None => Nil
  }

  override lazy val node: HtmlElement = div(
    cls := "exercise-actions",
    cls <-- actions.map(judgedClass),
    children <-- actions.distinct.map(shown)
  )
}
