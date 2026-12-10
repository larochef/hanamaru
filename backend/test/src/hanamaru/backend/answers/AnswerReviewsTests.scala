package hanamaru.backend.answers

import hanamaru.shared.answers.*

import utest.*

object AnswerReviewsTests extends TestSuite {

  // each side as text, a piece in brackets when it is not the same
  private def shown(side: List[Compared]): String =
    side.map {
      case Compared(text, Mark.Same)    => text
      case Compared(_, Mark.Missing)    => "[]"
      case Compared(text, Mark.Nearly)  => s"[~$text]"
      case Compared(text, Mark.Differs) => s"[$text]"
      case Compared(text, Mark.Extra)   => s"[+$text]"
    }.mkString

  // each fault, in French
  private def said(comparison: Comparison): List[(Judgement, String)] =
    AnswerReviews
      .faults(comparison)
      .map(fault => fault.judgement -> fault.said.french)

  val tests: Tests = Tests {
    test("a word written with kanji faces the kana it reads, as a whole") {
      import AnswerReviews.Read
      val sent = Read("明日", "あした") :: Read.each("へ") ++
        (Read("行", "い") :: Read.each("きます"))
      val right = AnswerReviews.read(sent, "あしたへいきます")
      val wrong = AnswerReviews.read(Read("明日", "あす") :: Read.each("へ"), "あしたへ")
      assert(
        shown(right.sent) == "明日へ行きます",
        shown(right.expected) == "あしたへいきます",
        right.sent.size == right.expected.size,
        AnswerReviews.faults(right).isEmpty,
        said(wrong) == List(Judgement.Wrong -> "明日 au lieu de あした")
      )
    }
    test("a character left out marks only its place") {
      val compared = AnswerReviews.characters("じてしゃ", "じてんしゃ")
      assert(
        compared.sent.size == compared.expected.size,
        shown(compared.sent) == "じて[]しゃ",
        shown(compared.expected) == "じて[+ん]しゃ",
        said(compared) == List(Judgement.Wrong -> "ん manque")
      )
    }
    test("a small kana written large, nearly") {
      val compared = AnswerReviews.characters("じてんしや", "じてんしゃ")
      assert(
        shown(compared.sent) == "じてんし[~や]",
        said(compared) == List(Judgement.Nearly -> "や au lieu de ゃ (en petit)"),
        AnswerReviews.faults(compared).map(_.said.english) ==
          List("や instead of ゃ (small)")
      )
    }
    test("a particle replaced, a character too many") {
      val particle = AnswerReviews.characters("犬があるく", "犬とあるく")
      val extra = AnswerReviews.characters("みまする", "みます")
      assert(
        shown(particle.sent) == "犬[が]あるく",
        shown(particle.expected) == "犬[と]あるく",
        said(extra) == List(Judgement.Wrong -> "る en trop"),
        said(AnswerReviews.characters("かき", "がき")) ==
          List(Judgement.Nearly -> "か au lieu de が (tenten ou maru)"),
        AnswerReviews.onlyDetails("ゆうかた", "ゆうがた"),
        !AnswerReviews.onlyDetails("ゆうた", "ゆうがた"),
        !AnswerReviews.onlyDetails("ゆうがた", "ゆうがた")
      )
    }
    test("French compared word by word, whatever the accents and case") {
      val compared = AnswerReviews.words(
        "Ma petite soeur se repose.",
        "Demain, ma petite sœur se reposera."
      )
      assert(
        shown(compared.sent) == "[]Mapetitesoeurse[repose.]",
        AnswerReviews.faults(compared).map(_.said.french) ==
          List("Demain, manque", "repose. au lieu de reposera.")
      )
    }
    test("the closest of the forms expected") {
      assert(
        AnswerReviews
          .closest("じてんしや", List("自転車", "じてんしゃ"))
          .contains(
            "じてんしゃ"
          )
      )
    }
  }
}
