package hanamaru.backend.vocabulary

import hanamaru.backend.answers.{AnswerReviews, SameWords}
import hanamaru.backend.kanji.{KanjiHand, KanjiSight}
import hanamaru.backend.learner.*
import hanamaru.backend.lessons.{Standing, Units}
import hanamaru.backend.reference.{Dictionary, SentenceLayout}
import hanamaru.backend.writing.{WritingAttempts, WritingReview}
import hanamaru.shared.answers.*
import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kana.Romaji
import hanamaru.shared.learner.Grade
import hanamaru.shared.lessons.*
import hanamaru.shared.vocabulary.*
import hanamaru.shared.writing.*

import java.time.{Duration, Instant}
import scala.util.Random

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString

/** Vocabulary practised in rapid series: each answer judged (by code, then by
  * the tutor for a meaning the code does not find, then by the learner when
  * neither can tell) and kept as a review of the word's card for that
  * direction.
  */
final class VocabularyPractice(
    dictionaryReady: () => Option[Dictionary],
    learner: LearnerStore,
    judge: MeaningJudge,
    attempts: WritingAttempts,
    writing: WritingReview,
    sentences: SentenceWriter,
    units: Units,
    kanji: KanjiHand,
    strokesOf: String => Option[CharacterStrokes]
) {
  private val largestSeries = 10
  private val mostNew = 5

  private def dictionary: Either[String, Dictionary] =
    dictionaryReady().toRight("The dictionary is not ready")

  /** The words of a series: those due first, the most overdue first, then new
    * ones, fewer when many are due: the words of the units left never met
    * (added to them since), then those of the unit under way, then, once they
    * are all met, those of them not stable yet; past the last unit, the core
    * vocabulary in the order it is learned. A unit's words all met, no new word
    * comes until the unit is acquired, its lesson included; a first unit's
    * words wait until its kana are met. A series the learner asked for
    * ([[SeriesOf.Free]]) is filled up with words met ([[Rotation]]), those not
    * reviewed for a day first: it never comes empty, and every word comes back.
    * One unit's ([[SeriesOf.OfUnit]]): [[ofUnit]]; words chosen
    * ([[SeriesOf.Chosen]]): [[chosen]]. My lesson's and a free one then ask the
    * known words to be written in kanji ([[inKanji]]).
    */
  def series(at: Instant, of: SeriesOf): Either[String, List[SeriesWord]] =
    (of match {
      case SeriesOf.MyLesson      => byUnits(at, fill = false)
      case SeriesOf.Free          => byUnits(at, fill = true)
      case SeriesOf.OfUnit(point) => ofUnit(point, at)
      case SeriesOf.Chosen(words) => chosen(words)
    }).map { words =>
      // each written by hand with the kanji the learner writes
      val written = kanji.writes()
      val asked = words.map(each =>
        each.copy(
          inKanji = kanji.asWritten(each.word, written),
          clue = WordClues.of(each.word.id)
        )
      )
      of match {
        case SeriesOf.OfUnit(_) | SeriesOf.Chosen(_) => asked
        case SeriesOf.MyLesson | SeriesOf.Free       =>
          asked ++ inKanji(at, asked.map(_.word.id).toSet)
      }
    }

  // the known words to be written in kanji ([[VocabularyPractice.inKanji]])
  private def inKanji(at: Instant, taken: Set[Long]): List[SeriesWord] = {
    val now: Standing = units.standing()
    val taught = units.allKanji
    VocabularyPractice
      .inKanji(
        learner.cards(ItemKind.WordInKanji),
        VocabularyPractice.writableInKanji(
          units.soFar.flatMap(units.wordsOf).distinctBy(_.id),
          now.stable,
          literal =>
            taught(literal) && now.symbolCardPassed(literal, CardKind.Writing),
          kanji.asTaught(_, taught)
        ),
        at,
        taken
      )
      .map(asked => asked.copy(pieces = kanji.pieces(asked.word, taught)))
  }

  private def byUnits(
      at: Instant,
      fill: Boolean
  ): Either[String, List[SeriesWord]] = dictionary.map { words =>
    val due = learner
      .dueKeys(ItemKind.Word, at.toEpochMilli, largestSeries)
      .flatMap(_.toLongOption)
    val met = learner.metKeys(ItemKind.Word).flatMap(_.toLongOption)
    // the room the reviews leave for new words; none left, one all the same
    // once no new word has come for long ([[Waiting]])
    val lastNew = learner.cards(ItemKind.Word).map(_.firstReviewed).maxOption
    val newCount = Waiting.room(
      learner.dueKeys(ItemKind.Word, at.toEpochMilli, Int.MaxValue).size,
      largestSeries,
      mostNew,
      lastNew.map(since => Duration.ofMillis(at.toEpochMilli - since))
    )
    val dueWords = words.words(due)
    val now = units.standing()
    // A word is asked in a sentence once its production has passed its
    // first steps: context too early takes attention from the word itself.
    def stable(word: Long) = now.stable(word)
    // the words reviewed lately, which a rotation takes last
    lazy val lately = learner
      .reviewedSince(ItemKind.Word, at.minus(Duration.ofDays(1)).toEpochMilli)
      .flatMap(_.toLongOption)
    lazy val left = units.soFar.dropRight(1).flatMap(units.wordsOf)
    val fresh = units.current match {
      // an acquired unit practised on, the learner not moved on yet: its
      // words not met first, then the others in turn
      case Some(standing) if standing.acquired =>
        VocabularyPractice.inAcquired(
          VocabularyPractice.toMeet(left, standing.words, met) ++
            standing.words.filter(word => met(word.id)),
          met,
          due.toSet,
          newCount,
          word => lately(word.id),
          stable
        )
      // the first unit's words wait for its hiragana: they are written with
      // them
      case Some(standing) if !standing.symbolsMet => Nil
      case Some(standing)                         =>
        val unmet = VocabularyPractice.toMeet(left, standing.words, met)
        val unsettled = standing.words.filter(word =>
          met(word.id) && !due.contains(word.id) && !stable(word.id)
        )
        unmet.take(newCount).map(SeriesWord(_, isNew = true)) ++
          unsettled
            .take((newCount - unmet.size).max(0))
            .map(SeriesWord(_, isNew = false))
      case None =>
        words.nextWords(met, newCount).map(SeriesWord(_, isNew = true))
    }
    val planned = dueWords.map(word =>
      SeriesWord(word, isNew = false, inSentence = stable(word.id))
    ) ++ fresh
    val room = largestSeries - planned.size
    val filled =
      if (!fill || room <= 0) Nil
      else {
        val taken = planned.map(_.word.id).toSet
        words
          .words(
            Rotation.drawn(
              met.toList.filterNot(taken),
              room,
              lately,
              Random
            )
          )
          .map(word =>
            SeriesWord(word, isNew = false, inSentence = stable(word.id))
          )
      }
    planned ++ filled
  }

  /** A series on one unit's words (the unit one of those so far), asked for by
    * the learner on the unit's page: those due first, then a few never met,
    * then the others met, in turn ([[Rotation]]).
    */
  private def ofUnit(
      point: String,
      at: Instant
  ): Either[String, List[SeriesWord]] = for {
    _ <- dictionary
    unit <- units.soFar.find(_.id == point).toRight(s"No unit $point so far")
  } yield {
    val words = units.wordsOf(unit)
    val now = units.standing()
    val met = learner.metKeys(ItemKind.Word).flatMap(_.toLongOption)
    val dueNow = learner
      .cards(ItemKind.Word)
      .filter(_.due <= at.toEpochMilli)
      .flatMap(_.key.toLongOption)
      .toSet
    val due = words.filter(word => dueNow(word.id)).take(largestSeries)
    // the first unit's words are written in hiragana: none new before they
    // are met
    val fresh =
      if (!units.progressOf(unit, now).symbolsMet) Nil
      else words.filterNot(word => met(word.id)).take(mostNew)
    val lately = learner
      .reviewedSince(ItemKind.Word, at.minus(Duration.ofDays(1)).toEpochMilli)
      .flatMap(_.toLongOption)
    val others = Rotation.drawn(
      words.filter(word => met(word.id) && !dueNow(word.id)),
      largestSeries - due.size - fresh.size,
      word => lately(word.id),
      Random
    )
    due.map(word =>
      SeriesWord(word, isNew = false, inSentence = now.stable(word.id))
    ) ++ fresh.map(SeriesWord(_, isNew = true)) ++ others.map(word =>
      SeriesWord(word, isNew = false, inSentence = now.stable(word.id))
    )
  }

  /** A series on words the learner chose among those they met: those reviewed
    * longest ago first, a series' worth, so that each series asked takes the
    * next ones. None is new.
    */
  private def chosen(ids: List[Long]): Either[String, List[SeriesWord]] =
    dictionary.map { words =>
      val met = learner.metKeys(ItemKind.Word).flatMap(_.toLongOption)
      val last = learner.lastReviewed(ItemKind.Word)
      val now = units.standing()
      val picked = ids.distinct
        .filter(met)
        .sortBy(id => last.getOrElse(id.toString, 0L))
        .take(largestSeries)
      val found = words.words(picked).map(word => word.id -> word).toMap
      picked
        .flatMap(found.get)
        .map(word =>
          SeriesWord(word, isNew = false, inSentence = now.stable(word.id))
        )
    }

  /** The words the learner has met, by unit, in each unit's order (a word in
    * several, in the first); then those met outside the units, the first met
    * first. Each acquired once its production has passed its first steps.
    */
  def known(): Either[String, List[WordsKnown]] = dictionary.map { words =>
    val firstMet = learner
      .cards(ItemKind.Word)
      .groupMapReduce(_.key)(_.firstReviewed)(_ min _)
    val now = units.standing()
    def knownOf(word: DictionaryWord) = KnownWord(
      word,
      if (now.stable(word.id)) Knowing.Acquired else Knowing.Learning
    )
    val (byUnit, seen) = units.numbered.foldLeft(
      (List.empty[WordsKnown], Set.empty[Long])
    ) { case ((done, seen), (point, unit)) =>
      val its = units
        .wordsOf(point)
        .filter(word => firstMet.contains(word.id.toString) && !seen(word.id))
        .distinctBy(_.id)
      (
        if (its.isEmpty) done
        else
          done :+ WordsKnown(
            Some(unit),
            its.map(knownOf)
          ),
        seen ++ its.map(_.id)
      )
    }
    val others = words
      .words(firstMet.keys.flatMap(_.toLongOption).filterNot(seen).toList)
      .sortBy(word => firstMet.getOrElse(word.id.toString, 0L))
    byUnit ++ Option.when(others.nonEmpty)(
      WordsKnown(None, others.map(knownOf))
    )
  }

  /** A sentence for a word, made of the words the learner has met, its kanji
    * shown as the learner reads them; one only it fits, not `apartFrom`, the
    * word with its meaning the learner gave for it.
    */
  def sentence(
      word: Long,
      apartFrom: Option[String] = None
  ): Either[String, Option[WordSentence]] =
    dictionary.map { words =>
      val met =
        learner.metKeys(ItemKind.Word).flatMap(_.toLongOption).filter(_ != word)
      words
        .words(List(word))
        .headOption
        .flatMap(asked =>
          sentences.written(
            asked,
            words.words(met.toList),
            apartFrom.map(other =>
              other -> words
                .withForm(other)
                .find(_.id != word)
                .fold("")(_.firstMeaning)
            )
          )
        )
        .map(written =>
          written.copy(parts = KanjiSight.of(learner).shown(written.parts))
        )
    }

  def answered(
      received: VocabularyAnswer,
      at: Instant
  ): Either[String, VocabularyVerdict] =
    for {
      words <- dictionary
      word <- words
        .words(List(received.word))
        .headOption
        .toRight(s"No word ${received.word}")
    } yield {
      // the same word said another way, written in the boxes of the one
      // asked: its boxes judged as what they are
      val answer = Option
        .when(received.direction == Direction.Production)(
          AnswerGrading.writtenAsSameWord(
            received.written,
            character =>
              strokesOf(character).map(
                _.strokes.map(stroke => SvgPath.points(stroke.path))
              )
          )
        )
        .flatten
        .filter(written =>
          AnswerGrading.sameWord(
            written.map(_.character).mkString,
            word,
            words.withForm
          )
        )
        .fold(received)(written => received.copy(written = written))
      val ways = kanji.ways(word)
      // in kanji, those the units teach required, any other may be too
      lazy val accepted = {
        val required = kanjiIn(kanji.asTaught(word, units.allKanji))
        ways.filter(way => required.forall(way.contains))
      }
      val (verdict, tutorMatched) = answer.direction match {
        case Direction.Production if answer.written.nonEmpty =>
          answer.written.foreach { attempt =>
            attempts.record(attempt)
            writing.writtenInWord(attempt, at)
          }
          val drawn = answer.written.map(_.character).mkString
          val same = AnswerGrading.sameWord(drawn, word, words.withForm)
          // another word with its meaning, whatever its strokes
          val other = Option
            .unless(ways(drawn) || same)(
              AnswerGrading.otherWord(drawn, word, words.withForm)
            )
            .flatten
          other.fold(
            AnswerGrading.handwritten(
              answer.written,
              if (same) ways + drawn else ways
            )
          )(Verdict.OtherWord(_)) -> None
        case Direction.Production =>
          AnswerGrading.production(
            answer.typed,
            word,
            words.withForm,
            ways
          ) -> None
        case Direction.InKanji =>
          if (answer.written.nonEmpty) {
            answer.written.foreach { attempt =>
              attempts.record(attempt)
              writing.writtenInWord(attempt, at)
            }
            // the word right, some of its kanji in kana: nearly
            val drawn = answer.written.map(_.character).mkString
            val inKana = Option
              .unless(accepted(drawn))(
                VocabularyPractice
                  .inKana(kanji.pieces(word, units.allKanji), drawn)
              )
              .flatten
              .filter(_.nonEmpty)
            inKana
              .filterNot(_ =>
                answer.written
                  .map(WritingCorrection.outcome)
                  .contains(WritingOutcome.Wrong)
              )
              .fold(AnswerGrading.handwritten(answer.written, accepted))(
                pieces => Verdict.KanjiInKana(pieces.map(_.text))
              ) -> None
          } else if (accepted(answer.typed.trim)) Verdict.Right -> None
          else Verdict.Wrong -> None
        case Direction.Meaning if answer.typed.trim.isEmpty =>
          Verdict.Wrong -> None
        case Direction.Meaning if AnswerGrading.meaning(answer.typed, word) =>
          Verdict.Right -> None
        case Direction.Meaning =>
          judge.recognised(word, answer.typed) match {
            case Some(gloss) => Verdict.Right -> Some(gloss)
            case None        => Verdict.Unsure -> None
          }
      }
      val grade = verdict match {
        case Verdict.Right if answer.alreadyKnown => Some(Grade.Easy)
        case Verdict.Right                        => Some(Grade.Good)
        // the first time, asked again in a sentence telling them apart
        case Verdict.OtherWord(_) if answer.apartFrom.isEmpty => None
        case Verdict.NearMiss | Verdict.OtherWord(_) => Some(Grade.Hard)
        // the kanji not recalled: missed, for their card
        case Verdict.Wrong | Verdict.KanjiInKana(_) => Some(Grade.Again)
        case Verdict.Unsure                         => None
      }
      grade.foreach(chosen =>
        reviewed(
          answer.word,
          answer.direction,
          chosen,
          writeToString(answer),
          at
        )
      )
      // answered in kana, the word as the learner writes it, to remind them
      val answeredWith =
        if (answer.written.nonEmpty) answer.written.map(_.character).mkString
        else answer.typed
      val inKanji = Option
        .when(
          answer.direction == Direction.Production &&
            verdict != Verdict.Wrong && !answeredWith.exists(
              SentenceLayout.isKanji
            )
        )(kanji.asWritten(word, kanji.writes()))
        .flatten
      val expected = answer.direction match {
        case Direction.Meaning =>
          tutorMatched.toList ++ word.frenchFirst.flatMap(_.glosses)
        case Direction.InKanji    => accepted.toList.sorted
        case Direction.Production =>
          (word.readings ++ ways.toList.sorted).distinct
      }
      val sameWord = answer.direction == Direction.Production &&
        verdict == Verdict.Right && AnswerGrading.sameWord(
          Romaji.toKana(answeredWith.trim, finished = true),
          word,
          words.withForm
        )
      VocabularyVerdict(
        verdict,
        grade,
        tutorMatched,
        VocabularyPractice.review(
          answer,
          verdict,
          tutorMatched,
          expected,
          kanji.pieces(word, units.allKanji),
          sameWord
        ),
        VocabularyPractice.comesBack(
          verdict match {
            case Verdict.Wrong | Verdict.KanjiInKana(_) => true
            case _                                      => false
          },
          answer.attempt
        ),
        inKanji
      )
    }

  /** The learner's own word on an answer neither the code nor the tutor could
    * judge.
    */
  def selfGraded(grade: SelfGrade, at: Instant): ComesBack = {
    reviewed(
      grade.word,
      grade.direction,
      if (grade.right) Grade.Good else Grade.Again,
      writeToString(grade),
      at
    )
    ComesBack(VocabularyPractice.comesBack(!grade.right, grade.attempt))
  }

  // A new word said to be known and answered right waits for its next review
  // to be confirmed, as the placement test's answers do.
  private def reviewed(
      word: Long,
      direction: Direction,
      grade: Grade,
      answer: String,
      at: Instant
  ): Unit = {
    val (item, card) = direction match {
      case Direction.Production => ItemKind.Word -> CardKind.Production
      case Direction.Meaning    => ItemKind.Word -> CardKind.Meaning
      case Direction.InKanji    => ItemKind.WordInKanji -> CardKind.Writing
    }
    learner.reviewed(
      item,
      word.toString,
      card,
      grade,
      answer,
      at,
      toConfirm = grade == Grade.Easy
    )
  }

  private def kanjiIn(written: String): List[String] =
    VocabularyPractice.kanjiIn(written)
}

