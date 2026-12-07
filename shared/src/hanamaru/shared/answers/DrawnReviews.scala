package hanamaru.shared.answers

import hanamaru.shared.writing.*

/** What an answer's result shows of characters written with the stylus: each
  * place is corrected against the character it asks for, so each is compared as
  * its strokes were judged, a wrong one shown as what it looks like; and each
  * character whose strokes were out of order or wrong, said.
  */
object DrawnReviews {

  /** The places written, against the characters they ask for. */
  def comparison(written: List[WritingAttempt]): Comparison = {
    val pairs = written.map(attempt =>
      WritingCorrection.outcome(attempt) match {
        case WritingOutcome.Right =>
          Compared(attempt.character, Mark.Same) ->
            Compared(attempt.character, Mark.Same)
        case WritingOutcome.StrokeOrder =>
          Compared(attempt.character, Mark.Nearly) ->
            Compared(attempt.character, Mark.Nearly)
        case WritingOutcome.Wrong if attempt.forgotten =>
          Compared("", Mark.Missing) -> Compared(attempt.character, Mark.Extra)
        case WritingOutcome.Wrong =>
          Compared(
            attempt.looksLike.headOption.getOrElse(attempt.character),
            Mark.Differs
          ) -> Compared(attempt.character, Mark.Differs)
      }
    )
    Comparison(pairs.map(_._1), pairs.map(_._2))
  }

  /** Each character written whose strokes were not all right, said. */
  def faults(written: List[WritingAttempt]): List[Fault] =
    written.flatMap(attempt =>
      WritingCorrection.outcome(attempt) match {
        case WritingOutcome.Right       => None
        case WritingOutcome.StrokeOrder =>
          Some(
            Fault(
              Judgement.Nearly,
              Said(
                s"${attempt.character}: a stroke's order or direction",
                s"${attempt.character} : l'ordre ou le sens d'un trait"
              )
            )
          )
        case WritingOutcome.Wrong if attempt.forgotten =>
          Some(
            Fault(
              Judgement.Wrong,
              Said(
                s"${attempt.character}: not remembered",
                s"${attempt.character} : pas retrouvé"
              )
            )
          )
        case WritingOutcome.Wrong =>
          Some(
            Fault(
              Judgement.Wrong,
              Said(
                s"${attempt.character}: to write again, see its strokes",
                s"${attempt.character} : tracé à revoir, voir ses traits"
              )
            )
          )
      }
    )

  /** A character written from memory, judged by its strokes alone. */
  def review(attempt: WritingAttempt): AnswerReview = {
    val judgement = WritingCorrection.outcome(attempt) match {
      case WritingOutcome.Right       => Judgement.Right
      case WritingOutcome.StrokeOrder => Judgement.Nearly
      case WritingOutcome.Wrong       => Judgement.Wrong
    }
    AnswerReview(
      judgement,
      judgement match {
        case Judgement.Nearly                     => Some(nearlySaid)
        case Judgement.Wrong if attempt.forgotten =>
          Some(Said("Not remembered", "Pas retrouvé"))
        case _ => None
      },
      byTutor = false,
      Some(comparison(List(attempt))),
      faults(List(attempt)),
      None
    )
  }

  /** Characters written well but for a stroke's order or direction. */
  val nearlySaid: Said = Said(
    "Well written, but for a stroke's order or direction",
    "Bien écrit, à l'ordre ou au sens d'un trait près"
  )
}
