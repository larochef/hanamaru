package hanamaru.backend.reference

import hanamaru.shared.text.TextPiece

import utest.*

object ReadingsTests extends TestSuite {
  private def token(surface: String, reading: String, pos: String*) =
    Token(surface, surface, reading, pos.toList)

  // the analyser, on the runs of these tests
  private val analysed = Map(
    "私は日本語を食べます" -> List(
      token("私", "わたくし", "代名詞"),
      token("は", "は", "助詞"),
      token("日本語", "にほんご", "名詞"),
      token("を", "を", "助詞"),
      token("食べ", "たべ", "動詞"),
      token("ます", "ます", "助動詞")
    ),
    "見る" -> List(token("見る", "みる", "動詞"))
  )

  private def read(text: String) =
    Readings.of(text, run => analysed.getOrElse(run, Nil))

  val tests: Tests = Tests {
    test("the reading over the kanji alone, the French left as it is") {
      assert(
        read("Ainsi, « 私は日本語を食べます » se dit…") == List(
          TextPiece("Ainsi, « "),
          TextPiece("私", Some("わたし")),
          TextPiece("は"),
          TextPiece("日本語", Some("にほんご")),
          TextPiece("を"),
          TextPiece("食", Some("た")),
          TextPiece("べます » se dit…")
        )
      )
    }
    test("a word's kana before or after its kanji, without a reading") {
      assert(
        TextPiece.overKanji("行き", "いき") ==
          List(TextPiece("行", Some("い")), TextPiece("き"))
      )
      assert(
        TextPiece.overKanji("お茶", "おちゃ") ==
          List(TextPiece("お"), TextPiece("茶", Some("ちゃ")))
      )
      assert(
        TextPiece.overKanji("日本", "にほん") ==
          List(TextPiece("日本", Some("にほん")))
      )
    }
    test("kana without a reading") {
      assert(read("Le mot ありがとう.") == List(TextPiece("Le mot ありがとう.")))
    }
    test("a run the analyser does not give back is left as it is") {
      assert(read("見た") == List(TextPiece("見た")))
      assert(read("見る") == List(TextPiece("見", Some("み")), TextPiece("る")))
    }
  }
}