object VocabularyPractice {

  /** An answer's result as every exercise shows it: what was sent, drawn or
    * typed (romaji as kana), against the closest of the forms `expected` (a
    * meaning: the tutor's, else the closest gloss), character by character (a
    * meaning, word by word), and its differences; for a word drawn, each place
    * against the character it asks for, as its strokes were judged (a wrong one
    * shown as what it looks like), and each fault of strokes. The same word
    * said another way (`sameWord`, よい for いい) is told so, nothing marked.
    */
  def review(
      answer: VocabularyAnswer,
      verdict: Verdict,
      tutorMatched: Option[String],
      expected: List[String],
      pieces: List[WordPiece] = Nil,
      sameWord: Boolean = false
  ): AnswerReview = {
    val meaning = answer.direction == Direction.Meaning
    val sent =
      if (answer.written.nonEmpty) answer.written.map(_.character).mkString
      else if (meaning || answer.direction == Direction.InKanji)
        answer.typed.trim
      else
        Romaji
          .toKana(answer.typed.trim, finished = true)
          .filterNot(_.isWhitespace)
    val closest =
      if (meaning)
        tutorMatched.orElse(
          expected.minByOption(gloss =>
            AnswerReviews.faults(AnswerReviews.words(sent, gloss)).size
          )
        )
      else {
        // kana sent are set against the readings: a short form in kanji would
        // be closer to a wrong answer than the word as it is spelled
        val inKanji = sent.exists(SentenceLayout.isKanji)
        val spelled =
          expected.filter(_.exists(SentenceLayout.isKanji) == inKanji)
        AnswerReviews.closest(sent, if (spelled.isEmpty) expected else spelled)
      }
    val drawn =
      Option.when(answer.written.nonEmpty)(verdict match {
        case Verdict.KanjiInKana(_) =>
          inKanaComparison(pieces, answer.written)
            .getOrElse(DrawnReviews.comparison(answer.written))
        case _ => DrawnReviews.comparison(answer.written)
      })
    val judgement = verdict match {
      case Verdict.Right => Judgement.Right
      case Verdict.NearMiss | Verdict.OtherWord(_) | Verdict.KanjiInKana(_) =>
        Judgement.Nearly
      case Verdict.Wrong | Verdict.Unsure => Judgement.Wrong
    }
    val comparison = drawn.orElse(
      closest.map(form =>
        // a meaning right in other words (the tutor's), or the same word said
        // another way: each side whole, nothing marked
        if ((meaning || sameWord) && judgement == Judgement.Right)
          Comparison(
            List(Compared(sent, Mark.Same)),
            List(Compared(form, Mark.Same))
          )
        else if (meaning) AnswerReviews.words(sent, form)
        else AnswerReviews.characters(sent, form)
      )
    )
    // each kanji written in kana, with the kana written for it
    val kanjiInKana = verdict match {
      case Verdict.KanjiInKana(_) =>
        inKana(pieces, sent).toList.flatten.flatMap(piece =>
          piece.kana.map(kana =>
            Fault(
              Judgement.Nearly,
              Said(
                s"${piece.text}: written in kana ($kana)",
                s"${piece.text} : écrit en kana ($kana)"
              )
            )
          )
        )
      case _ => Nil
    }
    val strokes = kanjiInKana ++ DrawnReviews.faults(answer.written)
    val summary = verdict match {
      case Verdict.Right if sameWord  => Some(SameWords.said)
      case Verdict.KanjiInKana(kanji) =>
        val again = answer.attempt < mostReturns
        Some(
          Said(
            s"The word is right, but ${kanji.mkString(", ")} in kana" +
              (if (again) ": asked again further on" else ""),
            s"Le mot est juste, mais ${kanji.mkString(", ")} en kana" +
              (if (again) " : redemandé plus loin" else "")
          )
        )
      case Verdict.OtherWord(other) =>
        Some(
          Said(
            s"$other says it too, but the word asked is another",
            s"$other le dit aussi, mais le mot demandé est un autre"
          )
        )
      case Verdict.NearMiss if answer.written.nonEmpty =>
        Some(DrawnReviews.nearlySaid)
      case Verdict.NearMiss =>
        Some(
          Said(
            "A spelling detail (long vowel, small つ, tenten): counted as known",
            "Un détail d'orthographe (voyelle longue, petit つ, tenten) : compté comme su"
          )
        )
      case Verdict.Wrong if sent.isEmpty => Some(AnswerReviews.noAnswer)
      case _                             => None
    }
    AnswerReview(
      judgement,
      summary,
      byTutor = tutorMatched.nonEmpty,
      comparison,
      Option
        .when(
          judgement != Judgement.Right && !meaning && sent.nonEmpty &&
            drawn.isEmpty
        )(
          comparison.toList.flatMap(AnswerReviews.faults)
        )
        .toList
        .flatten ++ strokes,
      tutorMatched.map(gloss =>
        s"Le tuteur reconnaît « $gloss » parmi ses sens."
      )
    )
  }

