package hanamaru.backend.answers

import hanamaru.shared.answers.*
import hanamaru.shared.kana.{Kana, Romaji}

import java.text.Normalizer

/** What an answer's result shows of it, the same for every exercise: what was
  * sent aligned with what was expected, and each difference said.
  */
object AnswerReviews {

  /** What an empty answer's result says. */
  val noAnswer: Said = Said("No answer given", "Pas de réponse donnée")

  /** A short answer typed (a reading), right or not: what was typed (none, not
    * given) against what was expected, character by character, each difference
    * said when it is wrong.
    */
  def typed(
      sent: Option[String],
      expected: String,
      right: Boolean
  ): AnswerReview = {
    val answered = sent.map(_.trim).filter(_.nonEmpty)
    val comparison = characters(answered.getOrElse(""), expected)
    AnswerReview(
      if (right) Judgement.Right else Judgement.Wrong,
      Option.when(answered.isEmpty && !right)(noAnswer),
      byTutor = false,
      Some(comparison),
      if (right || answered.isEmpty) Nil else faults(comparison),
      None
    )
  }

  /** An answer known only as right or not, what was answered not kept. */
  def judgedOnly(right: Boolean): AnswerReview =
    AnswerReview(
      if (right) Judgement.Right else Judgement.Wrong,
      None,
      byTutor = false,
      None,
      Nil,
      None
    )

  /** `sent` and `expected` aligned character by character, by the fewest
    * changes from one to the other: compared index by index, a character left
    * out would mark every one after it.
    */
  def characters(sent: String, expected: String): Comparison =
    aligned(codePoints(sent), codePoints(expected), identity, nearly)

  /** A piece of an answer as written (a word written with kanji, else a
    * character), with the kana it reads.
    */
  final case class Read(written: String, kana: String)

  object Read {

    /** Each character of `text`, read as itself. */
    def each(text: String): List[Read] =
      codePoints(text).map(character => Read(character, character))
  }

  /** `sent`, read in kana, aligned with `expected` character by character
    * ([[characters]]); each word written with kanji then put back facing the
    * kana it was aligned with, marked as the worst of them.
    */
  def read(sent: List[Read], expected: String): Comparison = {
    val compared = characters(sent.map(_.kana).mkString, expected)
    val pairs = compared.sent.zip(compared.expected)
    // the piece each kana sent comes from
    val from = sent.zipWithIndex.flatMap((piece, index) =>
      codePoints(piece.kana).map(_ => index)
    )
    val sentFrom = pairs
      .foldLeft((List.empty[Option[Int]], 0)) { case ((done, next), pair) =>
        if (pair._1.mark == Mark.Missing) (done :+ None, next)
        else (done :+ Some(from(next)), next + 1)
      }
      ._1
    // a kana missing within a word belongs to it
    val owners = sentFrom.indices.map(index =>
      sentFrom(index).orElse {
        val before = sentFrom.take(index).flatten.lastOption
        val after = sentFrom.drop(index + 1).flatten.headOption
        before.filter(after.contains)
      }
    )
    val groups = pairs
      .zip(owners)
      .foldLeft(List.empty[List[((Compared, Compared), Option[Int])]]) {
        (done, each) =>
          done match {
            case last :: rest if each._2.nonEmpty && last.head._2 == each._2 =>
              (last :+ each) :: rest
            case _ => List(each) :: done
          }
      }
      .reverse
    val merged = groups.map { group =>
      val piece = group.head._2.map(sent)
      piece.filter(each => each.written != each.kana) match {
        case Some(word) =>
          val marks = group.map(_._1._1.mark)
          val mark =
            if (marks.forall(_ == Mark.Same)) Mark.Same
            else if (marks.forall(Set(Mark.Same, Mark.Nearly))) Mark.Nearly
            else Mark.Differs
          (
            Compared(word.written, mark),
            Compared(group.map(_._1._2.text).mkString, mark)
          )
        case None => group.head._1
      }
    }
    Comparison(merged.map(_._1), merged.map(_._2))
  }

  /** `sent` and `expected` aligned word by word, whatever the case, accents and
    * punctuation: a French sentence or meaning.
    */
  def words(sent: String, expected: String): Comparison =
    aligned(
      sent.split("\\s+").toList.filter(_.nonEmpty),
      expected.split("\\s+").toList.filter(_.nonEmpty),
      plain,
      (_, _) => false
    )

  /** Of `candidates`, the one `sent` is closest to, as its expected answer. */
  def closest(sent: String, candidates: List[String]): Option[String] =
    candidates.distinct.minByOption(candidate =>
      distance(codePoints(sent), codePoints(candidate))
    )

  /** Each difference of a comparison, in a line: the pieces sent in a row that
    * differ, and what was expected in their place.
    */
  def faults(comparison: Comparison): List[Fault] =
    comparison.sent
      .zip(comparison.expected)
      .zipWithIndex
      .filter((pair, _) => pair._1.mark != Mark.Same)
      .foldLeft(List.empty[List[((Compared, Compared), Int)]]) { (runs, each) =>
        runs match {
          case last :: rest if last.last._2 + 1 == each._2 =>
            (last :+ each) :: rest
          case _ => List(each) :: runs
        }
      }
      .reverse
      .map(run => fault(run.map(_._1)))

