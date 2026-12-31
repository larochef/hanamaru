package hanamaru.shared.writing

import hanamaru.shared.kana.{Kana, Script}

/** A character written by hand, and how far it is from a model (lower is
  * closer).
  */
final case class Recognised(character: String, distance: Double)

/** Which of `models` (characters and their strokes, in the 109-unit box) a
  * handwritten character is, whatever the character expected: the strokes and
  * the models are both brought to the same size and centre, then compared
  * stroke by stroke when they have as many strokes, and as one line, the pen's
  * moves between strokes included, so that two strokes written as one still
  * compare. Where and how large the character is drawn tells a small kana (ゃ)
  * from its large one (や).
  */
final class CharacterRecognizer(
    models: List[(String, List[List[Point]])],
    weights: CharacterRecognizer.Weights = CharacterRecognizer.Weights(),
    marked: Map[String, (String, Int)] = Map.empty
) {
  import CharacterRecognizer.*

  private val prepared = models
    .filter((_, strokes) => strokes.nonEmpty)
    .map((character, strokes) => character -> Shape(strokes))
  private val shapes = prepared.toMap

  /** The most strokes of a model: a drawing with as many is none being written
    * on any more.
    */
  val mostStrokes: Int = prepared.map(_._2.count).maxOption.getOrElse(0)

  // A character with marks (が, a dakuten's strokes last) is also compared as
  // its base and marks apart: the base against the base's model, the marks
  // only as marks, short and towards the base's upper right, wherever exactly
  // they are, as hands put them (で's dakuten above its corner).
  private def asMarked(
      strokes: List[List[Point]],
      character: String
  ): Option[Double] =
    marked.get(character).flatMap { (base, count) =>
      shapes
        .get(base)
        .filter(_ => strokes.size > count)
        .map { model =>
          val baseStrokes = strokes.dropRight(count)
          distance(Shape(baseStrokes), model, weights) +
            marksDistance(baseStrokes, strokes.takeRight(count))
        }
    }

  /** The models, closest first. */
  def ranked(drawn: List[List[Point]]): List[Recognised] = {
    val strokes = drawn.filter(_.nonEmpty)
    if (strokes.isEmpty) {
      Nil
    } else {
      val shape = Shape(strokes)
      prepared
        .map { (character, model) =>
          val whole = distance(shape, model, weights)
          Recognised(
            character,
            asMarked(strokes, character).fold(whole)(_.min(whole))
          )
        }
        .sortBy(_.distance)
    }
  }

  /** Whether a drawing is the first part of a kanji of more strokes, drawn
    * where that part stands in it rather than where it stands alone, by
    * [[partApart]] at least: 言 written on the left of the box is 語 begun, 夕 at
    * its top 名 begun. Strokes alike placed alike (木 is also 本 begun) are not
    * told: taken, they are erased and written on.
    */
  private def partOfLonger(drawn: Shape, alone: Shape): Boolean =
    shapes.valuesIterator.exists { longer =>
      longer.count > drawn.count && {
        val part = Shape(longer.strokes.take(drawn.count))
        distance(drawn, part, weights) <= finishedWithin &&
        drawn.awayFrom(part) + partApart < drawn.awayFrom(alone)
      }
    }

  /** The kanji a drawing is, once it looks written to its end: the closest
    * model, with as many strokes, very close to it ([[finishedWithin]]), and
    * centred where it is ([[offCentre]]). A kanji half written is often close
    * to another one, of fewer strokes; and a part drawn (言, on the left of 語)
    * is the kanji it is, only not where it would stand alone: neither is taken
    * while the learner writes on.
    */
  def finished(drawn: List[List[Point]]): Option[Recognised] = {
    val strokes = drawn.filter(_.nonEmpty)
    ranked(strokes).headOption.filter(best =>
      shapes.get(best.character).exists { model =>
        val shape = Shape(strokes)
        model.count == strokes.size && best.distance <= finishedWithin &&
        math.hypot(
          shape.centre.x - model.centre.x,
          shape.centre.y - model.centre.y
        ) <= offCentre && !partOfLonger(shape, model)
      }
    )
  }
}

object CharacterRecognizer {

  /** The kana a learner writes: those taught, and ー. */
  val kana: String = (Kana.all.map(_.character) :+ "ー").mkString

  /** How many of the closest kana the one expected must be among: the
    * recogniser takes one kana for another close to it at times.
    */
  private val closest = 3