  // the words a series asks in kanji at most, those due first; and the new
  // ones a day at most: a kanji learned may open many words at once
  private val mostInKanji = 5
  val newInKanjiADay = 5

  /** The words not met yet, in the order they come: those of the units left
    * (added to them since the learner moved on), then the unit under way's.
    */
  def toMeet(
      left: List[DictionaryWord],
      underWay: List[DictionaryWord],
      met: Long => Boolean
  ): List[DictionaryWord] =
    (left ++ underWay).distinctBy(_.id).filterNot(word => met(word.id))

  /** The words of an acquired unit the learner goes on with, `count` at most:
    * those not met yet first, as new (a unit is acquired before all its words
    * are met), then those met and not due, in turn ([[Rotation]]), those asked
    * `lately` last.
    */
  def inAcquired(
      words: List[DictionaryWord],
      met: Set[Long],
      due: Set[Long],
      count: Int,
      lately: DictionaryWord => Boolean,
      stable: Long => Boolean
  ): List[SeriesWord] = {
    val fresh = words.filterNot(word => met(word.id)).take(count)
    val others = Rotation.drawn(
      words.filter(word => met(word.id) && !due(word.id)),
      count - fresh.size,
      lately,
      Random
    )
    fresh.map(SeriesWord(_, isNew = true)) ++
      others.map(word =>
        SeriesWord(word, isNew = false, inSentence = stable(word.id))
      )
  }

