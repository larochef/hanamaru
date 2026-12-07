package hanamaru.shared.lessons

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import sttp.tapir.Schema

/** The ways a free practice's sentences are asked: translated from French,
  * their meaning given in French, or read, their reading written in kana.
  */
enum FreeKind {
  case FromFrench, ToFrench, Reading
}

object FreeKind {
  given Schema[FreeKind] = Schema.derived
}

/** What a free practice is on, as the learner chose: the ways its sentences are
  * asked, in turn, and the grammar points (by id), words (by id) and kanji that
  * each sentence is to hold some of, those not held yet first. Nothing chosen
  * of points, words or kanji: all those learned, as often as each other.
  */
final case class FreeChoice(
    kinds: List[FreeKind],
    points: List[String],
    words: List[Long],
    kanji: List[String]
)

object FreeChoice {
  given JsonValueCodec[FreeChoice] = JsonCodecMaker.make
  given Schema[FreeChoice] = Schema.derived
}

/** What a free practice may be on: the ways its sentences can be asked (read
  * only once kanji are met), the grammar points learned, the words met that a
  * sentence can say with them, and the kanji met, by unit.
  */
final case class FreeChoices(
    kinds: List[FreeKind],
    points: List[GrammarPoint],
    words: List[WordsKnown],
    kanji: List[KanjiKnown]
)

object FreeChoices {
  given JsonValueCodec[FreeChoices] = JsonCodecMaker.make
  given Schema[FreeChoices] = Schema.derived
}

/** An exercise of a free practice, the one at `index`: written by the tutor
  * while the learner answered those before, the practice going on as long as
  * they wish.
  */
final case class FreeExercise(
    practice: Long,
    index: Int,
    exercise: LessonExercise
)

object FreeExercise {
  given JsonValueCodec[FreeExercise] = JsonCodecMaker.make
  given Schema[FreeExercise] = Schema.derived
}
