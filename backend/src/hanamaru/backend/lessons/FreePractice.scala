package hanamaru.backend.lessons

import hanamaru.backend.reference.{CountedNumbers, Token}
import hanamaru.shared.kana.Romaji
import hanamaru.shared.lessons.{FreeChoice, FreeKind}

import scala.util.Random

/** What a free practice's sentences are on: what the learner chose, else
  * everything learned so far, each item as often as the others. Each sentence
  * holds a few of them, those held least so far first (never yet, at the
  * start), one the tutor could not write on counted as held; once written,
  * everything it holds counts, asked or not.
  */
object FreePractice {

  /** Something a free sentence may hold, counted as it is. */
  enum Item {
    case Point(id: String)
    case Word(id: Long)
    case Kanji(literal: String)
  }

  /** A word met, by its forms, the first as the tutor is told it. */
  final case class Word(id: Long, forms: List[String])

  /** What a practice draws from: the points learned; the words met, those that
    * say what is done or how (`doing`) apart from the others, which would drown
    * them; the kanji met, each with the words met written with it, its writing
    * with it first.
    */
  final case class Pool(
      points: List[CurriculumPoint],
      doing: List[Word],
      others: List[Word],
      kanji: Map[String, List[Word]]
  ) {
    def words: List[Word] = doing ++ others
  }

  /** How many sentences held each item, and how many times the tutor wrote
    * nothing on it.
    */
  final case class Tally(held: Map[Item, Int], failed: Map[Item, Int]) {
    def heldIn(items: Set[Item]): Tally = copy(held = counted(held, items))
    def failedOn(items: Set[Item]): Tally =
      copy(failed = counted(failed, items))

    /** Those held or failed least first, those failed least among them, the
      * others in any order: an item failed on counts as held, so that the
      * target drawn again after a failure is another, even among few chosen.
      */
    def ranked[A](all: List[A], item: A => Item, random: Random): List[A] =
      random
        .shuffle(all)
        .sortBy { each =>
          val failures = failed.getOrElse(item(each), 0)
          (held.getOrElse(item(each), 0) + failures, failures)
        }

    private def counted(counts: Map[Item, Int], items: Set[Item]) =
      items.foldLeft(counts)((done, item) =>
        done.updated(item, done.getOrElse(item, 0) + 1)
      )
  }

  object Tally {
    val empty: Tally = Tally(Map.empty, Map.empty)
  }

  /** What the analyser calls the words that say what is done or how things are,
    * drawn apart from the others, each with the point that a sentence needs to
    * say them (a verb without ます learned can only be said with what is not
    * learned yet): before it, not drawn.
    */
  val doingFrom: Map[String, String] =
    Map("動詞" -> "masu", "形容詞" -> "i-adjectives")

  /** How many kanji learned a sentence to read is to show several of. */
  val manyKanji = 10

  /** How many different kanji a sentence to read shows at least, once many are
    * learned.
    */
  val kanjiToRead = 3

  /** The ways of asking chosen, in turn. */
  def kindAt(kinds: List[FreeKind], index: Int): FreeKind =
    kinds(index % kinds.size)

  /** What the next exercise is to hold: points, words and kanji among those
    * chosen (all of a kind, none of it chosen), held least so far first.
    * Without words chosen, one that says what is done or how, and others. A
    * kanji, chosen, or to be read when none is, comes in a word met written
    * with it; any of those it was drawn among will do. A sentence to read, once
    * many kanji are learned, shows several.
    */
  def target(
      pool: Pool,
      choice: FreeChoice,
      tally: Tally,
      kind: FreeKind,
      random: Random
  ): TextWriter.Target = {
    def ranked[A](all: List[A], item: A => Item) =
      tally.ranked(all, item, random)
    val pointsChosen =
      pool.points.filter(point => choice.points.contains(point.id))
    val points = ranked(
      if (pointsChosen.isEmpty) pool.points else pointsChosen,
      point => Item.Point(point.id)
    ).take(1)
    val wordsChosen = pool.words.filter(word => choice.words.contains(word.id))
    val ofWords = (word: Word) => Item.Word(word.id)
    val words =
      if (wordsChosen.nonEmpty)
        ranked(wordsChosen, ofWords).take(2)
      else
        ranked(pool.doing, ofWords).take(1) ++
          ranked(pool.others, ofWords).take(1)
    val kanjiChosen = pool.kanji.keys.toList.filter(choice.kanji.contains)
    // any of them written will do, those drawn being only offered
    val kanjiTaken =
      if (kanjiChosen.nonEmpty) kanjiChosen
      else if (kind == FreeKind.Reading) pool.kanji.keys.toList
      else Nil
    val kanjiNeeded =
      if (kind == FreeKind.Reading && kanjiTaken.size >= manyKanji) kanjiToRead
      else 1
    val kanji = ranked(kanjiTaken, Item.Kanji(_))
      .take(kanjiNeeded)
    val inKanji = kanji.flatMap(literal =>
      ranked(
        pool.kanji(literal).filterNot(word => words.exists(_.id == word.id)),
        ofWords
      ).headOption
    )
    TextWriter.Target(
      points,
      words ++ inKanji,
      kanji,
      kanjiTaken.toSet,
      kanjiNeeded
    )
  }

  /** Everything of the pool an exercise's sentences hold: the points they show,
    * the words they use (by their tokens), the kanji they are shown with (the
    * words `written` in kanji, as they are shown).
    */
  def held(
      pool: Pool,
      tokens: List[Token],
      written: List[String]
  ): Set[Item] = {
    val points = pool.points
      .filter(_.shownIn(tokens).nonEmpty)
      .map(point => Item.Point(point.id))
    val words = pool.words
      .filter(word => uses(tokens, word.forms.toSet))
      .map(word => Item.Word(word.id))
    val kanji = pool.kanji.keys
      .filter(literal => written.exists(_.contains(literal)))
      .map(Item.Kanji(_))
    (points ++ words ++ kanji).toSet
  }

  /** Whether the tokens use a word of these forms. */
  def uses(tokens: List[Token], forms: Set[String]): Boolean =
    CountedNumbers
      .wholeIn(tokens, forms)
      .exists(token =>
        forms(token.dictionaryForm) || forms(token.surface) ||
          forms(Romaji.asHiragana(token.dictionaryForm))
      )
}
