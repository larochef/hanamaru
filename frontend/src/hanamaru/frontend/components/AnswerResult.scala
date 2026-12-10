package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.AppBus
import hanamaru.shared.answers.*
import hanamaru.shared.questions.QuestionContext
import hanamaru.shared.writing.*

import com.raquo.laminar.api.L.*

/** An answer's result, the same for every exercise ([[AnswerReview]], as the
  * server judged it): the verdict, large, in its colour and sign, what is wrong
  * in a line; what was asked (`asked`), what was sent and what was expected,
  * aligned, each difference marked; written with the stylus, the ink of each
  * character (`ink`), the one in fault marked, each opening its strokes'
  * correction (one with a stroke wrong open at once); the differences listed;
  * the tutor's comment; what else the exercise shows (`more`); and a field to
  * ask the tutor about this answer (`about`).
  */
class AnswerResult(
    bus: AppBus,
    review: AnswerReview,
    asked: Modifier[HtmlElement],
    ink: List[WritingAttempt],
    about: QuestionContext,
    more: Modifier[HtmlElement]*
) extends ReactiveElement {
  import ExerciseFrame.{said, sign, verdictClass}

  private def band: HtmlElement = div(
    cls := "result-band",
    cls := verdictClass(review.judgement),
    span(cls := "result-sign", sign(review.judgement)),
    div(
      div(cls := "result-said", said(review.judgement)),
      review.summary.map(summary =>
        div(cls := "result-summary", Tr(summary.english, summary.french))
      )
    ),
    Option.when(review.byTutor)(
      span(cls := "result-by", Tr("judged by the tutor", "jugé par le tuteur"))
    )
  )

  // a cell as wide as the longer text of its pair, so that the pairs face each
  // other: a word written with kanji faces its reading
  private def cell(compared: Compared, width: Int): HtmlElement = span(
    cls := "result-cell",
    Option.when(width > 1)(
      minWidth := s"calc($width * 1.75rem + ${width - 1} * 2px)"
    ),
    cls := (compared.mark match {
      case Mark.Same    => "is-same"
      case Mark.Differs => "is-differs"
      case Mark.Nearly  => "is-nearly"
      case Mark.Missing => "is-missing"
      case Mark.Extra   => "is-extra"
    }),
    lang := "ja",
    if (compared.mark == Mark.Missing) "＋" else compared.text
  )

  private def row(
      label: String,
      content: Modifier[HtmlElement]
  ): Seq[HtmlElement] =
    Seq(
      span(cls := "result-key", label),
      div(cls := "result-value", content)
    )

  private def side(pieces: List[Compared], widths: List[Int]): HtmlElement =
    if (pieces.forall(_.mark == Mark.Missing))
      span(cls := "result-nothing", Tr("nothing", "rien"))
    else div(cls := "result-cells", pieces.zip(widths).map(cell))

  private def length(text: String): Int = text.codePointCount(0, text.length)

  // kana and kanji only, each as wide as the others: words in French are not
  private def japanese(text: String): Boolean = text.forall(_ > '\u3000')

  // the ink of each character, the one in fault marked, each opening its
  // strokes' correction
  private def inkRow: Option[HtmlElement] = Option.when(ink.nonEmpty) {
    val size = CharacterStrokes.boxSize
    // each character sent, a word written with kanji one per kanji
    val inFault = review.comparison.toList.flatMap(
      _.sent
        .filterNot(_.mark == Mark.Missing)
        .flatMap(compared =>
          List.fill(length(compared.text))(compared.mark != Mark.Same)
        )
        .zipWithIndex
        .collect { case (true, index) => index }
    )
    val open = Var(
      ink.zipWithIndex.collect {
        case (attempt, index)
            if WritingCorrection.outcome(attempt) != WritingOutcome.Right =>
          index
      }.toSet
    )
    div(
      cls := "result-ink",
      div(
        cls := "result-ink-places",
        ink.zipWithIndex.map((attempt, index) =>
          button(
            typ := "button",
            cls := "result-ink-place",
            cls("is-fault") := inFault.contains(index) ||
              WritingCorrection.outcome(attempt) == WritingOutcome.Wrong,
            cls("is-open") <-- open.signal.map(_.contains(index)),
            aria.label := Tr(
              s"Strokes of ${attempt.character}",
              s"Traits de ${attempt.character}"
            ),
            svg.svg(
              svg.viewBox := s"0 0 $size $size",
              svg.cls := "character-ink",
              svg.g(
                svg.cls := "written",
                attempt.strokes.map(stroke =>
                  PenStrokes.polyline(stroke.points)
                )
              )
            ),
            onClick --> (_ =>
              open.update(now =>
                if (now.contains(index)) now - index else now + index
              )
            )
          )
        )
      ),
      children <-- open.signal.map(opened =>
        ink.zipWithIndex.collect {
          case (attempt, index) if opened.contains(index) =>
            StrokesOf(
              bus,
              attempt.character,
              CorrectionView(_, attempt).node
            ).node
        }
      )
    )
  }

  private def comparison: HtmlElement = div(
    cls := "result-comparison",
    row(Tr("Asked", "Énoncé"), asked),
    div(cls := "result-line"),
    review.comparison.toList.flatMap { compared =>
      val widths = compared.sent
        .zip(compared.expected)
        .map((sent, expected) =>
          if (japanese(sent.text) && japanese(expected.text))
            length(sent.text).max(length(expected.text))
          else 1
        )
      row(Tr("Sent", "Envoyé"), side(compared.sent, widths)) ++
        inkRow.toList.flatMap(row(Tr("Your ink", "Ton encre"), _)) ++
        row(Tr("Expected", "Attendu"), side(compared.expected, widths))
    }
  )

  private def faults: Option[HtmlElement] =
    Option.when(review.faults.nonEmpty)(
      ol(
        cls := "result-faults",
        review.faults.map(fault =>
          li(
            cls := verdictClass(fault.judgement),
            Tr(fault.said.english, fault.said.french)
          )
        )
      )
    )

  private def comment: Option[HtmlElement] = review.comment.map(text =>
    div(
      cls := "result-comment",
      span(cls := "result-tutor", "先"),
      div(
        div(cls := "result-who", Tr("The tutor", "Le tuteur")),
        p(text)
      )
    )
  )

  private def discussion: HtmlElement = div(
    cls := "result-discussion",
    p(
      cls := "frame-label",
      Tr("Talk about this answer", "Discuter de cette réponse")
    ),
    AskTutor(bus, Var(about).signal).node
  )

  override lazy val node: HtmlElement = div(
    cls := "answer-result",
    band,
    comparison,
    faults,
    comment,
    more,
    discussion
  )
}

object AnswerResult {

  /** An answer's result, in words, for the tutor: its verdict, what is wrong in
    * a line, and each difference.
    */
  def told(review: AnswerReview): String =
    (List(review.judgement match {
      case Judgement.Right  => "right"
      case Judgement.Nearly => "nearly right"
      case Judgement.Wrong  => "wrong"
    }) ++ review.summary.map(_.english) ++ review.faults.map(_.said.english))
      .mkString("; ")
}