  /** The kanji of a word as written, each once (々 aside). */
  def kanjiIn(written: String): List[String] =
    AnswerGrading
      .characters(written)
      .filter(character =>
        character != "々" && character.length == 1 &&
          SentenceLayout.isKanji(character.head)
      )
      .distinct

  /** The known words that can be written in kanji, with how (`asTaught`: the
    * kanji the units teach as themselves, the others in kana, 友だち): stable,
    * usually written with kanji, their kanji in that form (one at least) all
    * written past their first steps (`written`).
    */
  def writableInKanji(
      words: List[DictionaryWord],
      stable: Long => Boolean,
      written: String => Boolean,
      asTaught: DictionaryWord => String
  ): List[(DictionaryWord, String)] =
    words
      .filter(word => !word.usuallyKana && stable(word.id))
      .flatMap { word =>
        val form = asTaught(word)
        val its = kanjiIn(form)
        Option.when(its.nonEmpty && its.forall(written))(word -> form)
      }

  /** The known words a series asks in kanji (`writable`, each with its form):
    * those whose card (`cards`) is due, then new ones, [[newInKanjiADay]] a day
    * at most; none already in the series (`taken`).
    */
  def inKanji(
      cards: List[ItemCard],
      writable: List[(DictionaryWord, String)],
      at: Instant,
      taken: Set[Long]
  ): List[SeriesWord] = {
    val has = cards.map(_.key).toSet
    val dayAgo = at.minus(Duration.ofDays(1)).toEpochMilli
    val room = (newInKanjiADay - cards.count(_.firstReviewed >= dayAgo)).max(0)
    val byKey =
      writable.map((word, form) => word.id.toString -> (word, form)).toMap
    def asked(word: DictionaryWord, form: String, isNew: Boolean) =
      SeriesWord(word, isNew, inKanji = Some(form), asked = WordAsked.InKanji)
    val due = cards
      .filter(_.due <= at.toEpochMilli)
      .sortBy(_.due)
      .flatMap(card => byKey.get(card.key))
      .map(asked(_, _, isNew = false))
    val fresh = writable
      .filterNot((word, _) => has(word.id.toString) || taken(word.id))
      .take(room)
      .map(asked(_, _, isNew = true))
    (due.filterNot(each => taken(each.word.id)) ++ fresh).take(mostInKanji)
  }

