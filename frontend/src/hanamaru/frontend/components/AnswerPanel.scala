package hanamaru.frontend.components

import hanamaru.frontend.components.KanaInput.Mode
import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.kana.*
import hanamaru.shared.vocabulary.WordPiece
import hanamaru.shared.writing.*

import com.raquo.laminar.api.L.*

/** The one way an answer is written, everywhere: with the stylus or the
  * keyboard as the learner chooses (`stylus`), in two frames whose buttons act
  * on what is in them, and on nothing else: the answer, and, with the stylus,
  * the box written in ([[WritingBox]]), in the script chosen (`mode`, among
  * `available`). What the answer is, `entry` says ([[AnswerPanel.Entry]]):
  *   - typed text, in kana fields (one field, or a sentence's blanks): each
  *     character recognised in the box is put where the caret is in the field
  *     written in now (`target`), then `afterWriting` told; the text changed by
  *     the answer's tools: 小, ゛ and ゜ on the characters selected (else the one
  *     before the caret, as Backspace does with the stylus), 、 and 。 put where
  *     the caret is, ⌫; under it, the kana the last one written may be instead.
  *     With the keyboard, the scripts are under the field, kanji left to the
  *     stylus. `keep` keeps the drawings of an answer, to tune the recognition;
  *   - characters drawn from memory, a word or a single character (`forms`: the
  *     word as written in each script offered), one place each, each taken once
  *     the pen rests (or with Next, or with the answer, for the last), the box
  *     cleared for the next: the drawing is what is corrected, so its dakuten
  *     and small kana are drawn too. In kana, the script is the learner's to
  *     know; in kanji, its kana as they are, the box taking the script of the
  *     character to write; given its `pieces`, the kanji to write next may be
  *     written in kana instead, with かな. The characters come out of `answered`
  *     with the word they were written for, a kana whose drawing looks like
  *     others rather than itself (not among the closest three) said so.
  *
  * With the stylus, the fields never open the screen's keyboard.
  */
