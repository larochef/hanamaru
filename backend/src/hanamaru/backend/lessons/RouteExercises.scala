package hanamaru.backend.lessons

import hanamaru.backend.lessons.RouteMaps.{Place, Step}
import hanamaru.shared.lessons.*
import hanamaru.shared.text.SentencePart

import scala.util.Random

/** The exercises on maps of the lesson on the way ([[RouteMaps]]), each on a
  * map of its own: ways told in Japanese, followed to the place they lead to;
  * and ways from a place to another, told. `learned`, the points up to the
  * lesson's, whose words name the places; `laidOut`, a Japanese text laid out
  * as the learner reads it; `kanjiWritten`, the kanji the learner writes, a way
  * told written with them.
  */
final class RouteExercises(
    learned: List[CurriculumPoint],
    laidOut: String => List[SentencePart],
    kanjiWritten: List[String] = Nil,
    random: Random = Random
) {
  private val available = {
    val words = learned.flatMap(_.wordForms).toSet
    RouteMaps.places.filter(place => words(place.word))
  }

  /** A few ways to follow, then a few to tell. */
  def drawn(): List[LessonExercise] =
    List.fill(RouteExercises.followed)(followed()).flatten ++
      List.fill(RouteExercises.told)(told()).flatten

  // a map, its places laid out
  private def map(): RouteMaps.Drawn = {
    val drawn = RouteMaps.drawn(available, random)
    drawn.copy(map =
      drawn.map.copy(places =
        drawn.map.places.map(place => place.copy(parts = laidOut(place.word)))
      )
    )
  }

  // a way of a few steps, to a place: the place chosen among those of the map
  private def followed(): Option[LessonExercise] =
    LazyList
      .continually(map())
      .take(RouteExercises.tries)
      .flatMap { drawn =>
        val map = drawn.map
        val ways = RouteMaps
          .ways(map, drawn.places.tail, RouteExercises.steps)
          .filter((way, end) =>
            way.count(_ != Step.Straight) >= 2 && end != map.start &&
              map.places.exists(_.corner == end)
          )
        Option.when(ways.nonEmpty) {
          val (way, end) = ways(random.nextInt(ways.size))
          val japanese = RouteMaps.japanese(way)
          val to = map.places.find(_.corner == end).get.word
          LessonExercise(
            RouteMaps.point,
            ExerciseKind.RouteFollowed,
            laidOut(japanese),
            japanese,
            RouteMaps.french(way),
            map.places.map(_.word).filterNot(_ == map.places.head.word),
            to,
            map = Some(map.copy(route = RouteMaps.walked(map, way).corners))
          )
        }
      }
      .headOption

  // a place to go to, from the start, a few steps away: the way told
  private def told(): Option[LessonExercise] =
    LazyList
      .continually(map())
      .take(RouteExercises.tries)
      .flatMap { drawn =>
        val map = drawn.map
        val from = drawn.places.head
        random
          .shuffle(drawn.places.tail)
          .flatMap(to =>
            RouteMaps
              .shortest(map, drawn.places.tail, to)
              .filter(_.count(_ != Step.Straight) >= 2)
              .map(to -> _)
          )
          .headOption
          .map { (to, way) =>
            val destination = map.places.find(_.word == to.word).get.corner
            val japanese = s"${from.word}から${to.word}まで"
            LessonExercise(
              RouteMaps.point,
              ExerciseKind.RouteTold,
              laidOut(japanese),
              japanese,
              RouteExercises.toldFrench(from, to),
              Nil,
              RouteMaps.japanese(way),
              kanjiWritten = kanjiWritten,
              map = Some(
                map.copy(
                  destination = Some(destination),
                  route = RouteMaps.walked(map, way).corners
                )
              )
            )
          }
      }
      .headOption
}

object RouteExercises {

  /** How a way to tell is asked, in French: from a place to another. */
  def toldFrench(from: Place, to: Place): String =
    s"Comment aller ${RouteMaps.fromPlace(from)} ${RouteMaps.toPlace(to)} ?"

  private val followed = 2
  private val told = 2
  // the steps of a way followed at most, its end besides
  private val steps = 2
  // maps drawn at most before one has a way to ask
  private val tries = 20
}
