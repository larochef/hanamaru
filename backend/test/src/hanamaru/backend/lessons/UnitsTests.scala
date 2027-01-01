package hanamaru.backend.lessons

import hanamaru.backend.learner.{CardKind, ItemKind, LearnerStore}
import hanamaru.backend.reference.{
  Dictionary,
  KanjiBook,
  KanjiStories,
  WordMeanings
}
import hanamaru.backend.storage.{Database, Places}
import hanamaru.shared.dictionary.{DictionaryWord, Meaning}
import hanamaru.shared.kana.{Kana, Script}
import hanamaru.shared.learner.Grade
import hanamaru.shared.lessons.SymbolKind

import java.nio.file.{Files, Path}
import java.text.Normalizer
import java.time.Instant
import scala.jdk.CollectionConverters.*

import utest.*

object UnitsTests extends TestSuite {

  // no kanji taught: the units' kanji left out
  private val noKanji: () => Option[String => Option[KanjiFacts]] =
    () => Some(_ => None)

  // the kanji as KANJIDIC gives them, their parts left out
  private def factsIn(book: KanjiBook): String => Option[KanjiFacts] =
    literal =>
      book
        .kanji(literal)
        .flatMap(each =>
          each.grade.map(KanjiFacts(_, each.strokes, Nil, each.frequency))
        )

  // the kanji the units teach, those of every grade, with no learner yet
  private def taughtBy(words: Dictionary, book: KanjiBook): Set[String] = {
    val units = Units(
      Curriculum.points,
      () => Some(words),
      LearnerStore(
        Database.open(
          Files.createTempDirectory("hanamaru-units").resolve("learner.db")
        )
      ),
      () => Some(factsIn(book))
    )
    Curriculum.points.flatMap(units.kanjiOf(_).getOrElse(Nil)).toSet
  }

  // a kanji of grade 1, of so many strokes and parts
  private def facts(strokes: Int, parts: String*): KanjiFacts =
    KanjiFacts(1, strokes, parts.toList)

  // the dictionary where the application keeps it, once it has been started
  private lazy val dictionary: Option[Dictionary] = {
    val places = Places.fromEnvironment(
      System.getenv().asScala.toMap,
      Path.of(System.getProperty("user.home"))
    )
    Some(places.reference.resolve("dictionary.db"))
      .filter(Files.exists(_))
      .map(file => Dictionary(Database.connect(file)))
  }

  // the kanji where the application keeps them, once it has been started
  private lazy val kanjiBook: Option[KanjiBook] = {
    val places = Places.fromEnvironment(
      System.getenv().asScala.toMap,
      Path.of(System.getProperty("user.home"))
    )
    Some(places.reference.resolve("kanji.db"))
      .filter(Files.exists(_))
      .map(file => KanjiBook(Database.connect(file)))
  }

  // every kana of a script read and written, past their first steps
  private def learned(learner: LearnerStore, script: Script, at: Instant) =
    Kana.taught
      .filter(_.script == script)
      .foreach(kana =>
        List(CardKind.Reading, CardKind.Writing).foreach(card =>
          learner
            .reviewed(ItemKind.Kana, kana.character, card, Grade.Easy, "", at)
        )
      )

  private def entry(
      id: Long,
      level: Int,
      writings: List[String],
      readings: String*
  ) =
    DictionaryWord(
      id,
      level,
      writings,
      readings.toList,
      usuallyKana = false,
      List(Meaning("eng", Nil, List("x")))
    )

