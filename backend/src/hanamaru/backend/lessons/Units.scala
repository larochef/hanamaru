package hanamaru.backend.lessons

import hanamaru.backend.learner.*
import hanamaru.backend.reference.Dictionary
import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kana.*
import hanamaru.shared.learner.Grade
import hanamaru.shared.lessons.*

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** The curriculum's units: each point with its theme, its words, found in the
  * dictionary, and its symbols: the hiragana for the first unit, the katakana
  * for the second, then kanji, given what is known of them (`kanji`: their
  * school grade, strokes and parts, once the kanji are ready). The unit under
  * way is the first not acquired: its point practised, most of its words stable
  * and its symbols learned. The vocabulary and symbols practised come from it,
  * and the next unit opens only once it is acquired. The first unit's words
  * wait until its hiragana are all met: they are written with them.
  */
final class Units(
    points: List[CurriculumPoint],
    dictionary: () => Option[Dictionary],
    learner: LearnerStore,
    kanji: () => Option[String => Option[KanjiFacts]]
) {
  import Units.*

  private val found = ConcurrentHashMap[String, List[DictionaryWord]]()
  // what is known of the units' kanji, read once
  @volatile private var facts: Option[Map[String, KanjiFacts]] = None
  // the kanji by unit, for the kanji met in each unit, the unit under way and
  // the kanji kept for the units left
  @volatile private var spread: Option[
    (
        (Map[String, List[String]], Int, Map[String, List[String]]),
        Map[String, List[String]]
    )
  ] = None

  /** A unit's kanji ([[kanjiByUnit]]), for the kanji the learner has met in
    * each unit, the unit under way, and the kanji kept for the units left; none
    * known until the kanji and the dictionary are ready. A unit left the first
    * time its kanji are asked for has them kept from then on.
    */
  def kanjiOf(point: CurriculumPoint): Option[List[String]] =
    kanjiByUnitNow().map(_.getOrElse(point.id, Nil))

  private def kanjiByUnitNow(): Option[Map[String, List[String]]] =
    for {
      known <- kanji()
      _ <- dictionary()
    } yield {
      val written = points.map(each => each.id -> carriers(wordsOf(each)))
      val all = facts.getOrElse {
        val read = written
          .flatMap(_._2)
          .flatMap(_.map(_.toString))
          .distinct
          .flatMap(literal => known(literal).map(literal -> _))
          .toMap
        facts = Some(read)
        read
      }
      val leftAt = learner.unitsLeftAt()
      val underWay =
        points.indexWhere(point => !leftAt.contains(point.id)) match {
          case -1    => points.size
          case index => index
        }
      // a kanji met in the first unit left after it was met, else in the unit
      // under way
      val leftTeaching = points
        .take(underWay)
        .drop(firstUnitWithKanji)
        .map(point => point.id -> leftAt(point.id))
      val met = learner
        .cards(ItemKind.Kanji)
        .groupMapReduce(_.key)(_.firstReviewed)(_ min _)
        .toList
        .sortBy((literal, at) => (at, literal))
        .groupBy((_, at) =>
          leftTeaching
            .find(_._2 >= at)
            .map(_._1)
            .orElse(points.lift(underWay).map(_.id))
        )
        .collect { case (Some(unit), kanji) =>
          unit -> kanji.sortBy((literal, at) => (at, literal)).map(_._1)
        }
      val kept = learner.unitKanji()
      val key = (met, underWay, kept)
      spread
        .filter(_._1 == key)
        .fold {
          val byUnit =
            kanjiByUnit(written, all.get, met, underWay, kept).toMap
          val newlyLeft = points
            .take(underWay)
            .drop(firstUnitWithKanji)
            .map(_.id)
            .filterNot(kept.contains)
          if (newlyLeft.nonEmpty) {
            learner.keepUnitKanji(
              newlyLeft.map(unit => unit -> byUnit.getOrElse(unit, Nil)).toMap
            )
            val nowKept =
              kept ++ newlyLeft.map(unit => unit -> byUnit.getOrElse(unit, Nil))
            spread = Some((met, underWay, nowKept) -> byUnit)
          } else spread = Some(key -> byUnit)
          byUnit
        }(_._2)
    }

  /** The kanji every unit teaches, all of them (none known until the kanji and
    * the dictionary are ready).
    */
  def allKanji: Set[String] =
    points.flatMap(kanjiOf(_).getOrElse(Nil)).toSet

  /** A unit's symbols: the kana of its script for the first two, else its kanji
    * (none known until the kanji are ready).
    */
  def symbolsOf(point: CurriculumPoint): Option[Symbols] =
    kanaScriptOf(point) match {
      case Some(script) =>
        Some(
          Symbols(
            SymbolKind.fromScript(script),
            Kana.taught.filter(_.script == script).map(_.character)
          )
        )
      case None =>
        kanjiOf(point).map(Symbols(SymbolKind.Kanji, _))
    }

  /** The kana script a unit teaches, for the first two units. */
  def kanaScriptOf(point: CurriculumPoint): Option[Script] =
    points.indexWhere(_.id == point.id) match {
      case 0 => Some(Script.Hiragana)
      case 1 => Some(Script.Katakana)
      case _ => None
    }

  /** The cards of the units' items, read at once to judge many of them. */
  def standing(): Standing = Standing(
    List(ItemKind.Word, ItemKind.Grammar, ItemKind.Kana, ItemKind.Kanji)
      .flatMap(kind => learner.cards(kind).map(card => (kind, card)))
      .groupMap((kind, card) => (kind, card.key))(_._2)
  )

  /** A unit's words, those the dictionary has, in the order written. */
  def wordsOf(point: CurriculumPoint): List[DictionaryWord] =
    Option(found.get(point.id)).getOrElse {
      dictionary().fold(Nil) { words =>
        val resolved = point.words
          .flatMap { written =>
            written.split('#') match {
              // an entry named by its number, when its form is no guide
              case Array(_, id) => words.words(List(id.toLong))
              case _            =>
                val (form, reading) = written.split('|') match {
                  case Array(form, reading) => (form, Some(reading))
                  case _                    => (written, None)
                }
                chosen(words.withForm(form), form, reading)
            }
          }
          .distinctBy(_.id)
        found.put(point.id, resolved)
        resolved
      }
    }

  /** Where a unit stands, from the cards as they are. */
  def progressOf(point: CurriculumPoint, now: Standing): UnitStanding = {
    val words = wordsOf(point)
    val symbols = symbolsOf(point)
    UnitStanding(
      point,
      words,
      words.count(word => now.stable(word.id)),
      (acquiredShare * words.size).ceil.toInt,
      now.practised(point.id),
      symbols,
      symbols.fold(0)(_.characters.count(now.symbolPassed)),
      // the first unit's words are written in hiragana: they come once its
      // hiragana are met; a kanji comes once a word written with it is known,
      // and the second unit's words are not in katakana: none waits
      symbols
        .filter(_.kind == SymbolKind.Hiragana)
        .forall(_.characters.forall(now.symbolMet))
    )
  }

  /** The unit under way, where it stands: the first the learner has not moved
    * on from, acquired or not (an acquired one waits for the learner to move
    * on, or to go on practising it); none once every unit is left. A unit is
    * not acquired while its symbols are not learned, the kanji not ready.
    */
  def current: Option[UnitStanding] = {
    val left = learner.unitsLeft()
    points.find(point => !left(point.id)).map(progressOf(_, standing()))
  }

  /** Once the unit under way is acquired: it and the units right after it
    * acquired too (by a placement, or practised ahead), which the learner
    * leaves together; then the unit that comes next, none past the last.
    */
  def onward: Option[(List[CurriculumPoint], Option[CurriculumPoint])] = {
    val left = learner.unitsLeft()
    val now = standing()
    val ahead = points.dropWhile(point => left(point.id))
    val (acquired, rest) =
      ahead.span(point => progressOf(point, now).acquired)
    Option.when(acquired.nonEmpty)(acquired -> rest.headOption)
  }

  /** The unit under way, the learner knowing it already: its point, its words
    * (both ways) and its symbols (read and written), each card not past its
    * first steps reviewed as known, to be confirmed at its next review, as a
    * placement does; then left. Refused while its symbols are not known yet
    * (the kanji not ready).
    */
  def declaredKnown(at: Instant): Either[String, Unit] =
    current.toRight("Every unit is left").flatMap { unit =>
      unit.symbols.toRight("The kanji are not ready").map { symbols =>
        val now = standing()
        def known(kind: ItemKind, key: String, card: CardKind): Unit =
          if (!now.passed(kind, key, card)) {
            val _ = learner.reviewed(
              kind,
              key,
              card,
              Grade.Easy,
              "known",
              at,
              ReviewSource.Declared,
              toConfirm = true
            )
          }
        known(ItemKind.Grammar, unit.point.id, CardKind.Usage)
        unit.words.foreach(word =>
          List(CardKind.Production, CardKind.Meaning)
            .foreach(known(ItemKind.Word, word.id.toString, _))
        )
        symbols.characters.foreach(symbol =>
          List(CardKind.Reading, CardKind.Writing)
            .foreach(known(now.kindOf(symbol), symbol, _))
        )
        learner.leaveUnits(List(unit.point.id), at)
      }
    }

  /** Moves the learner on from the unit under way, once it is acquired, and
    * from those right after it acquired too ([[onward]]).
    */
  def moveOn(at: Instant): Unit =
    onward.foreach((acquired, _) => learner.leaveUnits(acquired.map(_.id), at))

  /** Every unit, in order, as the learner's lists name it: numbered from 1, and
    * where it stands for them.
    */
  def numbered: List[(CurriculumPoint, KnownUnit)] = {
    val now = soFar.size
    points.zipWithIndex.map((point, index) =>
      point -> KnownUnit(
        index + 1,
        point.summary,
        // past the last unit, all left
        if (index + 1 < now || current.isEmpty) UnitPlace.Left
        else if (index + 1 == now) UnitPlace.UnderWay
        else UnitPlace.Ahead
      )
    )
  }

  /** The words the learner has met, of every unit, written with a kanji as the
    * units assign kanji ([[carriers]]): those it is asked in once learned, in
    * the units' order.
    */
  def wordsMetWith(literal: String, now: Standing): List[DictionaryWord] =
    points
      .flatMap(wordsOf)
      .distinctBy(_.id)
      .filter(word =>
        now.wordMet(word.id) && carriers(List(word)).exists(_.contains(literal))
      )

  /** The units up to the one under way (all of them past the last), in order.
    */
  def soFar: List[CurriculumPoint] = current.fold(points)(standing =>
    points.takeWhile(_.id != standing.point.id) :+ standing.point
  )
}

