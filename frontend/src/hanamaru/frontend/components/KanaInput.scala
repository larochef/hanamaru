package hanamaru.frontend.components

import hanamaru.shared.kana.Romaji

import scala.scalajs.js

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** A field Japanese is typed in, in romaji turned into kana as it is typed:
  * only the romaji at its end is converted, so that a kana is made once its
  * letters are all there, in the script `mode` says (hiragana or katakana;
  * kanji, the learner writing some (`kanji`), are written with the stylus).
  * While the stylus writes in it (`stylus`), it never opens the screen's
  * keyboard. As a blank in a sentence (`place`), it is small and not focused at
  * once; `focused` tells when the learner goes to it. Alone, its text wraps and
  * the box grows with it, Enter still answering.
  */
class KanaInput(
    val mode: Var[KanaInput.Mode] = Var(KanaInput.Mode.Hiragana),
    val kanji: List[String] = Nil,
    place: KanaInput.Place = KanaInput.Place.Alone,
    stylus: Signal[Boolean] = Val(false)
) extends ReactiveElement {
  import KanaInput.{Mode, Place}

  private val focusing = EventBus[Unit]()

  val focused: EventStream[Unit] = focusing.events

  // the text as it is now, typed or written with the stylus
  private val now = Var("")

  /** Whether something is written in the field, spaces aside. */
  val filled: Signal[Boolean] = now.signal.map(_.trim.nonEmpty).distinct

  private def converted(value: String, finished: Boolean = false): String = {
    val romaji = value.reverse.takeWhile(_ < 128).reverse
    val kana = Romaji.toKana(romaji, finished)
    value.dropRight(romaji.length) +
      (if (mode.now() == Mode.Katakana) Romaji.asKatakana(kana) else kana)
  }

  // what both kinds of field are written through: alone, a box of as many
  // lines as its text takes; as a blank, one line
  private val attributes = Seq(
    cls <-- mode.signal.map(Mode.className),
    lang := "ja",
    placeholder <-- mode.signal
      .combineWith(stylus)
      .map((now, writing) =>
        place match {
          case Place.Alone if !writing =>
            if (now == Mode.Katakana) "romaji → カナ" else "romaji → かな"
          case _ => ""
        }
      ),
    inputMode <-- stylus.map(writing => if (writing) "none" else "text"),
    autoComplete := "off",
    spellCheck := false,
    onFocus.mapToUnit --> focusing.writer,
    onInput --> { _ =>
      val typed = text
      val kana = converted(typed)
      if (kana != typed) {
        text = kana
      }
      now.set(text)
      fitted()
    }
  )

  private val element: Either[TextArea, Input] = place match {
    case Place.Alone =>
      Left(
        textArea(
          cls := "answer-input",
          rows := 1,
          attributes,
          onMountFocus,
          onMountUnmountCallback(
            mount => {
              fitted()
              resizes.observe(mount.thisNode.ref)
            },
            _ => resizes.disconnect()
          ),
          // Enter answers, as in a field of one line; the text wraps
          onKeyDown
            .filter(key =>
              key.key == "Enter" && !key.shiftKey && !key.isComposing
            )
            .preventDefault --> { _ =>
            // as Enter in a field: the form's checks and its submit event
            Option(textField.form).foreach(
              _.asInstanceOf[js.Dynamic].requestSubmit()
            )
          }
        )
      )
    case Place.InSentence =>
      Right(
        input(
          cls := "particle-input",
          attributes,
          // Enter answers: a form of many fields has no button to take it
          onKeyDown
            .filter(key => key.key == "Enter" && !key.isComposing)
            .preventDefault --> { key =>
            Option(key.target.asInstanceOf[dom.HTMLInputElement].form)
              .foreach(_.asInstanceOf[js.Dynamic].requestSubmit())
          }
        )
      )
  }

  private def textField = element.left.toOption.get.ref

  private def text: String = element.fold(_.ref.value, _.ref.value)

  private def text_=(value: String): Unit = {
    element.fold(_.ref.value = value, _.ref.value = value)
    now.set(value)
    fitted()
  }

  private def selectionStart: Int =
    element.fold(_.ref.selectionStart, _.ref.selectionStart)

  private def selectionEnd: Int =
    element.fold(_.ref.selectionEnd, _.ref.selectionEnd)

  private def select(start: Int, end: Int): Unit =
    element.fold(
      _.ref.setSelectionRange(start, end),
      _.ref.setSelectionRange(start, end)
    )

  // the box fitted again when its width changes (the stylus's buttons shown
  // or not, the window resized): its text wraps anew
  private var width = 0.0
  private lazy val resizes = new dom.ResizeObserver((entries, _) =>
    entries.headOption.foreach { entry =>
      val now = entry.contentRect.width
      if (now != width) {
        width = now
        fitted()
      }
    }
  )

  // the box as high as its lines
  private def fitted(): Unit = element.left.foreach { area =>
    area.ref.style.height = "auto"
    area.ref.style.height = s"${area.ref.scrollHeight}px"
  }

  /** What is typed, its last romaji made kana (a final n is ん). */
  def value: String = converted(text, finished = true)

  // where the caret is, the romaji made kana first, as (start, end) of what
  // is selected: the same twice when nothing is
  private def caret: (Int, Int) = {
    val (start, end) = (selectionStart, selectionEnd)
    val now = text
    val made = value
    if (made == now) (start, end)
    else {
      // the romaji was at the end: what follows the caret keeps its length
      text = made
      val after = now.length - end
      val at = (made.length - after).max(0)
      (start.min(at), at)
    }
  }

  /** A character written elsewhere (with the stylus) put where the caret is, in
    * place of what is selected, the caret after it: at the end unless the
    * learner put it elsewhere. Where it went is returned.
    */
  def insert(character: String): Int = {
    val (start, end) = caret
    val now = text
    text = now.take(start) + character + now.drop(end)
    select(start + character.length, start + character.length)
    start
  }

  /** The character at `index` replaced by `character`, the caret after it. */
  def replaceAt(index: Int, character: String): Unit = {
    val now = value
    if (index >= 0 && index < now.length) {
      text = now.take(index) + character + now.drop(index + 1)
      select(index + character.length, index + character.length)
    }
  }

  /** The character at `index`, if any. */
  def characterAt(index: Int): Option[String] =
    value.lift(index).map(_.toString)

  /** The characters selected changed, each by `change` (made small, a dakuten
    * added…), and left selected; none selected, the one before the caret.
    */
  def changeSelected(change: String => String): Unit = {
    val (start, end) = caret
    val now = text
    val (from, until) = if (end > start) (start, end) else (start - 1, start)
    if (from >= 0) {
      val changed =
        now.slice(from, until).map(each => change(each.toString)).mkString
      text = now.take(from) + changed + now.drop(until)
      if (end > start) select(from, from + changed.length)
      else select(from + changed.length, from + changed.length)
    }
  }

  /** The characters selected taken away; none selected, the one before the
    * caret, as Backspace does. Where the caret is then is returned.
    */
  def deleteSelected(): Int = {
    val (start, end) = caret
    val now = text
    val from = if (end > start) start else (start - 1).max(0)
    text = now.take(from) + now.drop(end)
    select(from, from)
    from
  }

  /** Whether characters are selected in the field. */
  def hasSelection: Boolean =
    selectionEnd > selectionStart

  /** Whether a key pressed on `target` is the field's: the field itself, or the
    * page outside any other place written in.
    */
  def takesKeysFrom(target: dom.EventTarget): Boolean =
    target == fieldRef || !KanaInput.writtenIn(target)

  private def fieldRef: dom.HTMLElement = element.fold(_.ref, _.ref)

  /** The field given the focus. */
  def focus(): Unit = element.fold(_.ref.focus(), _.ref.focus())

  override lazy val node: HtmlElement = element match {
    case Right(field) => span(cls := "kana-blank", field)
    case Left(area)   => area
  }
}

object KanaInput {

  /** Whether `target` is a place written in (a field, a list, an editable
    * text), where keys are its own.
    */
  def writtenIn(target: dom.EventTarget): Boolean = target match {
    case element: dom.HTMLElement =>
      Set("INPUT", "TEXTAREA", "SELECT")(element.tagName) ||
      element.isContentEditable
    case _ => false
  }

  /** What a field is written in, and the stylus recognises. */
  enum Mode {
    case Hiragana, Katakana, Kanji

    /** Its sign, on its button. */
    def sign: String = this match {
      case Hiragana => "あ"
      case Katakana => "ア"
      case Kanji    => "漢"
    }

    /** Its name, under its sign. */
    def name: String = this match {
      case Hiragana => "hiragana"
      case Katakana => "katakana"
      case Kanji    => "kanji"
    }
  }

  object Mode {

    /** The class that gives a field or a box the colour of its script. */
    def className(mode: Mode): String = s"is-${mode.name}"
  }

  /** Where a field stands: alone, the answer, or a blank in a sentence. */
  enum Place {
    case Alone, InSentence
  }
}
