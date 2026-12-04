package hanamaru.shared.lessons

import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kanji.Kanji

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import sttp.tapir.Schema

/** How far a word or kanji the learner has met is: in its first steps, or past
  * them (a word's production; a kanji's reading and writing).
  */
enum Knowing {
  case Learning, Acquired
}

object Knowing {
  given Schema[Knowing] = Schema.derived
}

/** A unit, as the learner's list of what they know is grouped by: its number,
  * its point, and where it stands for the learner (words of a unit to come are
  * met in free series or the placement).
  */
final case class KnownUnit(number: Int, point: GrammarPoint, place: UnitPlace)

/** Where a unit stands for the learner: left, under way, or to come. */
enum UnitPlace {
  case Left, UnderWay, Ahead
}

object UnitPlace {
  given Schema[UnitPlace] = Schema.derived
}

object KnownUnit {
  given Schema[KnownUnit] = Schema.derived
}

/** A word the learner has met, and how far it is. */
final case class KnownWord(word: DictionaryWord, knowing: Knowing)

object KnownWord {
  given Schema[KnownWord] = Schema.derived
}

/** The words the learner has met of a unit, in its order; of none (`unit`
  * empty), those met outside the units, the first met first.
  */
final case class WordsKnown(unit: Option[KnownUnit], words: List[KnownWord])

object WordsKnown {
  given JsonValueCodec[List[WordsKnown]] = JsonCodecMaker.make
  given Schema[WordsKnown] = Schema.derived
}

/** How far a kanji met is, by its cards: both in their first steps; its reading
  * past them, or its writing alone; both past them, acquired.
  */
enum KanjiStage {
  case Learning, Read, Written, Acquired

  def knowing: Knowing =
    if (this == Acquired) Knowing.Acquired else Knowing.Learning
}

object KanjiStage {
  given Schema[KanjiStage] = Schema.derived
}

/** A kanji the learner has met, and how far it is. */
final case class KnownKanji(kanji: Kanji, stage: KanjiStage)

object KnownKanji {
  given Schema[KnownKanji] = Schema.derived
}

/** The kanji the learner has met of a unit, in its order; of none (`unit`
  * empty), those met outside the units' lists.
  */
final case class KanjiKnown(unit: Option[KnownUnit], kanji: List[KnownKanji])

object KanjiKnown {
  given JsonValueCodec[List[KanjiKnown]] = JsonCodecMaker.make
  given Schema[KanjiKnown] = Schema.derived
}
