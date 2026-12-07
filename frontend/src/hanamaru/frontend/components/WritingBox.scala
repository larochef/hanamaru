package hanamaru.frontend.components

import hanamaru.frontend.components.KanaInput.Mode
import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.PadTaking

import com.raquo.laminar.api.L.*

/** The box written in with the stylus (`surface`), in one frame with what acts
  * on what is drawn there, and nothing else: the last stroke taken away, the
  * whole drawing rubbed out (`drawing`); and, as `taking` says, for characters
  * recognised one after the other: the drawing taken as it is (on to the next
  * character), whether it is taken by itself once the pen rests
  * ([[PadTaking]]), and, beside it, what it is written in (`mode`, among
  * `available`), and what it recognises now (`recognised`: in a word written in
  * kanji, its kana are kana), the frame in its colour, or that what is drawn is
  * not recognised, in its place. What acts on the answer (done, not remembered)
  * is the answer's, not the box's.
  */
class WritingBox(
    surface: HtmlElement,
    drawing: WritingBox.Drawing,
    taking: WritingBox.Taking
) extends ReactiveElement {
  import WritingBox.*

  private def recognitionTools(recognition: Taking.Recognised) = List(
    // a drawing not recognised said in place of what is recognised, its
    // advice on hover: the box keeps its size
    span(
      cls := "writing-box-mode",
      cls("is-unrecognised") <-- recognition.unrecognised,
      lang := "ja",
      aria.live := "polite",
      title <-- recognition.unrecognised.map(not =>
        if (not)
          Tr(
            "Not recognised: finish it, take away a stroke, or take it all the same with Next.",
            "Pas reconnu : termine-le, retire un trait, ou passe au suivant quand même avec Suivant."
          )
        else ""
      ),
      child.text <-- recognition.recognised
        .combineWith(recognition.unrecognised)
        .map((now, not) =>
          if (not) Tr("✕ Unclear", "✕ Illisible")
          else s"${now.sign} ${now.name}"
        )
    ),
    button(
      typ := "button",
      cls := "writing-tool pad-taking",
      cls("is-on") <-- PadTaking.chosen.signal
        .map(_ == PadTaking.WhenPenRests),
      title := Tr(
        "Each character taken by itself once the pen rests; off, only with Next",
        "Chaque caractère pris tout seul quand le stylet se pose ; désactivé, seulement avec Suivant"
      ),
      aria.pressed <-- PadTaking.chosen.signal
        .map(now => (now == PadTaking.WhenPenRests).toString),
      onMouseDown.preventDefault --> (_ => ()),
      onClick --> (_ =>
        PadTaking.choose(
          if (PadTaking.chosen.now() == PadTaking.WhenPenRests)
            PadTaking.WhenAsked
          else PadTaking.WhenPenRests
        )
      ),
      Tr("Auto", "Auto")
    ),
    button(
      typ := "button",
      cls := "writing-tool next-character",
      title := Tr(
        "Take the drawing as it is: on to the next character",
        "Prendre le tracé tel quel : caractère suivant"
      ),
      disabled <-- drawing.canChange.map(!_),
      onMouseDown.preventDefault --> (_ => ()),
      onClick --> (_ => recognition.takeNow()),
      Tr("Next", "Suivant"),
      ButtonIcon(ButtonIcon.Shape.NextCharacter).node
    )
  )

  override lazy val node: HtmlElement = div(
    cls := "writing-box-block",
    p(cls := "frame-label", Tr("Writing box", "Case d'écriture")),
    div(
      cls := "writing-box-frame",
      taking match {
        case recognition: Taking.Recognised =>
          Seq(
            cls <-- recognition.recognised.map(Mode.className),
            cls("is-unrecognised") <-- recognition.unrecognised
          )
        case Taking.Whole => emptyMod
      },
      // the box and what it recognises side by side, the tools under both
      div(
        cls := "writing-box-top",
        div(cls := "writing-box-surface", surface),
        taking match {
          case recognition: Taking.Recognised =>
            ScriptModes(
              recognition.mode,
              recognition.recognised,
              recognition.available,
              ScriptModes.Layout.Column,
              drawing.clear
            ).node
          case Taking.Whole => emptyMod
        }
      ),
      div(
        cls := "writing-box-tools",
        ToolButton(
          ToolButton.Face.Icon(ButtonIcon.Shape.Undo),
          Tr("Take away the last stroke", "Annuler le dernier trait"),
          drawing.undo,
          drawing.canChange
        ).node.amend(cls := "is-undo"),
        ToolButton(
          ToolButton.Face.Icon(ButtonIcon.Shape.Eraser),
          Tr(
            "Rub out the whole drawing",
            "Effacer tout le tracé de la case"
          ),
          drawing.clear,
          drawing.canChange
        ).node.amend(cls := "is-rub-out"),
        taking match {
          case recognition: Taking.Recognised =>
            recognitionTools(recognition)
          case Taking.Whole => List.empty[HtmlElement]
        }
      )
    )
  )
}

object WritingBox {

  /** What acts on what is drawn: the last stroke taken away, all of it rubbed
    * out, both only while `canChange` (something drawn, not judged yet).
    */
  final case class Drawing(
      canChange: Signal[Boolean],
      undo: () => Unit,
      clear: () => Unit
  )

  /** How what is drawn is taken: each character recognised as written, one
    * after the other; or the whole drawing, one character known, once the
    * learner says it is done.
    */
  enum Taking {
    case Recognised(
        mode: Var[Mode],
        recognised: Signal[Mode],
        available: Set[Mode],
        takeNow: () => Unit,
        unrecognised: Signal[Boolean]
    )
    case Whole
  }
}
