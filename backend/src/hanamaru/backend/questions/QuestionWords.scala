package hanamaru.backend.questions

import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kana.Romaji

/** The Japanese words a learner writes in a question, in romaji or in Japanese,
  * for the tutor to be given what they are rather than to guess: a word typed a
  * letter off (yuugaku for yuugata) is another word, or none, and the tutor
  * made up a meaning for it. Each with the words of the learner's programme
  * close to it, which they may have meant.
  */
object QuestionWords {

  /** A word of the question: as written, and in kana. */
  final case class Said(written: String, kana: String)

  /** The words of `question`: its romaji made kana (the French words that read
    * as kana too are left to the dictionary: most are no word), and its runs of
    * Japanese.
    */
  def of(question: String): List[Said] =
    raw"[A-Za-zāīūēō']+|[\p{IsHiragana}\p{IsKatakana}ー\p{IsHan}々]+".r
      .findAllIn(question)
      .toList
      .flatMap { written =>
        if (written.head < 128) {
          val kana = Romaji.toKana(written, finished = true)
          Option.when(kana.forall(isKana) && kana.length >= 2)(
            Said(written, kana)
          )
        } else Some(Said(written, written))
      }
      .distinct

  /** The words of `programme` a word in kana may have been meant for: those
    * read one kana off, among words long enough for one kana to be a slip.
    */
  def close(
      kana: String,
      programme: List[DictionaryWord]
  ): List[DictionaryWord] =
    if (kana.length < 3) Nil
    else
      programme.filter(word =>
        word.readings.exists(reading =>
          reading != kana && distance(Romaji.asHiragana(reading), kana) == 1
        )
      )

  private def isKana(character: Char): Boolean =
    (character >= 'ぁ' && character <= 'ゖ') ||
      (character >= 'ァ' && character <= 'ヺ') || character == 'ー'

  // how many kana put in, taken out or changed make one the other
  private def distance(a: String, b: String): Int = {
    val previous = Array.tabulate(b.length + 1)(identity)
    a.foreach { x =>
      var diagonal = previous(0)
      previous(0) += 1
      b.indices.foreach { j =>
        val above = previous(j + 1)
        previous(j + 1) = List(
          above + 1,
          previous(j) + 1,
          diagonal + (if (x == b(j)) 0 else 1)
        ).min
        diagonal = above
      }
    }
    previous(b.length)
  }
}