  private def fault(run: List[(Compared, Compared)]): Fault = {
    val sent = run.map(_._1.text).mkString
    val expected = run.map(_._2.text).mkString
    val judgement =
      if (run.forall(_._1.mark == Mark.Nearly)) Judgement.Nearly
      else Judgement.Wrong
    val said =
      if (sent.isEmpty) Said(s"$expected missing", s"$expected manque")
      else if (expected.isEmpty) Said(s"$sent too many", s"$sent en trop")
      else {
        val reason = why(sent, expected)
        Said(
          s"$sent instead of $expected" +
            reason.fold("")(each => s" (${each.english})"),
          s"$sent au lieu de $expected" +
            reason.fold("")(each => s" (${each.french})")
        )
      }
    Fault(judgement, said)
  }

  // what tells two characters apart, when it is only a detail
  private def why(sent: String, expected: String): Option[Said] =
    if (Kana.smallOrLarge(sent) == expected) {
      Some(
        if (Kana.isSmall(expected)) Said("small", "en petit")
        else Said("large", "en grand")
      )
    } else if (base(sent) == base(expected)) {
      Some(Said("tenten or maru", "tenten ou maru"))
    } else if (
      Romaji.asHiragana(sent) == Romaji.asHiragana(expected) && sent != expected
    ) {
      Some(Said("in the other script", "dans l'autre écriture"))
    } else None

  /** Whether `sent` differs from `expected` by details alone (a kana's size,
    * its marks, its script), at least one.
    */
  def onlyDetails(sent: String, expected: String): Boolean = {
    val found = faults(characters(sent, expected))
    found.nonEmpty && found.forall(_.judgement == Judgement.Nearly)
  }

  /** Whether two characters differ only by a detail: their size, their marks,
    * or their script.
    */
  def nearly(sent: String, expected: String): Boolean =
    sent != expected && why(sent, expected).isDefined

  private def base(character: String): String =
    Kana.smallOrLarge(character) match {
      case large if Kana.isSmall(character) =>
        Kana.marksOf(large).fold(large)(_._1)
      case _ => Kana.marksOf(character).fold(character)(_._1)
    }

  private def codePoints(text: String): List[String] =
    text.codePoints().toArray.toList.map(Character.toString)

  // a word as compared: lower case, without accents nor punctuation, œ as oe
  private def plain(word: String): String =
    Normalizer
      .normalize(
        word.toLowerCase.replace("œ", "oe").replace("æ", "ae"),
        Normalizer.Form.NFD
      )
      .filter(Character.isLetterOrDigit)

  // what each step costs: the same nothing, nearly the same less than another
  private val same = 0
  private val near = 1
  private val other = 3
  private val gap = 2

  private def distance(sent: List[String], expected: List[String]): Int =
    table(sent, expected, identity, nearly)(sent.size)(expected.size)

  private def table(
      sent: List[String],
      expected: List[String],
      key: String => String,
      isNear: (String, String) => Boolean
  ): Array[Array[Int]] = {
    val a = sent.toArray
    val b = expected.toArray
    val costs = Array.ofDim[Int](a.length + 1, b.length + 1)
    for (i <- 0 to a.length) { costs(i)(0) = i * gap }
    for (j <- 0 to b.length) { costs(0)(j) = j * gap }
    for {
      i <- 1 to a.length
      j <- 1 to b.length
    } {
      costs(i)(j) = List(
        costs(i - 1)(j - 1) + step(a(i - 1), b(j - 1), key, isNear),
        costs(i - 1)(j) + gap,
        costs(i)(j - 1) + gap
      ).min
    }
    costs
  }

  private def step(
      sent: String,
      expected: String,
      key: String => String,
      isNear: (String, String) => Boolean
  ): Int =
    if (key(sent) == key(expected)) same
    else if (isNear(sent, expected)) near
    else other

  private def aligned(
      sent: List[String],
      expected: List[String],
      key: String => String,
      isNear: (String, String) => Boolean
  ): Comparison = {
    val a = sent.toArray
    val b = expected.toArray
    val costs = table(sent, expected, key, isNear)
    // walked back from the end, the cheapest step each time
    def back(i: Int, j: Int, done: List[(Compared, Compared)]): List[
      (Compared, Compared)
    ] =
      if (i == 0 && j == 0) done
      else if (
        i > 0 && j > 0 &&
        costs(i)(j) == costs(i - 1)(j - 1) + step(
          a(i - 1),
          b(j - 1),
          key,
          isNear
        )
      ) {
        val mark = step(a(i - 1), b(j - 1), key, isNear) match {
          case `same` => Mark.Same
          case `near` => Mark.Nearly
          case _      => Mark.Differs
        }
        back(
          i - 1,
          j - 1,
          (Compared(a(i - 1), mark), Compared(b(j - 1), mark)) :: done
        )
      } else if (i > 0 && costs(i)(j) == costs(i - 1)(j) + gap) {
        back(
          i - 1,
          j,
          (Compared(a(i - 1), Mark.Extra), Compared("", Mark.Missing)) :: done
        )
      } else {
        back(
          i,
          j - 1,
          (Compared("", Mark.Missing), Compared(b(j - 1), Mark.Extra)) :: done
        )
      }
    val pairs = back(a.length, b.length, Nil)
    Comparison(pairs.map(_._1), pairs.map(_._2))
  }
}