/** What a unit's kanji are chosen by: its school grade, its strokes, the kanji
  * it is drawn from (親: 立, 木, 見), and its frequency rank in newspapers.
  */
final case class KanjiFacts(
    grade: Int,
    strokes: Int,
    parts: List[String],
    frequency: Option[Int] = None
)

/** A unit's symbols: their kind, and the characters. */
final case class Symbols(kind: SymbolKind, characters: List[String])

/** Where a unit stands: its words and how many are stable (and needed), its
  * point practised, its symbols and how many are learned, and whether its
  * hiragana are all met (the first unit's words wait for them; no other unit's
  * words wait).
  */
final case class UnitStanding(
    point: CurriculumPoint,
    words: List[DictionaryWord],
    stable: Int,
    wordsNeeded: Int,
    practised: Boolean,
    symbols: Option[Symbols],
    symbolsLearned: Int,
    symbolsMet: Boolean
) {
  def wordsAcquired: Boolean = stable >= wordsNeeded

  def symbolsLearnedAll: Boolean =
    symbols.exists(_.characters.size == symbolsLearned)

  def acquired: Boolean = practised && wordsAcquired && symbolsLearnedAll
}

/** The cards of the units' items, as they stand: an item passed once its cards
  * have passed their first steps ([[ItemCard.passed]]).
  */