  // a missed question comes back this many questions later, twice at most
  private val comesBackAfter = 4
  private val mostReturns = 2

  /** A series planned: the new words shown first; every word asked for itself,
    * then for its meaning, each in a mixed order; those to be written in kanji
    * then, only so; the new ones asked for themselves once more, at the end.
    */
  def planned(words: List[SeriesWord]): List[SeriesTask] = {
    val (inKanji, bothWays) = words.partition(_.asked == WordAsked.InKanji)
    val fresh = bothWays.filter(_.isNew)
    fresh.map(SeriesTask.Intro(_)) ++
      Random.shuffle(bothWays.map(SeriesTask.Ask(_, Direction.Production))) ++
      Random.shuffle(bothWays.map(SeriesTask.Ask(_, Direction.Meaning))) ++
      Random.shuffle(inKanji.map(SeriesTask.Ask(_, Direction.InKanji))) ++
      Random.shuffle(
        fresh.map(SeriesTask.Ask(_, Direction.Production, again = true))
      )
  }

  /** The pieces of a word asked in kanji (`pieces`, [[KanjiHand.pieces]]) the
    * learner wrote in kana in `drawn`, the word otherwise as it is: none when
    * `drawn` is not the word, each piece as itself or, a kanji, as its kana.
    */
  def inKana(pieces: List[WordPiece], drawn: String): Option[List[WordPiece]] =
    laidAlong(pieces, drawn).map(_.collect { case (piece, true) => piece })

