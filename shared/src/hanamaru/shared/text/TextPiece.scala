package hanamaru.shared.text

import hanamaru.shared.kana.Romaji

import sttp.tapir.Schema

/** A piece of a text written for the learner, the tutor's answer: as it is
  * written, and, for kanji, their reading in kana, shown small above them.
  */
final case class TextPiece(text: String, reading: Option[String] = None)

object TextPiece {
  given Schema[TextPiece] = Schema.derived

  /** A word written with kanji and its reading, the reading over its kanji
    * alone: the kana it begins and ends with, as written, left without one (行き
    * read いき: い over 行, and き as it is).
    */
  def overKanji(written: String, reading: String): List[TextPiece] = {
    def common(a: String, b: String) =
      a.zip(b)
        .takeWhile((x, y) => Romaji.asHiragana(x.toString) == y.toString)
        .size
    val before = common(written, reading)
    val after = common(
      written.drop(before).reverse,
      reading.drop(before).reverse
    )
    val kanji = written.slice(before, written.length - after)
    val said = reading.slice(before, reading.length - after)
    List(
      Option.when(before > 0)(TextPiece(written.take(before))),
      Some(
        if (said.isEmpty) TextPiece(kanji) else TextPiece(kanji, Some(said))
      ),
      Option.when(after > 0)(TextPiece(written.takeRight(after)))
    ).flatten
  }
}