class AnswerPanel(
    bus: AppBus,
    stylus: Var[Boolean],
    mode: Var[Mode],
    available: Set[Mode],
    entry: AnswerPanel.Entry
) extends ReactiveElement {
  import AnswerPanel.*

  // the actions of characters drawn, handed to the exercise's frame
  private val handed = Var[ExerciseFrame.Actions](ExerciseFrame.Actions.None)

  /** The actions of characters drawn, for the exercise's frame to show: the
    * page gives those of an answer typed.
    */
  val actions: Signal[ExerciseFrame.Actions] = handed.signal

  // the kana written in the box, in the order they are in the field
  private val padded = Var(List.empty[KanaPad.Written])
  // the kana the one written last may be instead, and where it is
  private val others = Var(List.empty[String])
  private var writtenAt = 0

  /** The drawings of a typed `answer` kept, if it was all written in the box.
    */
  def keep(answer: String): Unit = {
    val written = padded.now()
    if (written.nonEmpty && answer.length == written.size) {
      bus.send(
        AppCommand.RecordPadCharacters(
          answer.toList
            .map(_.toString)
            .zip(written)
            .filter((_, drawn) => drawn.strokes.nonEmpty)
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

  private def head(choice: Option[Var[Boolean]]): HtmlElement = div(
    cls := "answer-head",
    p(cls := "frame-label", Tr("Your answer", "Ta réponse")),
    choice.map(InputChoice(_).node)
  )

  override lazy val node: HtmlElement = entry match {
    case typed: Entry.Typed => Typing(typed).node
    case drawn: Entry.Drawn => Drawing(drawn).node
  }

  // typed text: the field the characters go in, and its tools
  private class Typing(typed: Entry.Typed) {
    private def field = typed.target()

    // the characters selected, else the last one, changed
    private def changed(change: String => String): Unit = {
      // what was drawn no longer matches the answer, character for character
      if (field.hasSelection) padded.set(Nil)
      field.changeSelected(change)
      others.set(Nil)
    }

    // a punctuation mark put where the caret is, as if written in the box,
    // with no drawing
    private def punctuation(mark: String, said: String): HtmlElement =
      ToolButton(
        ToolButton.Face.Sign(mark),
        said,
        () => written(KanaPad.Written(Nil, List(mark)))
      ).node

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
      punctuation("、", Tr("A comma", "Une virgule")),
      punctuation("。", Tr("A full stop", "Un point")),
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
        typed.afterWriting()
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

    lazy val node: HtmlElement = div(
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
      head(Some(stylus)),
      div(
        cls := "answer-frame",
        div(cls := "answer-content", typed.answer),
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

  // characters drawn from memory, one place each
  private class Drawing(drawn: Entry.Drawn) {
    private val done = Var(List.empty[KanaPad.Written])
    private val ended = Var(false)
    // the kanji pieces written in kana instead, by their index
    private val swapped = Var(Set.empty[Int])

    // the word to write in a script: in kanji, those swapped in kana
    private def formOf(now: Mode, inKana: Set[Int]): String =
      if (now == Mode.Kanji && drawn.pieces.nonEmpty)
        drawn.pieces.zipWithIndex.map { (piece, index) =>
          if (inKana(index)) piece.kana.getOrElse(piece.text) else piece.text
        }.mkString
      else drawn.forms.getOrElse(now, "")

    private def word: String = formOf(mode.now(), swapped.now())

    // the kanji piece starting at place `at`, which may be written in kana
    private def swappable(now: Mode, inKana: Set[Int], at: Int): Option[Int] =
      Option.when(now == Mode.Kanji)(()).flatMap { _ =>
        val starts = drawn.pieces.zipWithIndex.scanLeft(0) {
          case (from, (piece, index)) =>
            from + (if (inKana(index)) piece.kana.getOrElse(piece.text)
                    else piece.text).length
        }
        drawn.pieces.indices.find(index =>
          starts(index) == at && !inKana(index) &&
            drawn.pieces(index).kana.nonEmpty
        )
      }

    private def charactersOf(word: String): List[String] =
      word.toList.map(_.toString)

    private def isKanji(character: String): Boolean =
      Kana.find(character).isEmpty && character != "ー"

    // the script of the character at `index`: in kana, the one chosen; in
    // kanji, a kanji's, or its kana's own (友 then だち)
    private def scriptAt(now: Mode, index: Int): Mode =
      now match {
        case Mode.Kanji =>
          charactersOf(formOf(now, swapped.now())).lift(index) match {
            case Some(character) if !isKanji(character) =>
              Kana.find(character).map(_.script) match {
                case Some(Script.Hiragana) => Mode.Hiragana
                case _                     => Mode.Katakana
              }
            case _ => Mode.Kanji
          }
        case kana => kana
      }

    // what the character to write is recognised among
    private def askedAt(index: Int): KanaPad.Asked =
      scriptAt(mode.now(), index) match {
        case Mode.Hiragana => KanaPad.Asked.KanaOf(Script.Hiragana)
        case Mode.Katakana => KanaPad.Asked.KanaOf(Script.Katakana)
        case Mode.Kanji    =>
          KanaPad.Asked.Kanji(charactersOf(word).lift(index).toList)
      }

    // what the box recognises now, for the character to write next
    private val recognised: Signal[Mode] =
      mode.signal
        .combineWith(done.signal, swapped.signal)
        .map((now, written, _) => scriptAt(now, written.size))

    // the kana drawn at `index` looks like, when not like its own
    private def looksLike(
        index: Int,
        character: KanaPad.Written
    ): List[String] =
      askedAt(index) match {
        case KanaPad.Asked.KanaOf(_)
            if character.candidates.nonEmpty &&
              !character.candidates
                .take(closest)
                .contains(charactersOf(word)(index)) =>
          character.candidates.take(closest)
        case _ => Nil
      }

    private val size = CharacterStrokes.boxSize

    // a character written, as small as a letter
    private def ink(strokes: List[List[DrawnPoint]]): SvgElement = svg.svg(
      svg.viewBox := s"0 0 $size $size",
      svg.cls := "character-ink",
      svg.g(svg.cls := "written", strokes.map(PenStrokes.polyline))
    )

    private def places: Signal[List[HtmlElement]] =
      mode.signal.combineWith(done.signal, swapped.signal).map {
        (now, written, inKana) =>
          charactersOf(formOf(now, inKana)).zipWithIndex.map {
            (character, index) =>
              span(
                cls := "character-place",
                cls("is-kanji") := now == Mode.Kanji && isKanji(character),
                cls("is-done") := written.size > index,
                cls("is-current") := written.size == index,
                written.lift(index).map(each => ink(each.strokes))
              )
          }
      }

    private def writing(strokes: List[CharacterStrokes]): HtmlElement = {
      val models = strokes
        .map(character =>
          character.character -> character.strokes
            .map(stroke => SvgPath.points(stroke.path))
        )
        .toMap
      val missing = drawn.forms.values
        .flatMap(charactersOf)
        .toList
        .distinct
        .filterNot(models.contains)
      if (missing.nonEmpty) {
        p(
          cls := "is-failed",
          Tr(
            s"No strokes for ${missing.mkString}",
            s"Pas de traits pour ${missing.mkString}"
          )
        )
      } else {
        val pad = KanaPad(strokes, () => askedAt(done.now().size))
        // the characters taken, and the one still in the box, if any, as
        // attempts at the word's
        def attempts(): List[WritingAttempt] = {
          val asked = word
          val all = (done.now() ++ pad.drawnNow()).take(asked.length)
          charactersOf(asked).zip(all).zipWithIndex.map {
            case ((character, each), index) =>
              WritingCorrection
                .attempt(character, each.strokes, models(character))
                .copy(looksLike = looksLike(index, each))
          }
        }
        def finish(): Unit = {
          ended.set(true)
          drawn.answered(Drawn.Written(word, attempts()))
        }
        def forget(): Unit = {
          ended.set(true)
          drawn.answered(Drawn.Forgotten(word, attempts()))
        }
        def takenAway(): Unit = {
          pad.clear()
          done.update(_.dropRight(1))
        }
        // the kanji to write next, written in kana instead
        def inKana(): Unit =
          swappable(mode.now(), swapped.now(), done.now().size).foreach {
            index =>
              pad.clear()
              swapped.update(_ + index)
          }
        // every place written, or all but the last, drawn in the box
        val complete = done.signal
          .combineWith(
            mode.signal,
            ended.signal,
            pad.drawing.canChange,
            swapped.signal
          )
          .map { (written, now, isEnded, drawing, inKana) =>
            val length = formOf(now, inKana).length
            !isEnded && (written.size == length ||
              drawing && written.size == length - 1)
          }
        div(
          cls := "answer-panel",
          // another script, another word: written again from its start
          mode.signal.changes --> { _ =>
            done.set(Nil)
            swapped.set(Set.empty)
            pad.clear()
          },
          pad.written --> { character =>
            if (!ended.now() && done.now().size < word.length) {
              done.update(_ :+ character)
            }
          },
          // Backspace as its button, nothing else written in on the page
          documentEvents(_.onKeyDown)
            .filter(key =>
              key.key == "Backspace" && !ended.now() && done.now().nonEmpty &&
                !KanaInput.writtenIn(key.target)
            ) --> { key =>
            key.preventDefault()
            takenAway()
          },
          head(drawn.keyboard match {
            case Keyboard.Offered => Some(stylus)
            case Keyboard.Never   => None
          }),
          div(
            cls := "answer-frame",
            div(cls := "answer-content character-places", children <-- places),
            div(
              cls := "answer-tools",
              ToolButton(
                ToolButton.Face.Icon(ButtonIcon.Shape.Backspace),
                Tr(
                  "Take away the last character",
                  "Effacer le dernier caractère"
                ),
                () => takenAway(),
                done.signal
                  .combineWith(ended.signal)
                  .map((written, isEnded) => written.nonEmpty && !isEnded)
              ).node,
              Option.when(drawn.pieces.nonEmpty)(
                ToolButton(
                  ToolButton.Face.Sign("かな"),
                  Tr(
                    "Write this kanji in kana: the word counts as nearly, and comes back",
                    "Écrire ce kanji en kana : le mot compte comme presque, et revient"
                  ),
                  () => inKana(),
                  mode.signal
                    .combineWith(swapped.signal, done.signal, ended.signal)
                    .map((now, inKana, written, isEnded) =>
                      !isEnded && swappable(now, inKana, written.size).nonEmpty
                    )
                ).node
              )
            )
          ),
          p(
            cls := "answer-hint",
            Tr(
              "Dakuten, handakuten and small kana are drawn here: they are part of what is corrected.",
              "Tenten, maru et petits kana se tracent ici : ils font partie de ce qui est corrigé."
            )
          ),
          Option.when(drawn.pieces.nonEmpty)(
            p(
              cls := "answer-hint",
              Tr(
                "A kanji forgotten? かな lets you write it in kana: the word counts as nearly, and comes back.",
                "Un kanji oublié ? かな permet de l'écrire en kana : le mot compte comme presque, et revient."
              )
            )
          ),
          WritingBox(
            pad.node,
            pad.drawing,
            pad.taking(mode, recognised, available)
          ).node, {
            val giveUp = drawn.forgetting match {
              case Forgetting.Offered => AnswerActions.GiveUp.Offered(forget)
              case Forgetting.Not     => AnswerActions.GiveUp.Not
            }
            onMountCallback(_ =>
              handed.set(
                ExerciseFrame.Actions
                  .Answering(giveUp, () => finish(), complete)
              )
            )
          }
        )
      }
    }

    lazy val node: HtmlElement =
      ManyStrokesOf(
        bus,
        CharacterRecognizer.kana + drawn.forms.values.mkString,
        writing
      ).node
  }
}

object AnswerPanel {

  /** What the answer is: text typed (or written, recognised), or characters
    * drawn from memory, each drawing kept to be corrected.
    */
  enum Entry {
    case Typed(
        target: () => KanaInput,
        answer: HtmlElement,
        afterWriting: () => Unit = () => ()
    )
    case Drawn(
        forms: Map[Mode, String],
        keyboard: Keyboard,
        forgetting: Forgetting,
        answered: AnswerPanel.Drawn => Unit,
        pieces: List[WordPiece] = Nil
    )
  }

  /** Characters drawn, as given: the word they were written for, and each one's
    * attempt; or not remembered, what was drawn till then kept.
    */
  enum Drawn {
    case Written(word: String, characters: List[WritingAttempt])
    case Forgotten(word: String, characters: List[WritingAttempt])
  }

  /** Whether the learner may turn to the keyboard instead of drawing. */
  enum Keyboard {
    case Offered, Never
  }

  /** Whether the learner may say they do not remember. */
  enum Forgetting {
    case Offered, Not
  }

  /** How many of the closest kana a box's own must be among: the recogniser
    * puts a kana written right first nineteen times out of twenty, among the
    * first three nearly always (`backend.calibration`).
    */
  val closest = 3
}
