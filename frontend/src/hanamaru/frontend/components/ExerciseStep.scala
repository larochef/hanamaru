package hanamaru.frontend.components

import com.raquo.laminar.api.L.*

/** An exercise, or a step of one, as the frame of every exercise holds it
  * ([[ExerciseFrame]]): its body, `node`, and what the bottom bar holds as it
  * goes, `actions`. It shows no action of its own: what holds it says where
  * they go, the frame's bar, or a bar of its own ([[ActionBar]]).
  */
trait ExerciseStep extends ReactiveElement {
  def actions: Signal[ExerciseFrame.Actions]
}

/** A run of exercises: also how far it is, and whether it is over (its summary
  * shown).
  */
trait ExerciseRun extends ExerciseStep {
  def progress: Signal[ExerciseFrame.Progress]
  def over: Signal[Boolean]
}

/** A step made of a body and the actions that go with it. */
class StepOf(body: HtmlElement, val actions: Signal[ExerciseFrame.Actions])
    extends ExerciseStep {
  override lazy val node: HtmlElement = body

  /** This step, with a run's progress, for a body that holds the run. */
  def asRunOf(run: ExerciseRun): ExerciseRun =
    RunOf(this, run.progress, run.over)
}

/** The step a step under way is, as it changes (`current`, each built once):
  * its body, and its actions.
  */
class StepsOf(current: Signal[ExerciseStep]) extends ExerciseStep {
  val actions: Signal[ExerciseFrame.Actions] = current.flatMapSwitch(_.actions)

  override lazy val node: HtmlElement =
    div(cls := "exercise-steps", child <-- current.map(_.node))
}

/** A run made of a step (`step`), how far it is and whether it is over. */
class RunOf(
    step: ExerciseStep,
    val progress: Signal[ExerciseFrame.Progress],
    val over: Signal[Boolean]
) extends ExerciseRun {
  val actions: Signal[ExerciseFrame.Actions] = step.actions

  override lazy val node: HtmlElement = step.node
}
