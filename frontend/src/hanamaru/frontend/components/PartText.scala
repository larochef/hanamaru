package hanamaru.frontend.components

import hanamaru.shared.text.*

import com.raquo.laminar.api.L.*

/** A word of a sentence as the server says to show it: in kana, in kanji, or in
  * kanji with its reading above them alone.
  */
class PartText(part: SentencePart) extends ReactiveElement {

  private val rubyTag = htmlTag("ruby")
  private val rtTag = htmlTag("rt")

  override lazy val node: HtmlElement = span(
    (part.written, part.shownAs) match {
      case (Some(written), KanjiShown.Kanji) => written
      // the reading over the kanji alone, not over the kana after them
      case (Some(written), KanjiShown.WithReading) =>
        TextPiece
          .overKanji(written, part.text)
          .map(piece =>
            piece.reading.fold[Modifier[HtmlElement]](piece.text)(reading =>
              rubyTag(piece.text, rtTag(reading))
            )
          )
      case _ => part.text
    }
  )
}
