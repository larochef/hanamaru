package hanamaru.shared.lessons

import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kanji.Kanji

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import sttp.tapir.Schema

/** How far a word or kanji of the learner's lists is: not met yet (a kanji of a
  * unit, shown beside those met), in its first steps, or past them (a word's
  * production; a kanji's reading and writing).
  */
enum Knowing {
  case NotMet, Learning, Acquired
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

/** How far a kanji is, by its cards: not met yet (no card); both in their first
  * steps; its reading past them, or its writing alone; both past them,
  * acquired.
  */
enum KanjiStage {
  case NotMet, Learning, Read, Written, Acquired

  def knowing: Knowing = this match {
    case NotMet   => Knowing.NotMet
    case Acquired => Knowing.Acquired
    case _        => Knowing.Learning
  }
}

object KanjiStage {
  given Schema[KanjiStage] = Schema.derived
}

/** A kanji of the learner's lists, and how far it is. */
final case class KnownKanji(kanji: Kanji, stage: KanjiStage)

object KnownKanji {
  given Schema[KnownKanji] = Schema.derived
}

/** A unit's kanji, in its order, those not met yet among them; of none (`unit`
  * empty), those met outside the units' lists.
  */
final case class KanjiKnown(unit: Option[KnownUnit], kanji: List[KnownKanji])

object KanjiKnown {
  given JsonValueCodec[List[KanjiKnown]] = JsonCodecMaker.make
  given Schema[KanjiKnown] = Schema.derived
}
