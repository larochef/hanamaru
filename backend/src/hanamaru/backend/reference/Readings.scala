package hanamaru.backend.reference

import hanamaru.shared.text.TextPiece

/** A text written for the learner, French and Japanese mixed (the tutor's
  * answer), its kanji given their reading: each run of Japanese with kanji read
  * by the analyser (`tokens`), word by word as a sentence is laid out
  * ([[SentenceLayout]]: 私 is わたし, 何 なん or なに), the reading over the kanji alone
  * (食 read た in 食べる). A run the analyser does not give back as written is left
  * as it is.
  */
object Readings {

  def of(text: String, tokens: String => List[Token]): List[TextPiece] =
    joined(runs(text).flatMap { (run, japanese) =>
      if (japanese && run.exists(SentenceLayout.isKanji)) read(run, tokens)
      else List(TextPiece(run))
    })

  private def isJapanese(character: Char): Boolean =
    (character >= 'ぁ' && character <= 'ゖ') ||
      (character >= 'ァ' && character <= 'ヺ') || character == 'ー' ||
      SentenceLayout.isKanji(character)

  // the text cut where it goes from Japanese to anything else, and back
  private def runs(text: String): List[(String, Boolean)] =
    if (text.isEmpty) Nil
    else {
      val japanese = isJapanese(text.head)
      val (run, rest) = text.span(isJapanese(_) == japanese)
      (run, japanese) :: runs(rest)
    }

  private def read(
      run: String,
      tokens: String => List[Token]
  ): List[TextPiece] = {
    val words = tokens(run)
    if (words.map(_.surface).mkString != run) List(TextPiece(run))
    else
      SentenceLayout
        .laidOut(words, _ => false)
        .flatMap(part =>
          part.written.fold(List(TextPiece(part.text)))(written =>
            TextPiece.overKanji(written, part.text)
          )
        )
  }

  // pieces without a reading, one after the other, made one
  private def joined(pieces: List[TextPiece]): List[TextPiece] =
    pieces.foldRight(List.empty[TextPiece]) {
      case (TextPiece(text, None), TextPiece(next, None) :: rest) =>
        TextPiece(text + next) :: rest
      case (piece, rest) => piece :: rest
    }
}
