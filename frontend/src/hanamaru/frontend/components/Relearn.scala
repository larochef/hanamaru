package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.writing.WritingStep

import com.raquo.laminar.api.L.*

/** A character the learner did not remember: shown again stroke by stroke, then
  * written over its model, as practice; `goOn` once written. Its card, missed,
  * comes back soon to be written from memory again.
  */
class Relearn(bus: AppBus, character: String, goOn: () => Unit)
    extends ExerciseStep {

  private val writing = StrokesStep(
    bus,
    character,
    WritingExercise(
      bus,
      _,
      WritingStep.Guided,
      DrawingEnd.GoOnOnceWritten(goOn)
    )
  )

  val actions: Signal[ExerciseFrame.Actions] = writing.actions

  override lazy val node: HtmlElement = div(
    cls := "relearn",
    p(
      cls := "placement-prompt",
      Tr("Here it is, stroke by stroke:", "Le voici, trait par trait :")
    ),
    StrokesOf(
      bus,
      character,
      strokes => {
        val demonstration = StrokeDemonstration(strokes)
        div(demonstration.node, ActionBar(demonstration.actions).node)
      }
    ),
    p(
      cls := "placement-prompt",
      Tr(
        "Write it again over its model; it will come back soon from memory.",
        "Réécris-le sur son modèle ; il reviendra bientôt de mémoire."
      )
    ),
    writing.node
  )
}
