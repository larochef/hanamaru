package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.shared.lessons.KanjiStage

import com.raquo.laminar.api.L.*

/** How far a kanji met is, as a mark: a dashed ring while both its cards are in
  * their first steps, half filled once its reading (left, blue) or its writing
  * (right, brown) is past them, filled green once both are.
  */
class KanjiMark(stage: KanjiStage) extends ReactiveElement {

  override lazy val node: HtmlElement = {
    val said = KanjiMark.said(stage)
    span(
      cls := s"kanji-mark is-${stage.toString.toLowerCase}",
      title := said,
      aria.label := said
    )
  }
}

object KanjiMark {

  /** What a stage means, said. */
  def said(stage: KanjiStage): String = stage match {
    case KanjiStage.NotMet   => Tr("Not met yet", "Pas encore vu")
    case KanjiStage.Learning =>
      Tr("Met, being learned", "Vu, en cours d'apprentissage")
    case KanjiStage.Read     => Tr("Read", "Lu")
    case KanjiStage.Written  => Tr("Written", "Écrit")
    case KanjiStage.Acquired => Tr("Read and written", "Lu et écrit")
  }
}
