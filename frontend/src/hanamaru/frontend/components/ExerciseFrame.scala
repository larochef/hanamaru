package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.shared.answers.Judgement

import com.raquo.laminar.api.L.*

/** The frame of every exercise, wherever it is: a thin bar (`where` the learner
  * is, how far the `run` is, and the way out, `leave`), what is asked and
  * answered (the run's body), and the actions in a bar at the bottom, always in
  * the same place ([[ActionBar]]); until the run is over, the page's menus are
  * put away. Once answered, the bottom bar says the verdict, in its colour and
  * its sign, and the bar at the top is underlined in it: red is the verdicts'
  * alone.
  */
class ExerciseFrame(
    where: Signal[String],
    run: ExerciseRun,
    leave: Option[() => Unit]
) extends ReactiveElement {
  import ExerciseFrame.*

  override lazy val node: HtmlElement = div(
    cls := "exercise-frame",
    // over, the page's own bars come back
    cls("is-over") <-- run.over,
    cls <-- run.actions.map(judgedClass),
    div(
      cls := "exercise-bar",
      span(cls := "exercise-where", child.text <-- where),
      child <-- run.progress.distinct.map {
        case Progress.Counted(done, total) =>
          div(
            cls := "exercise-progress",
            div(
              cls := "exercise-progress-track",
              div(
                cls := "exercise-progress-done",
                width := s"${100 * done / total.max(1)}%"
              )
            ),
            span(cls := "exercise-count", s"$done / $total")
          )
        case Progress.Open(done) =>
          div(
            cls := "exercise-progress",
            span(
              cls := "exercise-count",
              Tr(s"exercise $done", s"exercice $done")
            )
          )
        case Progress.Unknown => div(cls := "exercise-progress")
      },
      leave.map(left =>
        button(
          typ := "button",
          cls := "exercise-leave",
          ButtonIcon(ButtonIcon.Shape.Cross).node,
          Tr("Leave", "Quitter"),
          onClick --> (_ => left())
        )
      )
    ),
    div(cls := "exercise-body", run.node),
    ActionBar(run.actions).node
  )
}

object ExerciseFrame {

  /** How far a run of exercises is: so many done of so many, so many done of a
    * run with no end, or not said.
    */
  enum Progress {
    case Counted(done: Int, total: Int)
    case Open(done: Int)
    case Unknown
  }

  /** Whether an action is the one Enter takes. */
  enum Emphasis {
    case Primary, Plain
  }

  /** An action of the bottom bar. */
  final case class Action(label: String, act: () => Unit, emphasis: Emphasis)

  /** What the bottom bar holds: while answering, "I don't know" when offered
    * and the answer, once `ready`; while the answer is judged, what is waited
    * for; once judged, the verdict and the way on, `beside` what else may
    * follow; choices (a new word noted, or known already; what follows a run);
    * or nothing.
    */
  enum Actions {
    case Answering(
        giveUp: AnswerActions.GiveUp,
        answer: () => Unit,
        ready: Signal[Boolean]
    )
    case Waiting(what: String)
    case Judged(judgement: Judgement, next: () => Unit, beside: List[Action])
    case Choosing(choices: List[Action])
    case None
  }

  /** The verdict's class of what the actions say, once judged. */
  def judgedClass(actions: Actions): String = actions match {
    case Actions.Judged(judgement, _, _) => verdictClass(judgement)
    case _                               => ""
  }

  /** The class that gives a frame, a band or a mark its verdict's colour. */
  def verdictClass(judgement: Judgement): String = judgement match {
    case Judgement.Right  => "is-right"
    case Judgement.Nearly => "is-near"
    case Judgement.Wrong  => "is-wrong"
  }

  /** A verdict's sign, so that it is told by its shape as well. */
  def sign(judgement: Judgement): String = judgement match {
    case Judgement.Right  => "✓"
    case Judgement.Nearly => "≈"
    case Judgement.Wrong  => "✗"
  }

  /** A verdict, in a word. */
  def said(judgement: Judgement): String = judgement match {
    case Judgement.Right  => Tr("Right", "Juste")
    case Judgement.Nearly => Tr("Nearly", "Presque")
    case Judgement.Wrong  => Tr("Not quite", "Pas tout à fait")
  }
}