  // each piece as `drawn` writes it: as itself, or in kana (true)
  private def laidAlong(
      pieces: List[WordPiece],
      drawn: String
  ): Option[List[(WordPiece, Boolean)]] = pieces match {
    case Nil           => Option.when(drawn.isEmpty)(Nil)
    case piece :: rest =>
      val asItself = Option
        .when(drawn.startsWith(piece.text))(
          laidAlong(rest, drawn.drop(piece.text.length))
        )
        .flatten
        .map((piece, false) :: _)
      asItself.orElse(
        piece.kana
          .filter(drawn.startsWith)
          .flatMap(kana => laidAlong(rest, drawn.drop(kana.length)))
          .map((piece, true) :: _)
      )
  }

  // a word asked in kanji, drawn with some kanji in kana: each character
  // drawn as its strokes were judged, a kanji's kana, written well, facing
  // the kanji marked nearly, the places after its first left blank
  private def inKanaComparison(
      pieces: List[WordPiece],
      written: List[WritingAttempt]
  ): Option[Comparison] =
    laidAlong(pieces, written.map(_.character).mkString).map { laid =>
      val (pairs, _) =
        laid.foldLeft((List.empty[(Compared, Compared)], written)) {
          case ((done, left), (piece, inKana)) =>
            val drawnHere = AnswerGrading.characters(
              if (inKana) piece.kana.getOrElse("") else piece.text
            )
            val (here, after) = left.splitAt(drawnHere.size)
            val compared =
              if (inKana)
                here.zipWithIndex.map((attempt, index) =>
                  Compared(attempt.character, Mark.Same) -> (
                    if (index == 0) Compared(piece.text, Mark.Nearly)
                    else Compared("", Mark.Same)
                  )
                )
              else {
                val each = DrawnReviews.comparison(here)
                each.sent.zip(each.expected)
              }
            (done ++ compared, after)
        }
      Comparison(pairs.map(_._1), pairs.map(_._2))
    }

  /** How many questions later a question missed comes back, twice at most. */
  def comesBack(missed: Boolean, attempt: Int): Option[Int] =
    Option.when(missed && attempt < mostReturns)(comesBackAfter)
}
