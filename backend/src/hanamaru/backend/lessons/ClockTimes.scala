package hanamaru.backend.lessons

import hanamaru.shared.lessons.*
import hanamaru.shared.text.{KanjiShown, SentencePart}

import scala.util.Random

/** Times read aloud: a time written in figures (7時15分, 3時半), drawn at random,
  * its reading written in kana, in the lesson on telling the time.
  */
object ClockTimes {

  /** The point whose lesson asks them. */
  val point = "time"

  /** A time: its hour (1 to 12), its minutes, and whether half past is said
    * with 半 rather than 30分.
    */
  final case class Time(hour: Int, minutes: Int, half: Boolean)

  /** `count` times, all different, drawn at random: some on the hour, some at
    * half past, most at any minute.
    */
  def drawn(count: Int, random: Random = Random): List[Time] =
    LazyList
      .continually {
        val hour = 1 + random.nextInt(12)
        random.nextInt(4) match {
          case 0 => Time(hour, 0, half = false)
          case 1 => Time(hour, 30, half = random.nextBoolean())
          case _ => Time(hour, 1 + random.nextInt(59), half = false)
        }
      }
      .distinct
      .take(count)
      .toList

  /** The exercise reading a time: written in figures, its reading in kana
    * expected, じっぷん, しちふん and はちふん also right.
    */
  def exercise(time: Time): LessonExercise = {
    val hour = SentencePart(
      hourRead(time.hour) + (if (time.half) "はん" else ""),
      marked = false,
      spaceBefore = false,
      written = Some(s"${time.hour}時" + (if (time.half) "半" else "")),
      shownAs = KanjiShown.Kanji
    )
    val minutes = Option.when(time.minutes > 0 && !time.half)(
      SentencePart(
        minutesRead(time.minutes).head,
        marked = false,
        spaceBefore = true,
        written = Some(s"${time.minutes}分"),
        shownAs = KanjiShown.Kanji
      )
    )
    val parts = hour :: minutes.toList
    LessonExercise(
      point,
      ExerciseKind.Reading,
      parts,
      parts.flatMap(_.written).mkString,
      if (time.minutes == 0) s"${time.hour} h"
      else if (time.half) s"${time.hour} h et demie"
      else f"${time.hour} h ${time.minutes}%02d",
      Nil,
      parts.map(_.text).mkString,
      alsoRight = minutes.toList.flatMap(_ =>
        minutesRead(time.minutes).tail.map(hour.text + _)
      )
    )
  }

  /** An hour's reading: よじ, しちじ and くじ as they are said. */
  def hourRead(hour: Int): String =
    (hour match {
      case 4     => "よ"
      case 7     => "しち"
      case 9     => "く"
      case 10    => "じゅう"
      case 11    => "じゅういち"
      case 12    => "じゅうに"
      case other => digits(other)
    }) + "じ"

  /** The readings of a number of minutes, from 1 to 59, the one taught first:
    * ふん after 2, 5, 7 and 9, ぷん after the others, the last figure deciding.
    */
  def minutesRead(minutes: Int): List[String] = {
    val tens = minutes / 10
    val units = minutes % 10
    val before =
      if (units == 0) (if (tens == 1) "" else digits(tens))
      else if (tens == 0) ""
      else if (tens == 1) "じゅう"
      else digits(tens) + "じゅう"
    val after = units match {
      case 0 => List("じゅっぷん", "じっぷん")
      case 1 => List("いっぷん")
      case 2 => List("にふん")
      case 3 => List("さんぷん")
      case 4 => List("よんぷん")
      case 5 => List("ごふん")
      case 6 => List("ろっぷん")
      case 7 => List("ななふん", "しちふん")
      case 8 => List("はっぷん", "はちふん")
      case _ => List("きゅうふん")
    }
    after.map(before + _)
  }

  private def digits(figure: Int): String = figure match {
    case 1 => "いち"
    case 2 => "に"
    case 3 => "さん"
    case 4 => "よん"
    case 5 => "ご"
    case 6 => "ろく"
    case 7 => "なな"
    case 8 => "はち"
    case _ => "きゅう"
  }
}
