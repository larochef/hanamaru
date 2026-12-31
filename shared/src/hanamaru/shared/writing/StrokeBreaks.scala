package hanamaru.shared.writing

/** A stroke the pen broke: the pen leaves the screen for an instant, as it
  * presses less, and comes back where it left, the hand going on the same way.
  * Taken as two strokes, it made a character of one stroke too many, all wrong
  * (す's loop, in two, read as さ).
  */
object StrokeBreaks {

  /** How long the pen may be off the screen, in milliseconds, for the stroke to
    * go on: a hand lifts it longer between two strokes.
    */
  val within: Double = 90

  /** How far, in the box's units, the pen may come back from where it left:
    * moving on as it is lifted, it lands up to 15 further, along its way.
    */
  val reach: Double = 15

  /** How near it may come back whatever its way: a stroke begun where the last
    * one ended, the other way (口's, ロ's), is further.
    */
  val near: Double = 5

  /** Whether the pen, back at `next` after `millis` off the screen, goes on
    * with the stroke `points` rather than begins another: soon enough, and
    * close to where it left, ahead of it on its way (within 45°).
    */
  def goesOn(points: List[Point], next: Point, millis: Double): Boolean =
    points.lastOption.exists { last =>
      val gap = math.hypot(next.x - last.x, next.y - last.y)
      millis <= within && (gap <= near || gap <= reach && ahead(points, next))
    }

  // the way the stroke went at its end, from a point a little before it
  private def ahead(points: List[Point], next: Point): Boolean = {
    val last = points.last
    points.reverse
      .find(point => math.hypot(last.x - point.x, last.y - point.y) >= 3)
      .exists { before =>
        val way = math.atan2(last.y - before.y, last.x - before.x)
        val towards = math.atan2(next.y - last.y, next.x - last.x)
        val turn = (way - towards).abs % (2 * math.Pi)
        turn.min(2 * math.Pi - turn) <= math.Pi / 4
      }
  }
}
