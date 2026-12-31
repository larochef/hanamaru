package hanamaru.backend.vocabulary

import hanamaru.backend.answers.SameWords
import hanamaru.backend.reference.Download
import hanamaru.backend.kanji.KanjiHand

import hanamaru.backend.lessons.Units
import hanamaru.backend.learner.*
import hanamaru.backend.models.*
import hanamaru.backend.reference.SampleJmdict
import hanamaru.backend.storage.Database
import hanamaru.backend.writing.{WritingAttempts, WritingReview}
import hanamaru.shared.answers.{Judgement, Mark}
import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.learner.Grade
import hanamaru.shared.vocabulary.*
import hanamaru.shared.writing.*

import java.net.http.HttpClient
import java.nio.file.Files
import java.time.{Duration, Instant}

import utest.*

object VocabularyPracticeTests extends TestSuite {
  private val start = Instant.parse("2026-01-01T19:00:00Z")

  /** A practice over the dictionary already imported in `reference`, with a
    * tutor that is not set up.
    */
  private def withPractice[A](
      test: (VocabularyPractice, LearnerStore) => A
  ): A = withStrokes(_ => None)(test)

  /** The same, the kana's strokes those of `strokesOf`. */
  private def withStrokes[A](strokesOf: String => Option[CharacterStrokes])(
      test: (VocabularyPractice, LearnerStore) => A
  ): A = {
    val directory = Files.createTempDirectory("hanamaru-vocabulary")
    val database = Database.open(directory.resolve("learner.db"))
    val learner = LearnerStore(database)
    val http = HttpClient.newHttpClient()
    val dictionary = SampleJmdict.dictionaryIn(directory)
    val tutor = LlamaServer(
      LocalSettings(Map.empty),
      directory.resolve("hanamaru.properties"),
      ModelFiles(HuggingFaceCache(directory), http),
      LlamaBuilds(directory, http, Download(http)),
      directory,
      http
    )
    try
      test(
        VocabularyPractice(
          () => Some(dictionary),
          learner,
          MeaningJudge(LlamaClient(tutor, http)),
          WritingAttempts(directory.resolve("attempts.jsonl")),
          WritingReview(learner),
          SentenceWriter(
            LlamaClient(tutor, http),
            () => None,
            Refusals(database, () => "none")
          ),
          Units(Nil, () => Some(dictionary), learner, () => Some(_ => None)),
          KanjiHand.of(() => None, learner),
          strokesOf
        ),
        learner
      )
    finally database.close()
  }