final case class Standing(cards: Map[(ItemKind, String), List[ItemCard]]) {

  /** A card past its first steps. */
  def passed(kind: ItemKind, key: String, card: CardKind): Boolean =
    cards
      .get((kind, key))
      .exists(_.exists(each => each.kind == card && each.passed))

  /** A word whose production has passed its first steps. */
  def stable(word: Long): Boolean =
    passed(ItemKind.Word, word.toString, CardKind.Production)

  /** A point practised: its exercises passed (or placed). */
  def practised(point: String): Boolean =
    passed(ItemKind.Grammar, point, CardKind.Usage)

  /** What a symbol is: a kana, else a kanji. */
  def kindOf(symbol: String): ItemKind =
    if (Kana.find(symbol).isDefined) ItemKind.Kana else ItemKind.Kanji

  /** A kana or kanji learned: read and written past their first steps. */
  def symbolPassed(symbol: String): Boolean =
    List(CardKind.Reading, CardKind.Writing)
      .forall(passed(kindOf(symbol), symbol, _))

  /** A word met: with a card. */
  def wordMet(word: Long): Boolean =
    cards.contains((ItemKind.Word, word.toString))

  /** A kana or kanji's reading or writing past its first steps. */
  def symbolCardPassed(symbol: String, card: CardKind): Boolean =
    passed(kindOf(symbol), symbol, card)

  /** A kana or kanji met: with a card. */
  def symbolMet(symbol: String): Boolean =
    cards.contains((kindOf(symbol), symbol))
}