  /** The kana a drawing looks like (of `candidates`, closest first), when not
    * like the one expected; none when it does, be it as its large or small one,
    * which the recogniser tells apart poorly (the strokes' places say it), or
    * when the one expected is none it knows.
    */
  def looksLike(candidates: List[String], expected: String): List[String] = {
    val either = Set(expected, Kana.smallOrLarge(expected))
    val found = candidates.take(closest)
    if (!either.exists(kana.contains(_)) || found.exists(either)) Nil
    else found
  }

  /** A recogniser of the kana of `script` (ー with katakana), among `strokes`.
    */
  def ofKana(
      strokes: List[CharacterStrokes],
      script: Script
  ): CharacterRecognizer =
    CharacterRecognizer(
      strokes
        .filter(character =>
          if (character.character == "ー") script == Script.Katakana
          else Kana.find(character.character).exists(_.script == script)
        )
        .map(character =>
          character.character -> character.strokes
            .map(stroke => SvgPath.points(stroke.path))
        ),
      marked = kana.toList
        .map(_.toString)
        .flatMap(character => Kana.marksOf(character).map(character -> _))
        .toMap
    )

  /** How close the closest model must be for a drawing to be a character at
    * all: the distance does not tell a right recognition from a wrong one (both
    * are mostly between 0.1 and 0.2 on kana written from memory), but a
    * scribble is far from any.
    */
  val recognisedWithin: Double = 0.3

  /** How close a kanji must be to its model to be taken as written to its end
    * ([[CharacterRecognizer.finished]]): of the kanji the learner wrote right
    * from memory, 99 in 100 are within it of theirs; written half, one in 800
    * is within it of another of five, as in a sentence (one in 70 when 0.3 and
    * fewer strokes were enough).
    */
  val finishedWithin: Double = 0.22

  /** How far, in the box's units, a kanji's centre may be from its model's to
    * be taken as written to its end: within 13 for 99 in 100 written right from
    * memory, while a left part as the learner writes it (言 in 語 and 話, 日 in 明
    * and 時, 女 in 姉) is 19 to 33 away.
    */
  val offCentre: Double = 20

  /** How much nearer, in the box's units (the four edges together), a drawing
    * must stand to where it is the part of a longer kanji than to where it
    * stands alone to be left to be written on: among the 134 kanji the learner
    * writes, a half-written kanji was taken for another 186 times in 4181
    * strokes, 60 now, while 24 more of 789 whole ones wait to be taken (most 十,
    * 一, 日: as they begin 本, 三, 明); with 0, 24 and 87.
    */
  val partApart: Double = 15

  private val strokeSamples = 16
  private val lineSamples = 48

  /** How much each difference counts: the strokes compared one by one, against
    * the line they make (`byStroke`, the rest); a stroke more or fewer than the
    * model's (a one-line て is close to こ's two strokes joined, で to ご); the
    * character drawn larger or smaller, or elsewhere; and how far along a line
    * a point may be matched to one of the model's (`warp`, a share of the
    * line): a part drawn longer than the model's, ん's descent and a small hump,
    * is not another kana (し); and how differently the strokes share the line's
    * length (`shares`): い's left stroke is its longer, り's its right one. Tuned
    * on characters written from memory, and in the pad.
    */
  final case class Weights(
      byStroke: Double = 0.85,
      strokeCount: Double = 0.15,
      size: Double = 0.2,
      place: Double = 0.15,
      direction: Double = 0.2,
      byLength: Double = 0.5,
      warp: Double = 0.1,
      shares: Double = 0.2
  )

  // A character's strokes brought to a size of 1 around its centre: each
  // resampled, and all as one line; with its size and centre in the box.
  final private class Shape(val strokes: List[List[Point]]) {
    private val points = strokes.flatten
    val (left, right) = (points.map(_.x).min, points.map(_.x).max)
    val (top, bottom) = (points.map(_.y).min, points.map(_.y).max)
    val size: Double = (right - left).max(bottom - top).max(1)
    val centre: Point = Point((left + right) / 2, (top + bottom) / 2)

    // how far its edges are from another's, in the box's units
    def awayFrom(other: Shape): Double =
      (left - other.left).abs + (right - other.right).abs +
        (top - other.top).abs + (bottom - other.bottom).abs

    private def scaled(stroke: List[Point]) = stroke.map(point =>
      Point((point.x - centre.x) / size, (point.y - centre.y) / size)
    )

    val count: Int = strokes.size
    val each: List[Vector[Point]] =
      strokes.map(stroke =>
        StrokeMatcher.resampled(scaled(stroke), strokeSamples)
      )
    val line: Vector[Point] =
      StrokeMatcher.resampled(scaled(strokes.flatten), lineSamples)
    val lengths: List[Double] =
      strokes.map(stroke => StrokeMatcher.length(scaled(stroke)))
    val shares: List[Double] = lengths.map(_ / lengths.sum.max(0.01))
  }

