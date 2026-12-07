package hanamaru.shared.answers

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import sttp.tapir.Schema

/** How an answer went, as every exercise says it. */
enum Judgement {
  case Right, Nearly, Wrong
}

/** What a piece of an answer is against the other side of its comparison: the
  * same; another (what was sent, wrong, or what was expected in its place);
  * another but nearly (a small kana written large, a long vowel); nothing where
  * the other side has something (`Missing`, its text empty); something the
  * other side has not (`Extra`).
  */
enum Mark {
  case Same, Differs, Nearly, Missing, Extra
}

/** A character (a word, in French) of an answer as compared. */
final case class Compared(text: String, mark: Mark)

/** What was sent and what was expected, aligned piece by piece: both lists are
  * as long, the n-th of each facing the other.
  */
final case class Comparison(sent: List[Compared], expected: List[Compared])

/** A text the server says to the learner, in each language the page speaks: the
  * page shows the one chosen.
  */
final case class Said(english: String, french: String)

/** A difference in an answer, said in a line: wrong, or only nearly. */
final case class Fault(judgement: Judgement, said: Said)

/** An answer judged, as shown once given: the judgement, what is wrong in a
  * line (`summary`), whether the tutor judged it, what was sent against what
  * was expected, the differences, and the tutor's comment.
  */
final case class AnswerReview(
    judgement: Judgement,
    summary: Option[Said],
    byTutor: Boolean,
    comparison: Option[Comparison],
    faults: List[Fault],
    comment: Option[String]
)

object Judgement {
  given Schema[Judgement] = Schema.derived
}

object Mark {
  given Schema[Mark] = Schema.derived
}

object Compared {
  given Schema[Compared] = Schema.derived
}

object Comparison {
  given Schema[Comparison] = Schema.derived
}

object Said {
  given Schema[Said] = Schema.derived
}

object Fault {
  given Schema[Fault] = Schema.derived
}

object AnswerReview {
  given JsonValueCodec[AnswerReview] = JsonCodecMaker.make
  given Schema[AnswerReview] = Schema.derived
}