object Units {

  /** The share of a unit's words that must be stable for it to be acquired. */
  val acquiredShare = 0.8

  /** The school grades whose kanji the units teach. */
  val kanjiGrades = 2

  /** A kanji of a later grade among this many most frequent is taught with
    * those, however many strokes it has: a unit's few hard kanji at most, and
    * its parts known first, keep it in its place.
    */
  val mostFrequent = 500

  /** Kanji of a later grade, less frequent in newspapers, taught all the same:
    * their words are everyday ones (駅, 飲む); 良 for 良い, else written よい where いい
    * is asked, and taken for it.
    */
  val pulledForward: Set[String] =
    ("良駅飲悪寝暑寒忙暗短冷静館屋旅習遊借服歯洗忘泳甘薬降座飛橋危覚押払遅困熱晩飯" +
      "漢勉猫窓痛返笑夢").map(_.toString).toSet

  /** Kanji taught in a unit chosen by hand, whatever their worth: 私, 園 and 忘
    * earlier, their words written often; 両, of few words, with 両替.
    */
  val setIn: Map[String, String] =
    Map("私" -> "ta", "園" -> "plain", "忘" -> "no-ga-suki", "両" -> "te-oku")

  /** Whether the units teach a kanji, by what is known of it. */
  def teaches(literal: String, facts: KanjiFacts): Boolean =
    facts.grade <= kanjiGrades || pulledForward(literal) ||
      facts.frequency.exists(_ <= mostFrequent)

  /** The most kanji a unit teaches, the numerals aside. */
  val kanjiPerUnit = 6

  /** The numerals, taught together beyond [[kanjiPerUnit]] in the first unit
    * whose words have them (that of the numbers): simple, learned as a set.
    */
  val numerals: Set[String] = "一二三四五六七八九十百千万".map(_.toString).toSet

  /** The words a kanji can be learned in: those usually written with kanji
    * (分かる, usually in kana, cannot carry 分), as they are written first. The
    * kanji's assignment and its practice go by the same words.
    */
  def carriers(words: List[DictionaryWord]): List[String] =
    words.filterNot(_.usuallyKana).flatMap(_.writings.headOption)

  /** The units before this one teach no kanji: the kana are still being
    * settled.
    */
  val firstUnitWithKanji = 2

  /** The strokes from this many on make a kanji hard to write. */
  val hardStrokes = 10

