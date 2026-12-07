package hanamaru.frontend.components

import com.raquo.laminar.api.L.*

/** A run of exercises opened from a page (a lesson, a unit, the words or kanji
  * known), over it, the whole screen: the frame of every exercise
  * ([[ExerciseFrame]]), `where` the learner is, left with `close`, the page
  * found again as it was.
  */
class ExercisePopin(
    where: Signal[String],
    run: ExerciseRun,
    close: () => Unit
) extends ReactiveElement {

  override lazy val node: HtmlElement = div(
    cls := "exercise-popin",
    role := "dialog",
    aria.label <-- where,
    ExerciseFrame(where, run, Some(close)).node
  )
}
