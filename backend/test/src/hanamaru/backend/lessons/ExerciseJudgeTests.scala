package hanamaru.backend.lessons

import hanamaru.backend.reference.{Analyser, Download, SentenceLayout}
import hanamaru.backend.storage.Places
import hanamaru.backend.kanji.{KanjiHand, KanjiHandTests}

import hanamaru.backend.models.*
import hanamaru.shared.answers.Judgement
import hanamaru.shared.lessons.*
import hanamaru.shared.text.{KanjiShown, PartWord, SentencePart}

import java.net.http.HttpClient
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

import utest.*

object ExerciseJudgeTests extends TestSuite {

  private val places = Places.fromEnvironment(
    System.getenv().asScala.toMap,
    Path.of(System.getProperty("user.home"))
  )

  // a tutor never set up: what the code cannot judge stays unjudged
  private def judgeWith(analyser: () => Option[Analyser]) = {
    val directory = Files.createTempDirectory("hanamaru-exercises")
    val http = HttpClient.newHttpClient()
    val tutor = LlamaServer(
      LocalSettings(Map.empty),
      directory.resolve("hanamaru.properties"),
      ModelFiles(HuggingFaceCache(directory), http),
      LlamaBuilds(directory, http, Download(http)),
      directory,
      http
    )
    ExerciseJudge(
      LlamaClient(tutor, http),
      analyser,
      () => None,
      KanjiHand(KanjiHandTests.forms, () => Set("会", "今"))
    )
  }

  private val judge = judgeWith(() => None)

  // the same, with the analyser's data in the cache: none without
  private lazy val analyser: Option[Analyser] =
    Some(Analyser.dictionaryIn(places.reference))
      .filter(Files.exists(_))
      .map(file => Analyser(file))

  private lazy val analysing: Option[ExerciseJudge] =
    analyser.map(analysis => judgeWith(() => Some(analysis)))

  private def exercise(kind: ExerciseKind, expected: String) = LessonExercise(
    "wa",
    kind,
    List(
      SentencePart("わたし", false, false),
      SentencePart("は", true, false),
      SentencePart("がくせいです。", false, true)
    ),
    "私は学生です。",
    "Je suis étudiant.",
    List("は", "も", "の", "か"),
    expected
  )

  private val particle = exercise(ExerciseKind.Particle, "は")
  private val translation = exercise(ExerciseKind.Translation, "わたしはがくせいです。")

  private val form = exercise(ExerciseKind.Form, "ました")
  private val meaning = exercise(ExerciseKind.Meaning, "Je suis étudiant.")

  private val reading = Exercises.reading(
    "wa",
    List(
      SentencePart(
        "わたし",
        false,
        false,
        None,
        Some("私"),
        KanjiShown.WithReading
      ),
      SentencePart("は", true, false),
      SentencePart("がくせい", false, true, None, Some("学生"), KanjiShown.Kanji),
      SentencePart("です。", false, false)
    ),
    "私は学生です。",
    "Je suis étudiant."
  )