  /** The most hard kanji a unit teaches. */
  val hardPerUnit = 3

  /** Each unit's kanji, from its words as they are written (`written`, unit by
    * unit: [[carriers]]): those of the first school grades ([[teaches]]). None
    * in the first units, while the kana settle. The units left (before
    * `underWay`) have the kanji kept for them (`kept`); one not kept yet, the
    * kanji the learner met in it (`met`, by unit, in the order met), however
    * many, filled up with kanji never met, to catch up. The unit under way
    * keeps those met in it, and is filled up too. A unit filled up takes, among
    * the kanji of the words so far, the numerals all together, then the most
    * worth it ([[worth]]): a kanji comes some units after its words, which are
    * first learned in kana. A kanji set in a unit by hand ([[setIn]]) waits for
    * it, and comes first there. At most a few per unit, a few hard ones among
    * them; any still waiting after the last unit go with it.
    */
  def kanjiByUnit(
      written: List[(String, List[String])],
      facts: String => Option[KanjiFacts],
      met: Map[String, List[String]] = Map.empty,
      underWay: Int = 0,
      kept: Map[String, List[String]] = Map.empty
  ): List[(String, List[String])] = {
    def kanjiIn(forms: List[String]) = forms
      .flatMap(_.map(_.toString))
      .filter(literal => facts(literal).exists(teaches(literal, _)))
      .distinct
    val taught = kanjiIn(written.flatMap(_._2)).toSet
    // how many words of the units each is written in
    val words = written.flatMap(_._2).distinct
    val inWords =
      taught.map(literal => literal -> words.count(_.contains(literal))).toMap
    def partsOf(literal: String) =
      facts(literal).fold(Nil)(_.parts.filter(taught))
    val partOf = taught.toList
      .flatMap(literal => partsOf(literal).map(_ -> literal))
      .groupMapReduce(_._1)(_ => 1)(_ + _)
    // the first unit whose words have it alone, as kanji (雨, 赤い): from
    // then on it means something by itself, not only within another word
    // (東 in 東京, until ひがし comes)
    def isAlone(literal: String, word: String) =
      word.contains(literal) && word.forall(character =>
        character.toString == literal || facts(character.toString).isEmpty
      )
    def firstUnit(found: (String, String) => Boolean) = taught.flatMap {
      literal =>
        written.indexWhere(_._2.exists(found(literal, _))) match {
          case -1    => None
          case index => Some(literal -> index)
        }
    }.toMap
    val aloneFrom = firstUnit(isAlone)
    val wordFrom = firstUnit((literal, word) => word.contains(literal))
    // a part whose word has not come yet is not waited for (可 in 歌)
    def partsKnown(literal: String, known: Set[String], index: Int) =
      partsOf(literal)
        .filter(wordFrom.get(_).exists(_ <= index))
        .forall(known)
    def worthOf(literal: String, known: Set[String], index: Int) =
      worth(
        inWords.getOrElse(literal, 0),
        partOf.getOrElse(literal, 0),
        facts(literal).fold(1)(_.strokes),
        partsKnown(literal, known, index),
        aloneFrom.get(literal).exists(_ <= index)
      ) * waited(index - wordFrom.getOrElse(literal, index))
    // the strokes still to learn: its own, but for those of its parts known
    // (読, 言 and 売 known: none); a kanji is hard by them
    def hard(literal: String, known: Set[String]) =
      facts(literal).exists(each =>
        each.strokes - partsOf(literal)
          .filter(known)
          .flatMap(facts(_).map(_.strokes))
          .sum >= hardStrokes
      )
    def metIn(unit: String) = met.getOrElse(unit, Nil).filter(taught)
    // a unit left fills up with kanji neither met nor kept elsewhere
    val reserved = met.values.flatten.toSet ++ kept.values.flatten
    // the unit a kanji is set in by hand, when it is among these
    val setAt = setIn.flatMap((literal, unit) =>
      Some(written.indexWhere(_._1 == unit)).filter(_ >= 0).map(literal -> _)
    )
    // those already in, then the numerals, those set by hand, the most worth it
    def filled(index: Int, already: List[String], placed: Set[String]) = {
      // a kanji a later unit writes alone waits for it: learned by itself,
      // not through a word it only helps write (東, in 東京, until ひがし)
      val pool = kanjiIn(written.take(index + 1).flatMap(_._2))
        .filterNot(literal =>
          placed(literal) || already.contains(literal) ||
            aloneFrom.get(literal).exists(_ > index) ||
            setAt.get(literal).exists(_ > index)
        )
      val ranked = pool.sortBy(literal =>
        (
          !numerals(literal),
          !setAt.contains(literal),
          -worthOf(literal, placed, index),
          pool.indexOf(literal)
        )
      )
      ranked.foldLeft(already) { (taken, literal) =>
        def isHard(each: String) = hard(each, placed ++ taken)
        if (numerals(literal)) taken :+ literal
        else if (
          taken.size >= kanjiPerUnit ||
          (isHard(literal) && taken.count(isHard) >= hardPerUnit)
        ) taken
        else taken :+ literal
      }
    }
    val (byUnit, _) = written.zipWithIndex.foldLeft(
      (Vector.empty[(String, List[String])], Set.empty[String])
    ) { case ((done, placed), ((unit, _), index)) =>
      val kanji =
        if (index < firstUnitWithKanji) Nil
        else if (index < underWay)
          kept
            .get(unit)
            .getOrElse(
              filled(index, metIn(unit).filterNot(placed), placed ++ reserved)
            )
        else if (index == underWay)
          filled(index, metIn(unit).filterNot(placed), placed)
        else filled(index, Nil, placed)
      (done :+ (unit -> kanji), placed ++ kanji)
    }
    // what is still waiting goes with the last unit, not lost
    val placed = byUnit.flatMap(_._2).toSet
    val left = kanjiIn(written.flatMap(_._2)).filterNot(placed)
    byUnit.lastOption
      .fold(byUnit)((id, kanji) => byUnit.init :+ (id -> (kanji ++ left)))
      .toList
  }

