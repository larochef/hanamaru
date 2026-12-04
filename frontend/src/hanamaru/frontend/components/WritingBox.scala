package hanamaru.frontend.components

import hanamaru.frontend.components.KanaInput.Mode
import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.PadTaking

import com.raquo.laminar.api.L.*

/** The box written in with the stylus, in one frame with what acts on what is
  * drawn there, and nothing else: the last stroke taken away, the whole drawing
  * rubbed out, the drawing taken as it is (on to the next character), and
  * whether it is taken by itself once the pen rests ([[PadTaking]]); and,
  * beside it, what it is written in (`mode`, among `available`), and what it
  * recognises now (`recognised`: in a word written in kanji, its kana are
  * kana), the frame in its colour. What acts on the answer is the answer's, not
  * the box's.
  */
class WritingBox(
    pad: KanaPad,
    mode: Var[Mode],
    recognised: Signal[Mode],
    available: Set[Mode]
) extends ReactiveElement {

  override lazy val node: HtmlElement = div(
    cls := "writing-box-block",
    p(cls := "frame-label", Tr("Writing box", "Case d'écriture")),
    div(
      cls := "writing-box-frame",
      cls <-- recognised.map(Mode.className),
      div(
        cls := "writing-box-main",
        pad.node,
        div(
          cls := "writing-box-tools",
          ToolButton(
            ToolButton.Face.Icon(ButtonIcon.Shape.Undo),
            Tr("Take away the last stroke", "Annuler le dernier trait"),
            () => pad.undo(),
            pad.hasDrawn
          ).node.amend(cls := "is-undo"),
          ToolButton(
            ToolButton.Face.Icon(ButtonIcon.Shape.Eraser),
            Tr(
              "Rub out the whole drawing",
              "Effacer tout le tracé de la case"
            ),
            () => pad.clear(),
            pad.hasDrawn
          ).node.amend(cls := "is-rub-out"),
          span(
            cls := "writing-box-mode",
            lang := "ja",
            child.text <-- recognised.map(now => s"${now.sign} ${now.name}")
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
            disabled <-- pad.hasDrawn.map(!_),
            onMouseDown.preventDefault --> (_ => ()),
            onClick --> (_ => pad.takeNow()),
            Tr("Next", "Suivant"),
            ButtonIcon(ButtonIcon.Shape.NextCharacter).node
          )
        )
      ),
      ScriptModes(
        mode,
        recognised,
        available,
        ScriptModes.Layout.Column,
        () => pad.clear()
      ).node
    )
  )
}
