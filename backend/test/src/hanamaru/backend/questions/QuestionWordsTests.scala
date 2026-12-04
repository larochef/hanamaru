package hanamaru.backend.questions

import hanamaru.backend.questions.QuestionWords.Said
import hanamaru.shared.dictionary.DictionaryWord

import utest.*

object QuestionWordsTests extends TestSuite {
  private def word(written: String, reading: String) =
    DictionaryWord(0, 5, List(written), List(reading), false, Nil)

  private val programme =
    List(word("夕方", "ゆうがた"), word("晩", "ばん"), word("学校", "がっこう"))

  val tests: Tests = Tests {
    test("the words in romaji and in Japanese, in kana") {
      val said = QuestionWords.of("Quelle différence entre yuugaku et 晩 ?")
      // French words that do not read as kana are left out
      assert(said == List(Said("yuugaku", "ゆうがく"), Said("晩", "晩")))
    }
    test("a word one kana off one of the programme's") {
      assert(
        QuestionWords.close("ゆうがく", programme).map(_.readings) ==
          List(List("ゆうがた"))
      )
      // the word itself, or too short for a slip to tell: none
      assert(QuestionWords.close("ゆうがた", programme).isEmpty)
      assert(QuestionWords.close("ぱん", programme).isEmpty)
    }
  }
}
