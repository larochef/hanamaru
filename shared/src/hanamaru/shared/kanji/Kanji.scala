package hanamaru.shared.kanji

import hanamaru.shared.answers.AnswerReview
import hanamaru.shared.characters.{AnswerKept, CharacterAsked}
import hanamaru.shared.dictionary.DictionaryWord

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import sttp.tapir.Schema

/** A kanji: its school grade (1 to 6; 8 for the rest of the jōyō list), its
  * stroke count, its frequency rank in newspapers, its readings (on, in
  * katakana; kun, in hiragana, the okurigana after a dot), and its meanings, in
  * French when KANJIDIC2 has them (`inEnglish` otherwise); for the kanji the
  * units teach, what its drawing shows and how it gives its meaning, in French.
  */
final case class Kanji(
    literal: String,
    grade: Option[Int],
    strokes: Int,
    frequency: Option[Int],
    on: List[String],
    kun: List[String],
    meanings: List[String],
    inEnglish: Boolean,
    story: Option[String] = None
)

/** A kanji with words of the core vocabulary written with it, the most basic
  * first.
  */
final case class KanjiDetail(kanji: Kanji, words: List[DictionaryWord])

object Kanji {
  given JsonValueCodec[List[Kanji]] = JsonCodecMaker.make
  given Schema[Kanji] = Schema.derived
}

object KanjiDetail {
  given JsonValueCodec[KanjiDetail] = JsonCodecMaker.make
  given Schema[KanjiDetail] = Schema.derived
}

/** A kanji exercise of a lesson session: the kanji, the word it is asked in (a
  * word the learner knows) and how it is shown (`shown`: the kanji the units
  * teach as themselves, the others in kana, 友だち), what is asked, and whether it
  * is asked for the first time (the kanji then shown first, and written guided
  * first). Read, the word's characters (`characters`), the reading of each
  * other kanji the learner does not read yet given, so that only the kanji
  * asked is read; new in a focus, the words it is read in there (`readIn`), and
  * the other words the learner has met written with it (`writtenWith`): all
  * asked with it from then on.
  */
final case class KanjiExercise(
    kanji: Kanji,
    word: DictionaryWord,
    shown: String,
    asked: CharacterAsked,
    isNew: Boolean,
    characters: List[ShownCharacter] = Nil,
    readIn: List[ShownWord] = Nil,
    writtenWith: List[ShownWord] = Nil
)

/** A character of a word as shown, with its reading (`reading`, in hiragana)
  * when it is given: a kanji the learner does not read yet, beside the one
  * asked.
  */
final case class ShownCharacter(character: String, reading: Option[String])

/** A word as shown ([[KanjiExercise]]), its characters with the readings given.
  */
final case class ShownWord(
    word: DictionaryWord,
    shown: String,
    characters: List[ShownCharacter]
)

/** A kanji's reading in a word, as typed (in kana). */
final case class KanjiReadingAnswer(
    kanji: String,
    word: Long,
    typed: String,
    kept: AnswerKept = AnswerKept.AsReview
)

/** A reading judged: right or not, the word's reading, and, the word wrong but
  * the kanji's own part of it right, that part (`kanjiRead`): the kanji is read
  * right; its result as every exercise shows it.
  */
final case class KanjiReadingVerdict(
    right: Boolean,
    reading: String,
    kanjiRead: Option[String],
    review: AnswerReview
)

object KanjiExercise {
  given JsonValueCodec[List[KanjiExercise]] = JsonCodecMaker.make
  given Schema[KanjiExercise] = Schema.derived
}

object ShownCharacter {
  given Schema[ShownCharacter] = Schema.derived
}

object ShownWord {
  given Schema[ShownWord] = Schema.derived
}

object KanjiReadingAnswer {
  given JsonValueCodec[KanjiReadingAnswer] = JsonCodecMaker.make
  given Schema[KanjiReadingAnswer] = Schema.derived
}

object KanjiReadingVerdict {
  given JsonValueCodec[KanjiReadingVerdict] = JsonCodecMaker.make
  given Schema[KanjiReadingVerdict] = Schema.derived
}
