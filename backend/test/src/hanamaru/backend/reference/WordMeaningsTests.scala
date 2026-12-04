package hanamaru.backend.reference

import utest.*

object WordMeaningsTests extends TestSuite {
  val tests: Tests = Tests {
    test("the meanings read, one a word") {
      val all = WordMeanings.all
      assert(all.nonEmpty)
      assert(all.map(_.word).distinct.size == all.size)
      assert(
        all.forall(each =>
          each.form.nonEmpty && each.meanings.nonEmpty &&
            each.meanings.forall(_.nonEmpty)
        )
      )
      assert(WordMeanings.of(1338850L).contains(List("sortie")))
    }
  }
}