  val tests: Tests = Tests {
    test("a sentence read: its kanji without their reading, read in kana") {
      def judged(answer: String) =
        judge.judged(ExerciseAnswer(reading, answer))
      assert(
        reading.parts.forall(_.shownAs != KanjiShown.WithReading),
        reading.expected == "わたしはがくせいです。",
        judged("わたし は がくせい です").right,
        judged("ワタシハガクセイデス").right,
        judged("わたしわがくせいです").explanation.nonEmpty,
        judged("わたしわがくせいです").right,
        !judged("わたしはせんせいです").right,
        !judged("").right
      )
    }
    test("a time read: the other readings of its minutes also right") {
      val time = ClockTimes.exercise(ClockTimes.Time(7, 10, half = false))
      def judged(answer: String) = judge.judged(ExerciseAnswer(time, answer))
      assert(
        judged("しちじ じゅっぷん").right,
        judged("しちじじっぷん").right,
        judged("しちじじっぷん").review.comparison
          .forall(_.sent.forall(_.mark == hanamaru.shared.answers.Mark.Same)),
        !judged("ななじじゅっぷん").right
      )
    }
    test("the form expected is right; another, no tutor to judge it, not") {
      assert(judge.judged(ExerciseAnswer(form, "ました")).right)
      assert(!judge.judged(ExerciseAnswer(form, "ます")).right)
    }
    test("a て form: no detail of kana forgiven, its rule said") {
      def judged(from: String, te: String, answer: String) = {
        val parts =
          List(
            SentencePart(te, true, false),
            SentencePart("ください。", false, false)
          )
        judge.judged(
          ExerciseAnswer(
            TeForms.exercise("te-kudasai", parts, "", "", List(from)),
            answer
          )
        )
      }
      assert(
        judged("のみます", "のんで", "nonde").right,
        judged("まちます", "まって", "まって").right,
        !judged("のみます", "のんで", "のんて").right,
        !judged("まちます", "まって", "まつて").right,
        !judged("のみます", "のんで", "").right,
        judged("のみます", "のんで", "のんて").review.judgement == Judgement.Wrong,
        judged("のみます", "のんで", "のみて").explanation
          .contains("のみます → のんで : み devient んで.")
      )
    }
    test("several て forms, each in its blank, the rule of the wrong one said") {
      val two = TeForms.exercise(
        "kute",
        List(
          SentencePart("きれいで", true, false),
          SentencePart("、", false, false),
          SentencePart("あかるくて", true, false),
          SentencePart("、ひろいです。", false, false)
        ),
        "",
        "",
        List("きれい", "あかるい")
      )
      def judged(answer: String) = judge.judged(ExerciseAnswer(two, answer))
      val slip = judged("きれくて あかるくて")
      assert(
        two.expected == "きれいで あかるくて",
        judged("kireide akarukute").right,
        !judged("きれいで ").right,
        !slip.right,
        slip.explanation.exists(said =>
          said.contains("on ajoute で") && !said.contains("あかるくて")
        )
      )
    }
    test("a meaning as expected, whatever its case, accents and punctuation") {
      assert(judge.judged(ExerciseAnswer(meaning, "je suis etudiant")).right)
    }
    test("another meaning, the tutor away, is left to the learner") {
      val verdict = judge.judged(ExerciseAnswer(meaning, "Je suis un élève"))
      assert(!verdict.right, verdict.toSelfGrade)
      val none = judge.judged(ExerciseAnswer(meaning, " "))
      assert(!none.right, !none.toSelfGrade)
    }
    test("the particle expected is right, by the code") {
      val verdict = judge.judged(ExerciseAnswer(particle, "は"))
      assert(
        verdict.right,
        !verdict.byTutor,
        verdict.review.judgement == Judgement.Right,
        verdict.review.faults.isEmpty
      )
    }
    test("particles typed in romaji or kana, each in its blank") {
      val two = particle.copy(
        parts = List(
          SentencePart("わたし", false, false),
          SentencePart("の", true, false),
          SentencePart("ちち", false, false),
          SentencePart("は", true, false),
          SentencePart("いしゃです。", false, true)
        ),
        expected = "の は"
      )
      assert(
        judge.judged(ExerciseAnswer(two, "no ha")).right,
        judge.judged(ExerciseAnswer(two, "の は")).right,
        !judge.judged(ExerciseAnswer(two, "no ")).right
      )
      // said as heard: wrong, its spelling explained, the particle marked in
      // the sentence filled
      val heard = judge.judged(ExerciseAnswer(two, "no wa"))
      assert(
        !heard.right,
        heard.explanation.exists(_.contains("ha, he, wo")),
        heard.review.faults.map(_.said.french) == List("わ au lieu de は")
      )
    }
    test("another particle, with no tutor to judge it, is not right") {
      val verdict = judge.judged(ExerciseAnswer(particle, "も"))
      assert(!verdict.right, !verdict.byTutor)
    }
    test("a translation as expected, whatever its spaces and punctuation") {
      val verdict = judge.judged(ExerciseAnswer(translation, "わたしは がくせいです"))
      assert(
        verdict.right,
        verdict.explanation.isEmpty,
        verdict.review.judgement == Judgement.Right
      )
      // a tenten left out: a detail, nearly, counted as right
      val detail = judge.judged(ExerciseAnswer(translation, "わたしは かくせいです"))
      assert(
        detail.right,
        detail.review.judgement == Judgement.Nearly,
        detail.review.faults.map(_.said.french) ==
          List("か au lieu de が (tenten ou maru)")
      )
    }
    test("a slip in a word: right for the lesson, the slip said") {
      def word(text: String) =
        SentencePart(text, false, false, Some(PartWord(text, text, "", "")))
      val listed = translation.copy(
        parts = List(
          word("わたし"),
          SentencePart("は", true, false),
          word("がくせい"),
          SentencePart("です", false, false),
          SentencePart("。", false, false)
        )
      )
      val slipped = judge.judged(ExerciseAnswer(listed, "わたしは がくせです"))
      assert(slipped.right, slipped.explanation.exists(_.contains("は")))
      assert(
        // the point itself missed
        !judge.judged(ExerciseAnswer(listed, "わたしが がくせいです")).right,
        // a slip in grammar beside it: です
        !judge.judged(ExerciseAnswer(listed, "わたしは がくせいだす")).right,
        // too many slips
        !judge.judged(ExerciseAnswer(listed, "わたは がくです")).right,
        // a word not as the dictionary has it: no slip allowed in it
        !judge.judged(ExerciseAnswer(translation, "わたしは がくせです")).right
      )
    }
    test("a slip within the nouns only, the analyser saying which") {
      def part(text: String, marked: Boolean = false) =
        SentencePart(text, marked, false)
      // 田中さんの車ですか: たなか, さん and くるま nouns
      val parts = List(
        part("たなか") -> true,
        part("さん") -> true,
        part("の", marked = true) -> false,
        part("くるま") -> true,
        part("です") -> false,
        part("か") -> false
      )
      assert(
        ExerciseJudge.pointRight("たなかさのくるまですか", parts),
        !ExerciseJudge.pointRight("たなかさんのくるまでしか", parts),
        !ExerciseJudge.pointRight("たなかさんはくるまですか", parts),
        ExerciseJudge.isNoun(List("接尾辞", "名詞的", "一般")),
        !ExerciseJudge.isNoun(List("助動詞"))
      )
    }
    test("in the other script, right, and the script said") {
      val verdict = judge.judged(ExerciseAnswer(translation, "ワタシハ ガクセイデス。"))
      assert(verdict.right, verdict.explanation.exists(_.contains("hiragana")))
      val bread = translation.copy(
        parts = List(
          SentencePart("パン", false, false),
          SentencePart("です", false, false)
        ),
        expected = "パンです"
      )
      val inHiragana = judge.judged(ExerciseAnswer(bread, "ぱんです"))
      assert(
        inHiragana.right,
        inHiragana.explanation.exists(_.contains("パン s'écrit en katakana"))
      )
    }
    test("は typed as it sounds is right, and said so") {
      val verdict = judge.judged(ExerciseAnswer(translation, "わたしわがくせいです"))
      assert(verdict.right, verdict.explanation.exists(_.contains("は")))
    }
    test("いい for よい, この for その: right, no difference shown") {
      val parts = List(
        SentencePart("その", false, false),
        SentencePart("ほん", false, true),
        SentencePart("は", true, false),
        SentencePart("よい", false, true),
        SentencePart("です。", false, false)
      )
      val good = translation.copy(parts = parts, expected = "そのほんはよいです。")
      val verdict = judge.judged(ExerciseAnswer(good, "このほんはいいです"))
      assert(
        verdict.right,
        !verdict.byTutor,
        verdict.review.judgement == Judgement.Right,
        verdict.explanation.exists(_.contains("いい et よい")),
        verdict.explanation.exists(_.contains("その"))
      )
      // a place is not one: ここ for そこ says another place
      assert(
        ExerciseJudge
          .saidOtherwise(
            "ここです",
            List(
              SentencePart("そこ", false, false),
              SentencePart("です", false, false)
            )
          )
          .isEmpty,
        // nor are いい's letters in another word
        ExerciseJudge
          .saidOtherwise(
            "つよいです",
            List(
              SentencePart("つよい", false, false),
              SentencePart("です", false, false)
            )
          )
          .isEmpty
      )
    }
    test("じゃありません for ではありません is right, the written form said") {
      val negation = translation.copy(expected = "がくせいではありません。")
      val verdict = judge.judged(ExerciseAnswer(negation, "がくせいじゃありません"))
      assert(verdict.right, verdict.explanation.exists(_.contains("ではありません")))
    }
    test(
      "written with kanji, all or some: right; in kana, the kanji recalled"
    ) {
      analysing.foreach { judge =>
        val company = translation.copy(
          parts = List(
            SentencePart("かいしゃ", false, false, written = Some("会社")),
            SentencePart("です", false, false)
          ),
          expected = "かいしゃです"
        )
        val inKana = judge.judged(ExerciseAnswer(company, "かいしゃです"))
        assert(
          judge.judged(ExerciseAnswer(company, "会社です")).right,
          judge.judged(ExerciseAnswer(company, "会しゃです")).right,
          inKana.right,
          inKana.explanation.exists(_.contains("会しゃ"))
        )
      }
    }
    test(
      "a word written with kanji the sentence shows in kana: read back, right"
    ) {
      analysing.foreach { judge =>
        val going = translation.copy(
          parts = List(
            SentencePart(
              "あした",
              false,
              false,
              Some(PartWord("明日", "あした", "demain", "tomorrow"))
            ),
            SentencePart("かいしゃ", false, false, written = Some("会社")),
            SentencePart("へ", true, false),
            SentencePart("いきます", false, false)
          ),
          expected = "あしたかいしゃへいきます"
        )
        val verdict = judge.judged(ExerciseAnswer(going, "明日会社へいきます"))
        val forgotten = judge.judged(ExerciseAnswer(going, "明日かいしゃへいきます"))
        assert(
          verdict.right,
          verdict.explanation.isEmpty,
          verdict.review.comparison.exists(
            _.sent.take(2).map(_.text) == List("明日", "会社")
          ),
          forgotten.right,
          forgotten.explanation.exists(_.contains("かいしゃ → 会しゃ"))
        )
      }
    }
    test("a word's kana within another word's are not it written in kana") {
      val now = translation.copy(
        parts = List(
          SentencePart("いま", false, false, written = Some("今")),
          SentencePart("、うちにいます", false, false)
        ),
        expected = "いま、うちにいます"
      )
      analysing.foreach { judge =>
        val inKanji = judge.judged(ExerciseAnswer(now, "今、うちにいます"))
        val inKana = judge.judged(ExerciseAnswer(now, "いま、うちにいます"))
        assert(
          inKanji.right,
          inKanji.explanation.isEmpty,
          inKana.right,
          inKana.explanation.exists(_.contains("いま → 今"))
        )
      }
      // without the analyser, no word is told written in kana
      assert(
        judge.judged(ExerciseAnswer(now, "いま、うちにいます")).explanation.isEmpty
      )
    }
    test("a slip in a verb or an ending is wrong, the tutor not asked") {
      for {
        analysis <- analyser
        judge <- analysing
      } {
        // 赤い服を着ています, its ている the point
        val japanese = "赤い服を着ています。"
        val tokens = analysis.tokens(japanese)
        val wearing = Exercises.translation(
          "teiru",
          SentenceLayout
            .laidOut(tokens, index => Set("て", "い")(tokens(index).surface)),
          japanese,
          "Je porte des vêtements rouges.",
          Nil
        )
        def judged(answer: String) =
          judge.judged(ExerciseAnswer(wearing, answer))
        val cut = judged("あかいふくをきっています")
        val said = judged("あかいふくをきてます")
        assert(
          judged("あかいふくをきています").right,
          // きって, of 切る: another verb
          !cut.right,
          !cut.byTutor,
          cut.explanation.exists(_.contains("きています")),
          !judged("あかいふくをきいています").right,
          !judged("あかいふくをきていまし").right,
          // a letter added just after the verb counts
          !judged("あかいふくをきていますう").right,
          // ている said shortened: right, said so
          said.right,
          said.explanation.exists(_.contains("てます")),
          // a slip in a noun: right for the point
          judged("あかいふくおきています").right,
          judged("あかいふうをきています").right
        )
      }
    }
    test("nothing typed is not right, and the tutor is not asked") {
      val verdict = judge.judged(ExerciseAnswer(translation, ""))
      assert(
        !verdict.right,
        !verdict.byTutor,
        verdict.review.judgement == Judgement.Wrong,
        verdict.review.summary.exists(_.french == "Pas de réponse donnée")
      )
    }
  }
}
