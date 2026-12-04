package hanamaru.backend.vocabulary

import utest.*

object WordCluesTests extends TestSuite {
  val tests: Tests = Tests {
    test("the clues read, one a word") {
      val all = WordClues.all
      assert(all.nonEmpty)
      assert(all.map(_.word).distinct.size == all.size)
      assert(all.forall(each => each.form.nonEmpty && each.clue.nonEmpty))
      assert(WordClues.of(1628530L).exists(_.contains("près de moi")))
    }
  }
}