  private def distance(drawn: Shape, model: Shape, weights: Weights): Double = {
    val asOneLine = along(drawn.line, model.line, weights)
    val byStroke =
      if (drawn.count == model.count)
        drawn.each
          .zip(model.each)
          .zip(model.lengths.map(math.pow(_, weights.byLength)))
          .map { case ((stroke, target), weight) =>
            weight * (along(stroke, target, weights) +
              weights.direction * turnDistance(stroke, target))
              .min(
                (along(stroke.reverse, target, weights) +
                  weights.direction * turnDistance(stroke.reverse, target)) *
                  1.2
              )
          }
          .sum / model.lengths.map(math.pow(_, weights.byLength)).sum
      else asOneLine + weights.strokeCount * (drawn.count - model.count).abs
    val size = math.log(drawn.size / model.size).abs
    val place = math.hypot(
      drawn.centre.x - model.centre.x,
      drawn.centre.y - model.centre.y
    ) / CharacterStrokes.boxSize
    // how the strokes share the length: い's left one longer, り's right one
    val shares =
      if (drawn.count == model.count)
        drawn.shares.zip(model.shares).map((a, b) => (a - b).abs).sum
      else 0
    weights.byStroke * byStroke + (1 - weights.byStroke) * asOneLine +
      weights.size * size + weights.place * place +
      weights.shares * shares
  }

  // how far the lines' directions differ along them, from 0 (alike) to 1
  // (opposite): a sharp corner (て) against a steady curve (つ)
  private def turnDistance(a: Vector[Point], b: Vector[Point]): Double = {
    def directions(line: Vector[Point]) = line
      .zip(line.drop(1))
      .map((p, q) => math.atan2(q.y - p.y, q.x - p.x))
    directions(a)
      .zip(directions(b))
      .map { (x, y) =>
        val turn = (x - y).abs % (2 * math.Pi)
        turn.min(2 * math.Pi - turn) / math.Pi
      }
      .sum / (a.size - 1)
  }

  // how far drawn strokes are from being marks on a base: each short, beside
  // the base's upper right rather than its lower left
  private def marksDistance(
      base: List[List[Point]],
      marks: List[List[Point]]
  ): Double = {
    val points = base.flatten
    val (left, right) = (points.map(_.x).min, points.map(_.x).max)
    val (top, bottom) = (points.map(_.y).min, points.map(_.y).max)
    val size = (right - left).max(bottom - top).max(1)
    marks.map { mark =>
      val x = mark.map(_.x).sum / mark.size
      val y = mark.map(_.y).sum / mark.size
      val tooLong = (StrokeMatcher.length(mark) / size - 0.4).max(0)
      val tooLeft = ((left + right) / 2 - x).max(0) / size
      val tooLow = (y - (top + bottom) / 2).max(0) / size
      tooLong + tooLeft + tooLow
    }.sum / marks.size
  }

  // how far two lines are, point by point; with `warp`, each point matched to
  // one a little further on or back on the other line (dynamic time warping,
  // within that share of the line): a part drawn longer than the model's
  private def along(
      a: Vector[Point],
      b: Vector[Point],
      weights: Weights
  ): Double =
    if (weights.warp <= 0) meanDistance(a, b)
    else {
      val band = (weights.warp * a.size).ceil.toInt.max(1)
      val far = Double.MaxValue / 4
      val cost = Array.fill(a.size + 1, b.size + 1)(far)
      val steps = Array.fill(a.size + 1, b.size + 1)(0)
      cost(0)(0) = 0
      for {
        i <- 1 to a.size
        j <- (i - band).max(1) to (i + band).min(b.size)
      } {
        val here = math.hypot(a(i - 1).x - b(j - 1).x, a(i - 1).y - b(j - 1).y)
        val (before, count) = List(
          (cost(i - 1)(j - 1), steps(i - 1)(j - 1)),
          (cost(i - 1)(j), steps(i - 1)(j)),
          (cost(i)(j - 1), steps(i)(j - 1))
        ).minBy(_._1)
        cost(i)(j) = before + here
        steps(i)(j) = count + 1
      }
      cost(a.size)(b.size) / steps(a.size)(b.size).max(1)
    }

  private def meanDistance(a: Vector[Point], b: Vector[Point]): Double =
    a.zip(b).map((p, q) => math.hypot(p.x - q.x, p.y - q.y)).sum / a.size
}