  val tests: Tests = Tests {
    test(
      "the entry meant: the reading asked for, the form as usually written, the core vocabulary's"
    ) {
      val top = entry(1, 0, List("上"), "かみ")
      val above = entry(2, 5, List("上"), "うえ")
      assert(Units.chosen(List(top, above), "上", Some("うえ")).contains(above))
      val rare = entry(3, 0, List("何"), "なに")
      val core = entry(4, 5, List("何"), "なに", "なん")
      assert(Units.chosen(List(rare, core), "何", None).contains(core))
      assert(Units.chosen(List(rare), "何", Some("いつ")).isEmpty)
    }
    test("every word of every unit is in the dictionary") {
      dictionary match {
        case None =>
          println(
            "Units' words not looked up: the dictionary is not in the cache"
          )
        case Some(words) =>
          val learner = LearnerStore(
            Database.open(
              Files.createTempDirectory("hanamaru-units").resolve("learner.db")
            )
          )
          val units =
            Units(Curriculum.points, () => Some(words), learner, noKanji)
          Curriculum.points.foreach { point =>
            val found = units.wordsOf(point)
            val missing = point.wordForms.filterNot(form =>
              found.exists(word =>
                word.writings.contains(form) || word.readings.contains(form)
              )
            )
            assert(missing.isEmpty, point.id.nonEmpty)
            println(
              s"UNIT ${point.id}: " + found
                .map(word =>
                  s"${word.writings.headOption.getOrElse("")}(${word.readings.head})"
                )
                .mkString(" ")
            )
          }
      }
    }
    test(
      "the next unit opens once its point is practised and most of its words are stable"
    ) {
      dictionary.foreach { words =>
        val learner = LearnerStore(
          Database.open(
            Files.createTempDirectory("hanamaru-units").resolve("learner.db")
          )
        )
        val units =
          Units(Curriculum.points, () => Some(words), learner, noKanji)
        val first = Curriculum.points.head
        assert(units.current.map(_.point.id).contains(first.id))
        val at = Instant.parse("2026-11-24T10:00:00Z")
        val unitWords = units.wordsOf(first)
        unitWords
          .take((unitWords.size * Units.acquiredShare).ceil.toInt)
          .foreach(word =>
            learner.reviewed(
              ItemKind.Word,
              word.id.toString,
              CardKind.Production,
              Grade.Easy,
              "",
              at
            )
          )
        // the words without the lesson: the unit is still under way
        assert(units.current.map(_.point.id).contains(first.id))
        learner.reviewed(
          ItemKind.Grammar,
          first.id,
          CardKind.Usage,
          Grade.Easy,
          "",
          at
        )
        // the words and the lesson without its hiragana: still under way
        assert(units.current.map(_.point.id).contains(first.id))
        learned(learner, Script.Hiragana, at)
        // acquired: still the unit under way, until the learner moves on
        assert(
          units.current.exists(unit =>
            unit.point.id == first.id && unit.acquired
          )
        )
        assert(
          units.onward.contains(List(first) -> Some(Curriculum.points(1)))
        )
        units.moveOn(at)
        assert(units.current.map(_.point.id).contains(Curriculum.points(1).id))
        assert(units.onward.isEmpty)
      }
    }
    test("a unit with kanji opens the next once they are read and written") {
      dictionary.foreach { words =>
        val learner = LearnerStore(
          Database.open(
            Files.createTempDirectory("hanamaru-units").resolve("learner.db")
          )
        )
        // 学 the only kanji taught: the first unit's (学生), carried on to the
        // first unit with kanji
        val units = Units(
          Curriculum.points,
          () => Some(words),
          learner,
          () =>
            Some(literal => Option.when(literal == "学")(KanjiFacts(1, 8, Nil)))
        )
        val withKanji = Curriculum.points(Units.firstUnitWithKanji)
        assert(units.kanjiOf(Curriculum.points.head).contains(Nil))
        assert(units.kanjiOf(withKanji).contains(List("学")))
        val at = Instant.parse("2026-11-24T10:00:00Z")
        def reviewed(kind: ItemKind, key: String, card: CardKind) =
          learner.reviewed(kind, key, card, Grade.Easy, "", at)
        learned(learner, Script.Hiragana, at)
        learned(learner, Script.Katakana, at)
        Curriculum.points.take(Units.firstUnitWithKanji + 1).foreach { point =>
          units
            .wordsOf(point)
            .foreach(word =>
              reviewed(ItemKind.Word, word.id.toString, CardKind.Production)
            )
          reviewed(ItemKind.Grammar, point.id, CardKind.Usage)
        }
        reviewed(ItemKind.Kanji, "学", CardKind.Reading)
        // the units before acquired, left together
        val before = Curriculum.points.take(Units.firstUnitWithKanji)
        assert(units.onward.contains(before -> Some(withKanji)))
        units.moveOn(at)
        // read, not written yet: the unit is still under way
        assert(
          units.current.exists(unit =>
            unit.point.id == withKanji.id && !unit.acquired
          )
        )
        units.moveOn(at)
        assert(units.current.map(_.point.id).contains(withKanji.id))
        reviewed(ItemKind.Kanji, "学", CardKind.Writing)
        assert(units.current.exists(_.acquired))
        units.moveOn(at)
        assert(
          units.current
            .map(_._1.id)
            .contains(Curriculum.points(Units.firstUnitWithKanji + 1).id)
        )
      }
    }
    test("each kanji the units may teach has its story, and no other") {
      (dictionary, kanjiBook) match {
        case (Some(words), Some(book)) =>
          // those of the first two grades, 汽 too, and those of later ones
          val taught = (1 to Units.kanjiGrades)
            .flatMap(book.ofGrade)
            .map(_.literal)
            .toSet ++ taughtBy(words, book)
          val written = KanjiStories.all.keySet
          assert(taught -- written == Set.empty[String])
          assert(written -- taught == Set.empty[String])
        case _ =>
          println("Kanji stories not checked: the cache is incomplete")
      }
    }
    test("a unit known already: its cards known, to confirm, then left") {
      dictionary.foreach { words =>
        val learner = LearnerStore(
          Database.open(
            Files.createTempDirectory("hanamaru-units").resolve("learner.db")
          )
        )
        val units = Units(
          Curriculum.points,
          () => Some(words),
          learner,
          () =>
            Some(literal => Option.when(literal == "学")(KanjiFacts(1, 8, Nil)))
        )
        val at = Instant.parse("2026-11-24T10:00:00Z")
        val first = Curriculum.points.head
        val word = units.wordsOf(first).head
        // a word past its first steps already is left as it was
        learner.reviewed(
          ItemKind.Word,
          word.id.toString,
          CardKind.Production,
          Grade.Easy,
          "",
          at
        )
        val before = learner.memory(
          ItemKind.Word,
          word.id.toString,
          CardKind.Production
        )
        assert(units.declaredKnown(at.plusSeconds(60)).isRight)
        assert(
          units.current.map(_.point.id).contains(Curriculum.points(1).id),
          learner
            .memory(
              ItemKind.Word,
              word.id.toString,
              CardKind.Meaning
            )
            .nonEmpty,
          learner.memory(ItemKind.Grammar, first.id, CardKind.Usage).nonEmpty,
          learner.memory(ItemKind.Kana, "あ", CardKind.Writing).nonEmpty
        )
        val standing = units.progressOf(first, units.standing())
        assert(
          standing.acquired,
          learner.memory(
            ItemKind.Word,
            word.id.toString,
            CardKind.Production
          ) == before
        )
      }
    }
    test(
      "the first unit's symbols are the hiragana, the second's the katakana"
    ) {
      dictionary.foreach { words =>
        val learner = LearnerStore(
          Database.open(
            Files.createTempDirectory("hanamaru-units").resolve("learner.db")
          )
        )
        val units =
          Units(Curriculum.points, () => Some(words), learner, noKanji)
        val List(first, second) = Curriculum.points.take(2): @unchecked
        assert(
          units.symbolsOf(first).map(_.kind).contains(SymbolKind.Hiragana),
          units.symbolsOf(second).map(_.kind).contains(SymbolKind.Katakana),
          units
            .symbolsOf(first)
            .map(_.characters.size)
            .contains(
              Kana.taught.count(_.script == Script.Hiragana)
            )
        )
        // no kana met: the first unit's words wait for them
        assert(units.current.exists(!_.symbolsMet))
        learner.reviewed(
          ItemKind.Kana,
          "あ",
          CardKind.Reading,
          Grade.Good,
          "",
          Instant.parse("2026-11-24T10:00:00Z")
        )
        assert(units.current.exists(!_.symbolsMet))
        learned(learner, Script.Hiragana, Instant.parse("2026-11-24T10:00:00Z"))
        assert(units.current.exists(_.symbolsMet))
      }
    }
    test("a kanji unit's words never wait for its kanji to be met") {
      dictionary.foreach { words =>
        val learner = LearnerStore(
          Database.open(
            Files.createTempDirectory("hanamaru-units").resolve("learner.db")
          )
        )
        val units = Units(
          Curriculum.points,
          () => Some(words),
          learner,
          () =>
            Some(literal => Option.when(literal == "学")(KanjiFacts(1, 8, Nil)))
        )
        val withKanji = Curriculum.points(Units.firstUnitWithKanji)
        // 学 never met: its unit's words and lesson still come
        assert(units.progressOf(withKanji, units.standing()).symbolsMet)
      }
    }
    test("a lapse does not close a unit acquired") {
      dictionary.foreach { words =>
        val learner = LearnerStore(
          Database.open(
            Files.createTempDirectory("hanamaru-units").resolve("learner.db")
          )
        )
        val units =
          Units(Curriculum.points, () => Some(words), learner, noKanji)
        val first = Curriculum.points.head
        val at = Instant.parse("2026-11-24T10:00:00Z")
        units
          .wordsOf(first)
          .foreach(word =>
            learner.reviewed(
              ItemKind.Word,
              word.id.toString,
              CardKind.Production,
              Grade.Easy,
              "",
              at
            )
          )
        learner.reviewed(
          ItemKind.Grammar,
          first.id,
          CardKind.Usage,
          Grade.Easy,
          "",
          at
        )
        learned(learner, Script.Hiragana, at)
        units.moveOn(at)
        assert(units.current.map(_.point.id).contains(Curriculum.points(1).id))
        // every word of the unit missed at its next review: relearning
        units
          .wordsOf(first)
          .foreach(word =>
            learner.reviewed(
              ItemKind.Word,
              word.id.toString,
              CardKind.Production,
              Grade.Again,
              "",
              at.plusSeconds(86400 * 10)
            )
          )
        learner.reviewed(
          ItemKind.Kana,
          "あ",
          CardKind.Writing,
          Grade.Again,
          "",
          at.plusSeconds(86400 * 10)
        )
        assert(units.current.map(_.point.id).contains(Curriculum.points(1).id))
        assert(units.progressOf(first, units.standing()).acquired)
      }
    }
    test("the kanji spread across the units, a few each, every one once") {
      // every character of the units' words taken for a kanji of grade 1
      val byUnit = Units.kanjiByUnit(
        Curriculum.points.map(point => point.id -> point.wordForms),
        literal => Option.when(literal.head >= '\u4e00')(KanjiFacts(1, 5, Nil))
      )
      val all = byUnit.flatMap(_._2)
      assert(byUnit.map(_._1) == Curriculum.points.map(_.id))
      assert(all.distinct == all)
      assert(
        byUnit.init.forall(_._2.count(!Units.numerals(_)) <= Units.kanjiPerUnit)
      )
      // none in the first units
      assert(byUnit.take(Units.firstUnitWithKanji).forall(_._2.isEmpty))
      val inWords = Curriculum.points
        .flatMap(_.wordForms)
        .flatMap(_.map(_.toString))
        .filter(_.head >= '\u4e00')
        .toSet
      assert(all.toSet == inWords)
    }
    test(
      "the kanji most worth it first: in more words, simpler, parts known, alone"
    ) {
      // 日 in four words; 川 and 山 in one, simple, words alone; 月 in two,
      // 木 in one but a part of 森, neither alone; 森 alone, but its part not
      // known yet; 曜 in one, hard, not alone, last of all
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> List("日月", "日曜", "月日", "森", "木日", "川", "山"),
        "d" -> Nil
      )
      val known = Map(
        "日" -> facts(4),
        "月" -> facts(4),
        "曜" -> facts(18),
        "木" -> facts(4),
        "川" -> facts(3),
        "山" -> facts(3),
        "森" -> facts(12, "木")
      )
      val List(_, _, (_, kanji), (_, last)) =
        Units.kanjiByUnit(units, known.get): @unchecked
      assert(
        kanji == List("日", "川", "山", "月", "木", "森"),
        last == List("曜")
      )
      assert(
        Units.worth(2, 0, 4, partsKnown = true) >
          Units.worth(2, 0, 16, partsKnown = true),
        Units.worth(2, 0, 4, partsKnown = true, alone = false) <
          Units.worth(2, 0, 4, partsKnown = true),
        Units.worth(2, 0, 4, partsKnown = false) <
          Units.worth(2, 0, 4, partsKnown = true),
        Units.worth(2, 3, 4, partsKnown = true) >
          Units.worth(2, 0, 4, partsKnown = true)
      )
    }
    test("a unit teaches a few hard kanji at most") {
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> List("語語", "語読", "読話", "話聞", "聞人"),
        "d" -> Nil
      )
      val known = Map(
        "語" -> facts(14),
        "読" -> facts(14),
        "話" -> facts(13),
        "聞" -> facts(14),
        "人" -> facts(2)
      )
      val byUnit = Units.kanjiByUnit(units, known.get).toMap
      assert(
        byUnit("c").count(known(_).strokes >= Units.hardStrokes) ==
          Units.hardPerUnit,
        byUnit("c").contains("人"),
        byUnit("d").size == 4 - Units.hardPerUnit
      )
    }
    test("a hard kanji whose parts are known is not hard any more") {
      // 読 less 言 and 売, both known: three strokes left to learn
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> List("言", "売", "語語", "話話", "聞聞", "読読"),
        "d" -> Nil
      )
      val known = Map(
        "言" -> facts(7),
        "売" -> facts(7),
        "語" -> facts(14),
        "話" -> facts(13),
        "聞" -> facts(14),
        "読" -> facts(14, "言", "売")
      )
      val byUnit = Units.kanjiByUnit(units, known.get).toMap
      assert(byUnit("c").toSet == Set("言", "売", "語", "話", "聞", "読"))
    }
    test(
      "later grades: the frequent ones and those pulled forward, no others"
    ) {
      val units = List("a" -> Nil, "b" -> Nil, "c" -> List("私", "駅", "階"))
      val known = Map(
        "私" -> KanjiFacts(6, 7, Nil, Some(242)),
        "駅" -> KanjiFacts(3, 14, Nil, Some(724)),
        "階" -> KanjiFacts(3, 12, Nil, Some(513))
      )
      assert(
        Units.pulledForward("駅"),
        Units.kanjiByUnit(units, known.get).toMap.apply("c").toSet ==
          Set("私", "駅")
      )
    }
    test("a kanji set in a unit by hand waits for it, and comes first there") {
      // 両, worth the most from the start, set in te-oku
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> List("両", "両人", "両山"),
        "te-oku" -> List("川")
      )
      val known = Map(
        "両" -> facts(6),
        "人" -> facts(2),
        "山" -> facts(3),
        "川" -> facts(3)
      )
      val byUnit = Units.kanjiByUnit(units, known.get).toMap
      assert(
        byUnit("c").toSet == Set("人", "山"),
        byUnit("te-oku") == List("両", "川"),
        Units.setIn.values.forall(unit =>
          Curriculum.points.exists(_.id == unit)
        )
      )
    }
    test("a kanji alone in a word, or waited for, is worth more") {
      // 東 in 東京 only, then alone in 東; 川 alone from the start
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> List("東京", "川"),
        "d" -> List("東")
      )
      val known = Map(
        "東" -> facts(8),
        "京" -> facts(8),
        "川" -> facts(3)
      )
      assert(
        Units.kanjiByUnit(units, known.get).toMap.apply("c").head == "川",
        Units.waited(Units.waitedUnits.toInt) == 2,
        Units.waited(0) == 1
      )
    }
    test("the numerals together, beyond the most a unit teaches") {
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> (Units.numerals.toList ++ "日月火水木金土".map(_.toString)),
        "d" -> Nil
      )
      val known = (Units.numerals ++ "日月火水木金土".map(_.toString))
        .map(_ -> facts(4))
        .toMap
      val byUnit = Units.kanjiByUnit(units, known.get).toMap
      assert(
        byUnit("c").toSet == Units.numerals,
        byUnit("d").size == 7
      )
    }
    test("the units left keep the kanji met; the unit under way, its own") {
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> List("日本", "月曜", "木水"),
        "d" -> List("火金土"),
        "e" -> Nil
      )
      val known = "日本月曜木水火金土".map(_.toString).map(_ -> facts(4)).toMap
      // met in "c", left: more than a unit teaches now; one in "d", under way
      val metInC = "水曜木日本月火".map(_.toString).toList
      val met = Map("c" -> metInC, "d" -> List("土"))
      val byUnit = Units.kanjiByUnit(units, known.get, met, underWay = 3).toMap
      assert(byUnit("c") == metInC)
      assert(byUnit("d") == List("土", "金"))
      // a kanji of the unit under way met: the unit's kanji stay the same
      val next = byUnit("d").drop(1).head
      val later = Units
        .kanjiByUnit(
          units,
          known.get,
          met.updated("d", List("土", next)),
          underWay = 3
        )
        .toMap
      assert(later("d").toSet == byUnit("d").toSet, later("e") == byUnit("e"))
    }
    test("the units left filled up with kanji never met, then kept so") {
      val units = List(
        "a" -> Nil,
        "b" -> Nil,
        "c" -> List("日本", "月曜", "木水"),
        "d" -> List("火金"),
        "e" -> Nil
      )
      val known = "日本月曜木水火金".map(_.toString).map(_ -> facts(4)).toMap
      // 水 met in "c", 日 in "d", both left: 日 stays in "d"
      val met = Map("c" -> List("水"), "d" -> List("日"))
      val byUnit = Units.kanjiByUnit(units, known.get, met, underWay = 4).toMap
      assert(byUnit("c") == List("水", "本", "月", "曜", "木"))
      assert(byUnit("d") == List("日", "火", "金"))
      // once kept, a unit left keeps its kanji, whenever they are met
      val kept = Map("c" -> List("水", "本"), "d" -> List("日"))
      val later = Units
        .kanjiByUnit(
          units,
          known.get,
          met.updated("e", List("本")),
          underWay = 4,
          kept
        )
        .toMap
      assert(later("c") == List("水", "本"), later("d") == List("日"))
    }
    test("each unit's kanji can be met in a word of the units so far") {
      (dictionary, kanjiBook) match {
        case (Some(words), Some(book)) =>
          val learner = LearnerStore(
            Database.open(
              Files.createTempDirectory("hanamaru-units").resolve("learner.db")
            )
          )
          val units = Units(
            Curriculum.points,
            () => Some(words),
            learner,
            () => Some(factsIn(book))
          )
          // as the kanji practice takes them: written with it as usually
          // written, not a word usually in kana
          val stuck = Curriculum.points.indices.flatMap { index =>
            val soFar = Curriculum.points
              .take(index + 1)
              .flatMap(units.wordsOf)
              .filterNot(_.usuallyKana)
            units
              .kanjiOf(Curriculum.points(index))
              .getOrElse(Nil)
              .filterNot(literal =>
                soFar.exists(_.writings.headOption.exists(_.contains(literal)))
              )
              .map(literal => s"${Curriculum.points(index).id}:$literal")
          }
          assert(stuck.isEmpty)
        case _ =>
          println("Units' kanji words not checked: the cache is incomplete")
      }
    }
    test("the units' words lumped in French have their meaning written") {
      dictionary.foreach { words =>
        val learner = LearnerStore(
          Database.open(
            Files.createTempDirectory("hanamaru-units").resolve("learner.db")
          )
        )
        val units =
          Units(Curriculum.points, () => Some(words), learner, noKanji)
        val all = Curriculum.points.flatMap(units.wordsOf).distinctBy(_.id)
        def comparable(gloss: String) = Normalizer
          .normalize(gloss.toLowerCase, Normalizer.Form.NFD)
          .replaceAll("\\p{M}", "")
        // JMdict's French glosses lumped in its first French sense: many,
        // sorted, the usual one not first, cut off where it is shown
        val lumped = all.filter(word =>
          WordMeanings.of(word.id).isEmpty &&
            word.meanings
              .find(_.language == "fre")
              .exists(meaning =>
                meaning.glosses.size > 3 &&
                  meaning.glosses.map(comparable) ==
                  meaning.glosses.map(comparable).sorted
              )
        )
        assert(lumped.map(_.writings.headOption).isEmpty)
        // each meaning written for a word of the units, by one of its forms
        val misnamed = WordMeanings.all.filterNot(each =>
          words
            .words(List(each.word))
            .exists(word =>
              word.writings.contains(each.form) ||
                word.readings.contains(each.form)
            )
        )
        assert(misnamed.isEmpty)
      }
    }
    test("the units teach every kanji of the first two grades") {
      (dictionary, kanjiBook) match {
        case (Some(words), Some(book)) =>
          val learner = LearnerStore(
            Database.open(
              Files.createTempDirectory("hanamaru-units").resolve("learner.db")
            )
          )
          val units = Units(
            Curriculum.points,
            () => Some(words),
            learner,
            () => Some(factsIn(book))
          )
          val taught =
            Curriculum.points.flatMap(units.kanjiOf(_).getOrElse(Nil))
          val grades = (1 to Units.kanjiGrades).flatMap(book.ofGrade)
          val missing = grades.map(_.literal).filterNot(taught.contains)
          // 汽 is written in no word worth learning (汽車, a steam train)
          assert(
            missing == List("汽"),
            taught.distinct.size == taught.size,
            Units.pulledForward.forall(taught.contains)
          )
        case _ =>
          println("Units' kanji not checked: the cache is incomplete")
      }
    }
  }
}
