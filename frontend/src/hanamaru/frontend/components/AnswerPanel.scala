package hanamaru.frontend.components

import hanamaru.frontend.components.KanaInput.Mode
import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.kana.*
import hanamaru.shared.writing.{CharacterRecognizer, PadCharacter}

import com.raquo.laminar.api.L.*

/** An answer written in kana fields (`answer`: one field, or a sentence's
  * blanks), with the stylus or the keyboard as the learner chooses (`stylus`),
  * in two frames whose buttons act on what is in them, and on nothing else:
  *   - the answer, with what changes its text: the characters selected (else
  *     the one before the caret, as Backspace does with the stylus) made small,
  *     given a dakuten or a handakuten, or taken away; and, under it, the kana
  *     the last one written may be instead;
  *   - with the stylus, the box written in ([[WritingBox]]): each character
  *     recognised there, in the script chosen (`mode`, among `available`), is
  *     put where the caret is in the field written in now (`target`: the
  *     sentence's one, or the blank chosen), then `afterWriting` told.
  *
  * With the stylus, the fields never open the screen's keyboard; with the
  * keyboard, the scripts are under the field, kanji left to the stylus. `keep`
  * keeps the drawings of an answer, to tune the recognition.
  */
class AnswerPanel(
    bus: AppBus,
    target: () => KanaInput,
    stylus: Var[Boolean],
    mode: Var[Mode],
    available: Set[Mode],
    answer: HtmlElement,
    afterWriting: () => Unit = () => ()
) extends ReactiveElement {

  private def field = target()

  // the kana written in the box, in the order they are in the field
  private val padded = Var(List.empty[KanaPad.Written])
  // the kana the one written last may be instead, and where it is
  private val others = Var(List.empty[String])
  private var writtenAt = 0

  /** The drawings of `answer` kept, if it was all written in the box. */
  def keep(answer: String): Unit = {
    val written = padded.now()
    if (written.nonEmpty && answer.length == written.size) {
      bus.send(
        AppCommand.RecordPadCharacters(
          answer.toList
            .map(_.toString)
            .zip(written)
            .map((character, drawn) =>
              PadCharacter(
                if (Kana.isSmall(character)) Kana.smallOrLarge(character)
                else character,
                drawn.strokes,
                drawn.candidates
              )
            )
        )
      )
    }
  }

  // the characters selected, else the last one, changed
  private def changed(change: String => String): Unit = {
    // what was drawn no longer matches the answer, character for character
    if (field.hasSelection) padded.set(Nil)
    field.changeSelected(change)
    others.set(Nil)
  }

  private def textTools: HtmlElement = div(
    cls := "answer-tools",
    ToolButton(
      ToolButton.Face.Sign("小"),
      Tr(
        "Small, or back to its usual size (ゃ, っ): the characters selected, else the last one",
        "En petit, ou revenu à sa taille (ゃ, っ) : les caractères sélectionnés, sinon le dernier"
      ),
      () => changed(Kana.smallOrLarge)
    ).node,
    ToolButton(
      ToolButton.Face.Mark("゛"),
      Tr(
        "A dakuten, or taken away (が): the characters selected, else the last one",
        "Un tenten, ou retiré (が) : les caractères sélectionnés, sinon le dernier"
      ),
      () => changed(Kana.withDakuten)
    ).node,
    ToolButton(
      ToolButton.Face.Mark("゜"),
      Tr(
        "A handakuten, or taken away (ぱ): the characters selected, else the last one",
        "Un maru, ou retiré (ぱ) : les caractères sélectionnés, sinon le dernier"
      ),
      () => changed(Kana.withHandakuten)
    ).node,
    span(cls := "tools-separator"),
    ToolButton(
      ToolButton.Face.Icon(ButtonIcon.Shape.Backspace),
      Tr(
        "Take away the characters selected, else the last one",
        "Effacer les caractères sélectionnés, sinon le dernier"
      ),
      () => deleted()
    ).node
  )

  // the characters selected taken away, else the one before the caret, and
  // its drawing with it
  private def deleted(): Unit = {
    val selection = field.hasSelection
    val before = field.value.length
    val at = field.deleteSelected()
    if (selection) padded.set(Nil)
    else if (field.value.length < before) padded.update(_.patch(at, Nil, 1))
    others.set(Nil)
  }

  // a character written in the box, put where the caret is, its drawing in
  // the same place
  private def written(character: KanaPad.Written): Unit =
    character.candidates.headOption.foreach { candidate =>
      val selection = field.hasSelection
      writtenAt = field.insert(candidate)
      if (selection) padded.set(Nil)
      else padded.update(_.patch(writtenAt, List(character), 0))
      others.set(character.candidates.drop(1))
      afterWriting()
    }

  private def candidates: HtmlElement = div(
    cls := "pad-candidates",
    child.maybe <-- others.signal.map(candidates =>
      Option.when(candidates.nonEmpty)(
        span(
          Tr(
            "The character written, or else: ",
            "Le caractère écrit, ou bien : "
          )
        )
      )
    ),
    children <-- others.signal.map(
      _.map(candidate =>
        button(
          typ := "button",
          lang := "ja",
          onMouseDown.preventDefault --> (_ => ()),
          candidate,
          onClick --> { _ =>
            field
              .characterAt(writtenAt)
              .foreach { written =>
                field.replaceAt(writtenAt, candidate)
                others.update(_.filterNot(_ == candidate) :+ written)
              }
          }
        )
      )
    )
  )

  private def box: HtmlElement = ManyStrokesOf(
    bus,
    CharacterRecognizer.kana + field.kanji.mkString,
    strokes => {
      // a small kana is made with its button: recognised by its size alone,
      // it was often taken for its large one, and the other way
      val pad = KanaPad(
        strokes.filterNot(character => Kana.isSmall(character.character)),
        () =>
          mode.now() match {
            case Mode.Kanji    => KanaPad.Asked.Kanji(field.kanji)
            case Mode.Katakana => KanaPad.Asked.KanaOf(Script.Katakana)
            case Mode.Hiragana => KanaPad.Asked.KanaOf(Script.Hiragana)
          }
      )
      div(
        pad.written --> (written(_)),
        WritingBox(
          pad.node,
          pad.drawing,
          pad.taking(mode, mode.signal, available)
        ).node
      )
    }
  ).node

  override lazy val node: HtmlElement = div(
    cls := "answer-panel",
    // with the stylus, Backspace as its button, the field focused or nothing
    // else that is written in
    documentEvents(_.onKeyDown)
      .filter(key =>
        key.key == "Backspace" && !key.isComposing && stylus.now() &&
          field.takesKeysFrom(key.target)
      ) --> { key =>
      key.preventDefault()
      deleted()
    },
    // kanji are written, never typed
    stylus.signal.changes.filter(!_) --> { _ =>
      if (mode.now() == Mode.Kanji) mode.set(Mode.Hiragana)
    },
    div(
      cls := "answer-head",
      p(cls := "frame-label", Tr("Your answer", "Ta réponse")),
      InputChoice(stylus).node
    ),
    div(
      cls := "answer-frame",
      div(cls := "answer-content", answer),
      child.maybe <-- stylus.signal.map(Option.when(_)(textTools))
    ),
    child <-- stylus.signal.map(on =>
      if (on) div(candidates, box)
      else
        ScriptModes(
          mode,
          mode.signal,
          available - Mode.Kanji,
          ScriptModes.Layout.Row,
          () => field.focus()
        ).node
    )
  )
}
