package hanamaru.backend.lessons

import hanamaru.backend.lessons.FreePractice.*
import hanamaru.backend.reference.Token
import hanamaru.shared.lessons.{FreeChoice, FreeKind}

import scala.util.Random

import utest.*

object FreePracticeTests extends TestSuite {
  private def token(surface: String, form: String, pos: String*) =
    Token(surface, form, surface, pos.toList)

  private val points = Curriculum.points
  private def upTo(id: String) = points.indexWhere(_.id == id)
  private def point(id: String) = points.find(_.id == id).get

  // 田中さんは学校へ行きます。
  private val going = List(
    token("田中", "田中", "名詞", "固有名詞", "人名", "姓"),
    token("さん", "さん", "接尾辞", "名詞的", "一般"),
    token("は", "は", "助詞", "係助詞"),
    token("学校", "学校", "名詞", "普通名詞", "一般"),
    token("へ", "へ", "助詞", "格助詞"),
    token("行き", "行く", "動詞", "非自立可能", "*", "*", "五段-カ行", "連用形-一般"),
    token("ます", "ます", "助動詞", "*", "*", "*", "助動詞-マス", "終止形-一般"),
    token("。", "。", "補助記号", "句点")
  )

  private val go = Word(1, List("行く", "いく"))
  private val see = Word(2, List("見る", "みる"))
  private val school = Word(3, List("学校", "がっこう"))
  private val nouns = (10L to 19L).toList.map(id => Word(id, List(s"名$id")))
  private val pool = Pool(
    points.take(upTo("ni-he") + 1),
    List(go, see),
    school :: nouns,
    Map("行" -> List(go), "学" -> List(school))
  )
  private val nothing = FreeChoice(List(FreeKind.FromFrench), Nil, Nil, Nil)

  private def drawn(
      choice: FreeChoice,
      tally: Tally = Tally.empty,
      kind: FreeKind = FreeKind.FromFrench,
      passage: Passage = Passage.Sentence,
      seed: Int = 1
  ) = target(pool, choice, tally, kind, passage, Random(seed))

