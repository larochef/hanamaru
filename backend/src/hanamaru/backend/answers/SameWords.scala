package hanamaru.backend.answers

import hanamaru.shared.answers.Said

/** Words that are one word said two ways, each right where the other is asked,
  * with no difference shown: いい and よい (いい said, よい rather written; their other
  * forms are all from よ). Two entries in JMdict, one word to the learner.
  */
object SameWords {

  /** Each group, in hiragana. */
  val all: List[List[String]] = List(List("いい", "よい"))

  /** The other ways of saying `form` (in hiragana), none when it has none. */
  def of(form: String): List[String] =
    all.find(_.contains(form)).toList.flatten.filterNot(_ == form)

  /** What is told of them, once one was said for the other. */
  val said: Said = Said(
    "いい and よい are the same word: いい is said, よい rather written.",
    "いい et よい sont le même mot : いい se dit, よい s'écrit plutôt."
  )
}
