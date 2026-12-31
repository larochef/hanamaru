package hanamaru.shared.lessons

import hanamaru.shared.text.SentencePart

import sttp.tapir.Schema

/** A town's map, for a way to tell or to follow: its corners on a grid
  * (`columns` by `rows`, numbered row by row from the top left), the streets
  * between two corners next to each other, some of them bridges over the river
  * (between the column `river` and the next), the corners with traffic lights,
  * the places, each at a corner, and where the learner stands, at the `start`
  * corner, facing `heading`; the place to go to, when it is given
  * (`destination`, a place's corner), and the way that leads there (`route`,
  * its corners in order), shown once the answer is given.
  */
final case class RouteMap(
    columns: Int,
    rows: Int,
    streets: List[RouteStreet],
    lights: List[Int],
    river: Option[Int],
    places: List[RoutePlace],
    start: Int,
    heading: Heading,
    destination: Option[Int],
    route: List[Int]
) {

  /** A corner's column and row. */
  def at(corner: Int): (Int, Int) = (corner % columns, corner / columns)
}

/** A street between two corners next to each other; a bridge, over the river.
  */
final case class RouteStreet(from: Int, to: Int, bridge: Boolean)

/** A place of the map: its word, as written, laid out as the learner reads it
  * (`parts`), the corner it stands at, and in which of the corner's blocks it
  * is drawn (`quadrant`: 0 above left, 1 above right, 2 below left, 3 below
  * right), no other place drawn in it.
  */
final case class RoutePlace(
    word: String,
    parts: List[SentencePart],
    corner: Int,
    quadrant: Int
)

/** Which way one faces on a map: north is up. */
enum Heading {
  case North, East, South, West

  /** The way one faces after turning right (`right`), or left. */
  def turned(right: Boolean): Heading =
    Heading.fromOrdinal((ordinal + (if (right) 1 else 3)) % 4)
}

object RouteMap {
  given Schema[RouteMap] = Schema.derived
}

object RouteStreet {
  given Schema[RouteStreet] = Schema.derived
}

object RoutePlace {
  given Schema[RoutePlace] = Schema.derived
}

object Heading {
  given Schema[Heading] = Schema.derived
}