  val tests: Tests = Tests {
    test(
      "a series planned: new words shown, every word asked both ways, new ones again"
    ) {
      withPractice { (practice, _) =>
        val words = practice.series(start, SeriesOf.MyLesson).toOption.get
        val tasks = VocabularyPractice.planned(words)
        val fresh = words.filter(_.isNew)
        assert(
          tasks.take(fresh.size) == fresh.map(SeriesTask.Intro(_)),
          tasks.count {
            case SeriesTask.Ask(_, Direction.Production, false, 0) => true
            case _                                                 => false
          } == words.size,
          tasks.count {
            case SeriesTask.Ask(_, Direction.Meaning, false, 0) => true
            case _                                              => false
          } == words.size,
          tasks.drop(fresh.size + 2 * words.size).forall {
            case SeriesTask.Ask(word, Direction.Production, true, 0) =>
              word.isNew
            case _ => false
          }
        )
      }
    }
    test(
      "words chosen: only those met, the reviewed longest ago first, none new"
    ) {
      withPractice { (practice, learner) =>
        val ids = practice
          .series(start, SeriesOf.MyLesson)
          .toOption
          .get
          .map(_.word.id)
          .take(3)
        val List(first, second, never) = ids: @unchecked
        // the second reviewed before the first
        learner.reviewed(
          ItemKind.Word,
          second.toString,
          CardKind.Production,
          Grade.Good,
          "",
          start
        )
        learner.reviewed(
          ItemKind.Word,
          first.toString,
          CardKind.Production,
          Grade.Good,
          "",
          start.plus(Duration.ofHours(1))
        )
        val chosen = practice
          .series(start, SeriesOf.Chosen(List(first, never, second)))
          .toOption
          .get
        val known = practice.known().toOption.get
        assert(
          chosen.map(_.word.id) == List(second, first),
          chosen.forall(!_.isNew),
          // no unit: all met outside the units, the first met first
          known.map(_.unit) == List(None),
          known.flatMap(_.words.map(_.word.id)) == List(second, first)
        )
      }
    }
    test("the words of the units left never met come first, as new") {
      val word =
        (id: Long) => DictionaryWord(id, 5, Nil, List("ねこ"), false, Nil)
      val met = Set(1L, 3L)
      assert(
        VocabularyPractice
          .toMeet(List(word(1), word(2)), List(word(3), word(4), word(2)), met)
          .map(_.id) == List(2L, 4L)
      )
    }
    test("an acquired unit gone on with: its words not met first, as new") {
      val words = List(1L, 2L, 3L).map(id =>
        DictionaryWord(id, 5, Nil, List("ねこ"), false, Nil)
      )
      val series = VocabularyPractice.inAcquired(
        words,
        met = Set(1L, 2L),
        due = Set.empty,
        count = 2,
        lately = _ => false,
        stable = _ => true
      )
      assert(
        series.head == SeriesWord(words(2), isNew = true),
        series.size == 2,
        !series(1).isNew
      )
      // nothing left to meet: the words met, in turn
      val met = words.map(_.id).toSet
      val later = VocabularyPractice.inAcquired(
        words,
        met,
        due = Set(1L),
        count = 5,
        lately = _ => false,
        stable = _ => true
      )
      assert(later.map(_.word.id).sorted == List(2L, 3L))
      assert(later.forall(!_.isNew))
    }
    test("a question missed comes back a few questions later, twice at most") {
      assert(
        VocabularyPractice.comesBack(missed = true, attempt = 0).contains(4),
        VocabularyPractice.comesBack(missed = true, attempt = 1).contains(4),
        VocabularyPractice.comesBack(missed = true, attempt = 2).isEmpty,
        VocabularyPractice.comesBack(missed = false, attempt = 0).isEmpty
      )
    }
    test("a first series: new words in the order they are learned") {
      withPractice { (practice, _) =>
        val series = practice.series(start, SeriesOf.MyLesson).toOption.get
        assert(series.map(_.word.id) == List(2000002L, 2000001L, 2000003L))
        assert(series.forall(_.isNew))
      }
    }
    test(
      "answers judged and kept as reviews; the words met come back when due"
    ) {
      withPractice { (practice, learner) =>
        def answer(
            direction: Direction,
            typed: String,
            known: Boolean = false
        ) =
          practice
            .answered(
              VocabularyAnswer(2000002L, direction, typed, 1000, known),
              start
            )
            .toOption
            .get
        val right = answer(Direction.Production, "neko")
        val near = answer(Direction.Production, "neeko")
        assert(
          right.verdict == Verdict.Right,
          right.grade.contains(Grade.Good),
          right.review.judgement == Judgement.Right,
          right.review.faults.isEmpty,
          near.review.judgement == Judgement.Nearly,
          near.review.faults.map(_.said.french) == List("え en trop")
        )
        assert(answer(Direction.Meaning, "Chat").verdict == Verdict.Right)
        // not found among the meanings, no tutor: the learner is to say
        val unsure = answer(Direction.Meaning, "félin")
        assert(unsure.verdict == Verdict.Unsure, unsure.grade.isEmpty)
        practice.selfGraded(
          SelfGrade(2000002L, Direction.Meaning, "félin", right = true),
          start
        )
        assert(learner.metKeys(ItemKind.Word) == Set("2000002"))
        // the word met is not new any more; due again, it comes first
        val later =
          practice
            .series(start.plus(Duration.ofDays(30)), SeriesOf.MyLesson)
            .toOption
            .get
        assert(
          later.head == later.head.copy(isNew = false),
          later.head.word.id == 2000002L
        )
      }
    }
    test(
      "nothing due, nothing new: a series asked for is filled with words met"
    ) {
      withPractice { (practice, _) =>
        val all = List(2000001L, 2000002L, 2000003L)
        all.foreach(id =>
          practice.answered(
            VocabularyAnswer(id, Direction.Production, "?", 1000, true),
            start
          )
        )
        val soon = start.plus(Duration.ofSeconds(30))
        // My lesson takes only what is due
        assert(practice.series(soon, SeriesOf.MyLesson).toOption.get.isEmpty)
        val free = practice.series(soon, SeriesOf.Free).toOption.get
        assert(free.map(_.word.id).sorted == all, free.forall(!_.isNew))
      }
    }
    test("a new word said to be known and answered right is to confirm") {
      withPractice { (practice, learner) =>
        val verdict = practice
          .answered(
            VocabularyAnswer(
              2000001L,
              Direction.Production,
              "kirei",
              900,
              true
            ),
            start
          )
          .toOption
          .get
        assert(verdict.grade.contains(Grade.Easy))
        assert(learner.metKeys(ItemKind.Word) == Set("2000001"))
        assert(learner.dueKeys(ItemKind.Word, start.toEpochMilli, 10).isEmpty)
      }
    }

    test(
      "another word of the same meaning: not graded, then graded once told apart"
    ) {
      withPractice { (practice, learner) =>
        def answered(apartFrom: Option[String]) = practice
          .answered(
            VocabularyAnswer(
              2000001L,
              Direction.Production,
              "utsukushii",
              900,
              false,
              apartFrom = apartFrom
            ),
            start
          )
          .toOption
          .get
        val first = answered(None)
        assert(
          first.verdict == Verdict.OtherWord("うつくしい"),
          first.grade.isEmpty,
          first.comesBack.isEmpty,
          learner.metKeys(ItemKind.Word).isEmpty
        )
        val again = answered(Some("うつくしい"))
        assert(again.grade.contains(Grade.Hard))
      }
    }
    test("いい for よい and back: right, nothing marked, said once") {
      withPractice { (practice, _) =>
        def answered(word: Long, typed: String) = practice
          .answered(
            VocabularyAnswer(word, Direction.Production, typed, 900, false),
            start
          )
          .toOption
          .get
        val good = answered(2000005L, "yoi")
        assert(
          good.verdict == Verdict.Right,
          good.grade.contains(Grade.Good),
          good.review.summary.contains(SameWords.said),
          good.review.comparison.exists(
            _.expected.forall(_.mark == Mark.Same)
          )
        )
        assert(
          answered(2000006L, "ii").verdict == Verdict.Right,
          answered(2000006L, "良い").review.summary.isEmpty,
          // read よい too, but another word
          answered(2000007L, "ii").verdict == Verdict.Wrong
        )
      }
    }
    test("よい written in the boxes of いい: its よ judged as よ, right") {
      // よ's two strokes, as drawn and as its model
      val lines = List(
        List(Point(40, 20), Point(40, 80)),
        List(Point(40, 45), Point(70, 45))
      )
      val model = CharacterStrokes(
        "よ",
        lines.map(line =>
          Stroke(
            line.map(point => s"${point.x},${point.y}").mkString("M", " L", ""),
            line.head
          )
        )
      )
      val accepted = StrokeJudgement(StrokeVerdict.Accepted, 1)
      def box(
          character: String,
          judgement: StrokeJudgement,
          like: List[String]
      ) =
        WritingAttempt(
          character,
          WritingStep.FromMemory,
          lines.zipWithIndex.map((line, index) =>
            JudgedStroke(
              line.map(point => DrawnPoint(point.x, point.y, 0.5, 0)),
              index,
              judgement
            )
          ),
          completed = true,
          expectedStrokes = 2,
          looksLike = like
        )
      withStrokes(character => Option.when(character == "よ")(model)) {
        (practice, _) =>
          val verdict = practice
            .answered(
              VocabularyAnswer(
                2000005L,
                Direction.Production,
                "いい",
                1000,
                false,
                List(
                  box(
                    "い",
                    StrokeJudgement(StrokeVerdict.Misdrawn, 30),
                    List("ょ", "よ", "え")
                  ),
                  box("い", accepted, Nil)
                )
              ),
              start
            )
            .toOption
            .get
          assert(
            verdict.verdict == Verdict.Right,
            verdict.review.summary.contains(SameWords.said),
            verdict.review.comparison.map(_.sent.map(_.text)) ==
              Some(List("よ", "い")),
            verdict.review.faults.isEmpty
          )
      }
    }
    test(
      "known words written in kanji: stable, their kanji all written, others in kana"
    ) {
      def word(id: Long, writing: String, reading: String, kana: Boolean) =
        DictionaryWord(id, 5, List(writing), List(reading), kana, Nil)
      val words = List(
        word(1, "会社", "かいしゃ", kana = false),
        word(2, "友達", "ともだち", kana = false),
        word(3, "学校", "がっこう", kana = false),
        word(4, "分かる", "わかる", kana = true),
        word(5, "先生", "せんせい", kana = false)
      )
      // 達 not taught: 友だち; 校 not written yet; 先生 not stable
      val shown = Map(1L -> "会社", 2L -> "友だち", 3L -> "学校", 5L -> "先生")
      val writable = VocabularyPractice.writableInKanji(
        words,
        _ != 5L,
        Set("会", "社", "友", "学", "先", "生", "分"),
        each => shown.getOrElse(each.id, "")
      )
      assert(writable.map(_._2) == List("会社", "友だち"))
    }
    test(
      "the words asked in kanji: those due first, a few new ones a day, none twice"
    ) {
      val writable = (1L to 8L).toList.map(id =>
        DictionaryWord(id, 5, List(s"字$id"), List("じ"), false, Nil) -> s"字$id"
      )
      val at = start.toEpochMilli
      def card(id: Long, due: Long, first: Long) =
        ItemCard(id.toString, CardKind.Writing, Phase.Review, due, 1, first)
      val none = VocabularyPractice.inKanji(Nil, writable, start, Set.empty)
      assert(
        none.map(_.word.id) == (1L to 5L).toList,
        none.forall(each => each.isNew && each.asked == WordAsked.InKanji)
      )
      // four met within the day, one due: one new left today
      val met = (1L to 4L).toList.map(id =>
        card(id, if (id == 3L) at - 1 else at + 1000, at - 1000)
      )
      val asked = VocabularyPractice.inKanji(met, writable, start, Set(5L))
      assert(
        asked.map(each => each.word.id -> each.isNew) == List(
          3L -> false,
          6L -> true
        )
      )
    }
    test("a word asked in kanji: only so, after the others, and graded apart") {
      withPractice { (practice, learner) =>
        val words = practice.series(start, SeriesOf.MyLesson).toOption.get
        val cat = words.find(_.word.id == 2000002L).get
        val inKanji = cat.copy(isNew = false, asked = WordAsked.InKanji)
        val tasks =
          VocabularyPractice.planned(words.filterNot(_ == cat) :+ inKanji)
        assert(
          tasks.collect {
            case SeriesTask.Ask(word, direction, _, _) if word == inKanji =>
              direction
          } == List(Direction.InKanji),
          tasks.last != SeriesTask.Ask(inKanji, Direction.Production)
        )
        def answer(typed: String) = practice
          .answered(
            VocabularyAnswer(2000002L, Direction.InKanji, typed, 1000, false),
            start
          )
          .toOption
          .get
          .verdict
        // in kana, right for the word, not in kanji
        assert(answer("ねこ") == Verdict.Wrong, answer("猫") == Verdict.Right)
        // drawn with its kanji in kana: nearly, missed for the kanji, back
        // further on
        val drawn = practice
          .answered(
            VocabularyAnswer(
              2000002L,
              Direction.InKanji,
              "ねこ",
              1000,
              false,
              List("ね", "こ").map(
                WritingAttempt(_, WritingStep.FromMemory, Nil, completed = true)
              )
            ),
            start
          )
          .toOption
          .get
        assert(
          drawn.verdict == Verdict.KanjiInKana(List("猫")),
          drawn.grade.contains(Grade.Again),
          drawn.comesBack.nonEmpty,
          drawn.review.judgement == Judgement.Nearly
        )
        assert(
          learner.metKeys(ItemKind.WordInKanji) == Set("2000002"),
          learner.metKeys(ItemKind.Word).isEmpty
        )
      }
    }

    test("a word drawn: each place as its strokes were judged") {
      val drawn = WritingAttempt(
        "ア",
        WritingStep.FromMemory,
        Nil,
        completed = false,
        looksLike = List("と")
      )
      val review = VocabularyPractice.review(
        VocabularyAnswer(1, Direction.Production, "", 0, false, List(drawn)),
        Verdict.Wrong,
        None,
        List("ドア")
      )
      val compared = review.comparison.get
      assert(
        compared.sent.map(each => (each.text, each.mark)) ==
          List("と" -> Mark.Differs),
        compared.expected.map(_.text) == List("ア"),
        review.faults.map(_.said.french) == List(
          "ア : tracé à revoir, voir ses traits"
        )
      )
    }

    test("a wrong answer in kana is set against the word's reading") {
      val review = VocabularyPractice.review(
        VocabularyAnswer(1, Direction.Production, "abc", 0, false, Nil),
        Verdict.Wrong,
        None,
        List("だいどころ", "台所")
      )
      assert(review.comparison.get.expected.map(_.text).mkString == "だいどころ")
    }

    test("a word asked in kanji, some written in kana: those kanji found") {
      val pieces = List(
        WordPiece("図", Some("と")),
        WordPiece("書", Some("しょ")),
        WordPiece("館", Some("かん"))
      )
      assert(
        VocabularyPractice.inKana(pieces, "図書かん") == Some(List(pieces(2))),
        VocabularyPractice.inKana(pieces, "図書館") == Some(Nil),
        VocabularyPractice.inKana(pieces, "としょかん") == Some(pieces),
        VocabularyPractice.inKana(pieces, "図書か").isEmpty
      )
      val review = VocabularyPractice.review(
        VocabularyAnswer(
          1,
          Direction.InKanji,
          "図書かん",
          0,
          false,
          List("図", "書", "か", "ん").map(
            WritingAttempt(_, WritingStep.FromMemory, Nil, completed = true)
          )
        ),
        Verdict.KanjiInKana(List("館")),
        None,
        List("図書館"),
        pieces
      )
      val compared = review.comparison.get
      assert(
        review.judgement == Judgement.Nearly,
        compared.sent.map(_.text) == List("図", "書", "か", "ん"),
        compared.sent.forall(_.mark == Mark.Same),
        compared.expected.map(each => each.text -> each.mark) == List(
          "図" -> Mark.Same,
          "書" -> Mark.Same,
          "館" -> Mark.Nearly,
          "" -> Mark.Same
        ),
        review.faults.map(_.said.french) == List("館 : écrit en kana (かん)")
      )
    }

    test("a meaning the tutor recognised: nothing of it marked") {
      val review = VocabularyPractice.review(
        VocabularyAnswer(1, Direction.Meaning, "la cuisine", 0, false, Nil),
        Verdict.Right,
        Some("pièce où l'on cuisine"),
        List("cuisine")
      )
      val compared = review.comparison.get
      assert(
        (compared.sent ++ compared.expected).forall(_.mark == Mark.Same),
        compared.sent.map(_.text) == List("la cuisine"),
        compared.expected.map(_.text) == List("pièce où l'on cuisine"),
        review.faults.isEmpty
      )
    }
  }
}
