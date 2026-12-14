package hanamaru.frontend.components

import hanamaru.frontend.model.AppBus

import com.raquo.laminar.api.L.*

/** What an answer is written in, the same wherever it is asked: its text now
  * (`value`), whether anything is written (`filled`), and what is done once it
  * is sent (`sent`: with the stylus, its drawings kept). `framed`, it is shown
  * in the frames of an answer written ([[AnswerPanel]]).
  */
trait AnswerField extends ReactiveElement {
  def value: String
  def filled: Signal[Boolean]
  def framed: Boolean
  def sent(): Unit = ()
}

/** A plain field, its text in letters: a meaning in French, a reading in romaji
  * (`kind`).
  */
class AnswerTextField(kind: AnswerTextField.Kind) extends AnswerField {

  private val typed = Var("")

  val filled: Signal[Boolean] = typed.signal.map(_.trim.nonEmpty).distinct

  val framed = false

  private val field = kind match {
    case AnswerTextField.Kind.Meaning(said) =>
      input(cls := "meaning-input", placeholder := said)
    case AnswerTextField.Kind.Romaji =>
      input(
        cls := "reading-input",
        placeholder := "romaji",
        spellCheck := false
      )
  }

  def value: String = field.ref.value

  override lazy val node: HtmlElement = field.amend(
    autoComplete := "off",
    onMountFocus,
    onInput.mapToValue --> typed.writer
  )
}

object AnswerTextField {

  /** What is written in it: a meaning, its placeholder `said`, or a reading in
    * romaji.
    */
  enum Kind {
    case Meaning(said: String)
    case Romaji
  }
}

/** A kana field, typed or written with the stylus ([[KanaInput]], in an
  * [[AnswerPanel]]), in the scripts `available`, the kanji the learner writes
  * (`kanji`) written too.
  */
class AnswerKanaField(
    bus: AppBus,
    stylus: Var[Boolean],
    mode: Var[KanaInput.Mode],
    available: Set[KanaInput.Mode],
    kanji: List[String] = Nil
) extends AnswerField {

  private val field = KanaInput(mode, kanji = kanji, stylus = stylus.signal)

  private val panel = AnswerPanel(
    bus,
    stylus,
    mode,
    available,
    AnswerPanel.Entry.Typed(() => field, field.node)
  )

  def value: String = field.value

  val filled: Signal[Boolean] = field.filled

  val framed = true

  override def sent(): Unit = panel.keep(field.value)

  override lazy val node: HtmlElement = panel.node
}
