package hanamaru.backend.kanji

import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.vocabulary.WordPiece

import utest.*

object KanjiHandTests extends TestSuite {

  /** A few kanji's forms, for the tests that write words by hand. */
  val forms: String => List[String] = Map(
    "会" -> List("かい", "あ"),
    "社" -> List("しゃ", "じゃ"),
    "学" -> List("がく", "がっ"),
    "校" -> List("こう"),
    "先" -> List("せん", "さき"),
    "生" -> List("せい", "い"),
    "日" -> List("にち", "じつ", "ひ", "び", "か"),
    "本" -> List("ほん", "もと"),
    "今" -> List("こん", "いま"),
    "時" -> List("じ", "とき")
  ).withDefaultValue(Nil)

  private def word(writing: String, reading: String, usuallyKana: Boolean) =
    DictionaryWord(1, 5, List(writing), List(reading), usuallyKana, Nil)

  val tests: Tests = Tests {
    val hand = KanjiHand(forms, () => Set("会"))
    test(
      "a word as the learner writes it: their kanji kept, the others in kana"
    ) {
      assert(
        hand.asWritten("会社", "かいしゃ", Set("会")).contains("会しゃ"),
        hand.asWritten("会社", "かいしゃ", Set("会", "社")).contains("会社"),
        hand.asWritten("会う", "あう", Set("会")).contains("会う"),
        hand.asWritten("先生", "せんせい", Set("会")).isEmpty,
        hand.asWritten(word("会社", "かいしゃ", true), Set("会")).isEmpty
      )
    }
    test("a word cut in pieces: each kanji shown with its kana, to swap") {
      assert(
        hand.pieces(word("会社", "かいしゃ", false), Set("会", "社")) == List(
          WordPiece("会", Some("かい")),
          WordPiece("社", Some("しゃ"))
        ),
        // 社 not taught: in kana already, nothing to swap
        hand.pieces(word("会社", "かいしゃ", false), Set("会")) == List(
          WordPiece("会", Some("かい")),
          WordPiece("しゃ", None)
        ),
        // read as a whole: one piece
        hand.pieces(word("今日", "きょう", false), Set("今", "日")) == List(
          WordPiece("今日", Some("きょう"))
        ),
        hand.pieces(word("会社", "かいしゃ", true), Set("会")).isEmpty
      )
    }
    test("every way of writing a word: all kanji, all kana, and the mixes") {
      assert(
        hand.ways("会社", "かいしゃ") == Set("会社", "会しゃ", "かい社", "かいしゃ"),
        hand.ways("会う", "あう") == Set("会う", "あう"),
        // not laid out: only as written
        hand.ways("会社", "かきくけ") == Set("会社")
      )
    }
    test(
      "a kanji read otherwise than its readings, or a word read as a whole"
    ) {
      assert(
        // 日 read に: what 本 leaves it
        hand.asWritten("日本", "にほん", Set("日")).contains("日ほん"),
        hand.ways("日本", "にほん").contains("にほん"),
        // 々 written with the kanji it repeats
        hand.asWritten("時々", "ときどき", Set("時")).contains("時々"),
        // 今日 read as a whole: in kanji once both are written
        hand.asWritten("今日", "きょう", Set("今", "日")).contains("今日"),
        hand.asWritten("今日", "きょう", Set("今")).isEmpty
      )
    }
  }
}