  /** How much more a kanji is worth once its first word has waited `units`
    * units: twice as much after [[waitedUnits]], and so on, so that one in few
    * words (私, in 私 alone) still comes.
    */
  def waited(units: Int): Double = 1 + units.max(0) / waitedUnits

  /** The units a kanji's word waits for its worth to double ([[waited]]). */
  val waitedUnits = 3.0

  /** What learning a kanji is worth: the words of the units written with it,
    * and the kanji it is a part of (女 in 姉 and 妹: learned first, they come
    * easier), against its strokes; half as much while one of its parts is not
    * known yet, and half as much when no word has it alone (東, only in 東京).
    */
  def worth(
      inWords: Int,
      partOf: Int,
      strokes: Int,
      partsKnown: Boolean,
      alone: Boolean = true
  ): Double =
    (inWords + 0.5 * partOf) / math.pow(strokes.max(1), 0.75) *
      (if (partsKnown) 1 else 0.5) * (if (alone) 1 else 0.5)

  /** The dictionary's word a unit means by a form (and a reading): one with
    * that reading if given; else one written so first, or read so first when
    * written in kana; the most basic in the core vocabulary first.
    */
  def chosen(
      entries: List[DictionaryWord],
      form: String,
      reading: Option[String]
  ): Option[DictionaryWord] = {
    val kana = form.forall(character =>
      character >= 'ぁ' && character <= 'ヶ' || character == 'ー'
    )
    entries
      .filter(entry =>
        reading.forall(entry.readings.map(Romaji.asHiragana).contains)
      )
      .sortBy(entry =>
        (
          // the form as the word is usually written
          !(entry.writings.headOption.contains(form) ||
            (kana && entry.readings.headOption.contains(form))),
          // the most basic level first (N5 is 5), words in no list last
          -entry.level,
          // the reading asked for, as the word's first
          !reading.forall(
            entry.readings.headOption.map(Romaji.asHiragana).contains
          )
        )
      )
      .headOption
  }
}