  val tests: Tests = Tests {
    test("nothing chosen: a point, a word that says what is done, another") {
      val sentence = drawn(nothing)
      val text = drawn(nothing, passage = Passage.Text)
      assert(
        sentence.points.size == 1,
        sentence.words.size == 2,
        sentence.words.count(pool.doing.contains) == 1,
        sentence.kanji.isEmpty,
        text.points.size == 2,
        text.words.size == 3,
        text.wordsNeeded == 2
      )
    }
    test("only what is chosen of a kind, held least first, failed behind") {
      val chosen = List("desu", "wa", "no")
      val choice = nothing.copy(points = chosen)
      val tally = Tally(
        Map(Item.Point("desu") -> 1, Item.Point("no") -> 1),
        Map(Item.Point("no") -> 2)
      )
      assert(
        (1 to 20).forall(seed =>
          chosen.contains(drawn(choice, seed = seed).points.head.id)
        ),
        drawn(choice, tally).points.map(_.id) == List("wa"),
        drawn(choice, tally, passage = Passage.Text).points.map(_.id) ==
          List("wa", "desu")
      )
    }
    test("as written, every chosen item held as often as the others") {
      val choice = nothing.copy(points = List("desu", "wa", "no"))
      val held = (0 until 6).foldLeft(Tally.empty)((tally, seed) =>
        tally.heldIn(drawn(choice, tally, seed = seed).items)
      )
      assert(choice.points.forall(id => held.held(Item.Point(id)) == 2))
    }
    test("a kanji in a word written with it, its writing first") {
      val choice = nothing.copy(kanji = List("学"))
      val withKanji = drawn(choice)
      val toRead = drawn(nothing, kind = FreeKind.Reading)
      assert(
        withKanji.kanji == List("学"),
        withKanji.words.contains(school),
        toRead.kanji.size == 1,
        toRead.kanjiNeeded == 1,
        drawn(nothing).kanji.isEmpty
      )
    }
    test("many kanji learned: a sentence to read shows three") {
      val many = pool.copy(kanji =
        nouns.map(noun => noun.forms.head.take(1) + noun.id -> List(noun)).toMap
      )
      val toRead = target(
        many,
        nothing,
        Tally.empty,
        FreeKind.Reading,
        Passage.Sentence,
        Random(1)
      )
      assert(
        toRead.kanji.size == kanjiToRead,
        toRead.kanjiNeeded == kanjiToRead,
        toRead.kanji.forall(literal =>
          toRead.words.exists(many.kanji(literal).contains)
        )
      )
    }
    test("words chosen drawn rather than the others") {
      val choice = nothing.copy(words = List(2L, 12L, 13L))
      assert(
        (1 to 10).forall(seed =>
          drawn(choice, seed = seed).words
            .map(_.id)
            .toSet
            .subsetOf(Set(2L, 12L, 13L))
        )
      )
    }
    test("what a sentence holds, asked or not") {
      val held = FreePractice.held(pool, going, List("田中", "行き"))
      assert(
        held(Item.Point("ni-he")),
        held(Item.Word(1)),
        held(Item.Word(3)),
        held(Item.Kanji("行")),
        // 学校, shown in kana
        !held(Item.Kanji("学")),
        !held(Item.Word(2))
      )
    }
    test("one text in three, a sentence to read always one") {
      assert(
        (0 until 6).map(passageAt(FreeKind.FromFrench, _)) == List(
          Passage.Sentence,
          Passage.Sentence,
          Passage.Text,
          Passage.Sentence,
          Passage.Sentence,
          Passage.Text
        ),
        (0 until 6).forall(passageAt(FreeKind.Reading, _) == Passage.Sentence)
      )
    }
    test("the points that say verbs and adjectives are in the curriculum") {
      assert(FreePractice.doingFrom.values.forall(points.map(_.id).toSet))
    }
    test("words said again and again, sentences said again") {
      val asked = go.forms.toSet
      val written = TextWriter.Written("田中さんは学校へ行きます。", "")
      assert(
        TextWriter.wordsSaid(going) == Set("田中", "学校", "行く"),
        TextWriter.worn(
          List(Set("田中", "行く"), Set("田中", "行く"), Set("田中", "見る")),
          asked,
          Set.empty
        ) == List("田中"),
        TextWriter.worn(List.fill(3)(Set("田中", "学校")), asked, Set("学")) ==
          List("田中"),
        TextWriter.sentencesSaid(going ++ going) ==
          List(Set("田中", "学校", "行く"), Set("田中", "学校", "行く")),
        // two sentences where one is asked, all their words counted
        TextWriter.close(List(written -> (going ++ going)), Nil, asked).size ==
          1,
        TextWriter
          .close(
            List(written -> going),
            List(Set("田中", "明日", "学校", "行く")),
            asked
          )
          .size == 1,
        TextWriter
          .close(List(written -> going), List(Set("田中", "見る")), asked)
          .isEmpty,
        // before, the words asked left out
        TextWriter
          .close(List(written -> going), List(Set("田中", "行く")), asked)
          .isEmpty,
        // in the same text, all words but one said again
        TextWriter
          .close(
            List(
              written -> going,
              written -> going.map(token =>
                if (token.surface == "田中") token.copy(dictionaryForm = "山田")
                else token
              )
            ),
            Nil,
            asked
          )
          .size == 1,
        // in the same text
        TextWriter
          .close(List(written -> going, written -> going), Nil, asked)
          .size == 1,
        TextWriter.bare("田中さんは 学校へ、行きます。") == "田中さんは学校へ行きます"
      )
    }
    test("free sentences checked against their target") {
      val known = Set("学校", "行く")
      def problems(target: TextWriter.Target, at: String) =
        TextWriter.problems(target, List(going), upTo(at), known)
      def on(
          ids: List[String],
          words: List[Word] = Nil,
          kanji: List[String] = Nil
      ) = TextWriter.Target(
        ids.map(point),
        words,
        kanji,
        kanji.toSet,
        1,
        Passage.Sentence
      )
      assert(
        problems(on(List("ni-he"), List(go, see), List("学")), "de").isEmpty,
        TextWriter.problems(
          on(List("ni-he"), List(go)),
          List(going ++ going),
          upTo("de"),
          known
        ) == List(
          "two sentences written where one is asked: write a single sentence"
        ),
        problems(on(List("ni-he"), List(see)), "de") ==
          List("only 0 of the words 見る used, not 1"),
        problems(on(List("ni-he", "no")), "de") ==
          List("the grammar point 〜の〜 is not used"),
        problems(on(List("ni-he"), kanji = List("見")), "de") ==
          List("no word written with 見 in kanji"),
        on(List("ni-he"), List(go, see, school), List("学")).wordsNeeded == 1,
        problems(
          on(List("ni-he"), kanji = List("学", "行", "見")).copy(kanjiNeeded = 3),
          "de"
        ) ==
          List(
            "only 2 different kanji written, not 3: write words with 学, 行, 見 in kanji"
          ),
        problems(on(List("ni-he")), "wo") ==
          List("grammar not learned yet: へ")
      )
    }
  }
}
