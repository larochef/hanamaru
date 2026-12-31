package hanamaru.backend.lessons

import hanamaru.backend.lessons.RouteMaps.{Step, Where}
import hanamaru.backend.reference.Analyser
import hanamaru.backend.storage.Places
import hanamaru.shared.lessons.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.util.Random

import utest.*

object RouteMapsTests extends TestSuite {

  private def place(word: String) = RouteMaps.places.find(_.word == word).get

  // 0 1 2
  // 3 4 5   the station at 3, facing north; lights at 4; a bridge from 1 to 2
  private val town = RouteMap(
    3,
    2,
    List((0, 1), (1, 2), (3, 4), (4, 5), (0, 3), (1, 4), (2, 5)).map(
      (from, to) => RouteStreet(from, to, bridge = from == 1 && to == 2)
    ),
    List(4),
    Some(1),
    List("駅" -> 3, "花屋" -> 1, "本屋" -> 2, "銀行" -> 5).map((word, at) =>
      RoutePlace(word, Nil, at, 0)
    ),
    3,
    Heading.North,
    Some(2),
    Nil
  )
  private val known = List("駅", "花屋", "本屋", "銀行").map(place)

  private def walk(kana: String) = {
    val (steps, unread) = RouteMaps.read(kana, known)
    (RouteMaps.walked(town, steps), unread)
  }

  private def leads(kana: String) = {
    val (walked, unread) = walk(kana)
    RouteMaps.leadsTo(town, walked, 2) && unread.isEmpty
  }

  // the analyser's dictionary where the application keeps it, once started
  private lazy val analyser: Option[Analyser] = {
    val places = Places.fromEnvironment(
      System.getenv().asScala.toMap,
      Path.of(System.getProperty("user.home"))
    )
    Some(Analyser.dictionaryIn(places.reference))
      .filter(Files.exists(_))
      .map(Analyser(_))
  }

  val tests: Tests = Tests {
    test("a way told is read step by step") {
      assert(
        RouteMaps.read(
          "まっすぐ いって、つぎの かどを みぎに まがって、ほんやまで いってください",
          known
        ) == (
          List(
            Step.Straight,
            Step.Turn(right = true, Where.Next),
            Step.UpTo(Where.At(place("本屋")))
          ),
          Nil
        ),
        RouteMaps.read("しんごうを ひだりに まがります", known)._1 ==
          List(Step.Turn(right = false, Where.Lights)),
        RouteMaps.read("はなやさんの かどを みぎに まがる", known)._1 ==
          List(Step.Turn(right = true, Where.At(place("花屋")))),
        RouteMaps.read("はしを わたって", known)._1 == List(Step.OverBridge)
      )
    }
    test("a way leads there however it goes, the end straight ahead") {
      assert(
        leads("まっすぐ いって、つぎの かどを みぎに まがって、ほんやまで いってください"),
        // the bookshop straight ahead once turned
        leads("つぎの かどを みぎに まがってください"),
        // past the florist, over the bridge
        leads(
          "まっすぐ いって、みぎに まがって、はなやの まえを とおって、はしを わたってください"
        ),
        !leads("ひだりに まがってください")
      )
    }
    test("a step that cannot be taken is said, and what is not understood") {
      val (walked, _) = walk("つぎの かどを ひだりに まがってください")
      val (_, unread) = walk("ほんやは あそこに あります")
      assert(
        walked.stopped.exists(_.contains("pas de rue")),
        unread.nonEmpty
      )
    }
    test("each way asked leads where it says, read back as written") {
      val random = Random(7)
      val learned = Curriculum.points.takeWhile(_.id != RouteMaps.point) ++
        Curriculum.points.find(_.id == RouteMaps.point)
      val exercises = (1 to 20).flatMap(_ =>
        RouteExercises(learned, _ => Nil, random = random).drawn()
      )
      assert(exercises.count(_.kind == ExerciseKind.RouteFollowed) == 40)
      assert(exercises.count(_.kind == ExerciseKind.RouteTold) == 40)
      exercises.foreach { exercise =>
        val map = exercise.map.get
        assert(map.route.headOption.contains(map.start))
        if (exercise.kind == ExerciseKind.RouteFollowed)
          assert(
            map.places.find(_.corner == map.route.last).map(_.word) ==
              Some(exercise.expected),
            exercise.choices.contains(exercise.expected)
          )
        else
          analyser.foreach { analysis =>
            val kana =
              analysis.tokens(exercise.expected).map(_.reading).mkString
            val places = map.places.map(each => place(each.word))
            val (steps, unread) = RouteMaps.read(kana, places)
            val walked = RouteMaps.walked(map, steps)
            assert(
              unread.isEmpty,
              RouteMaps.leadsTo(map, walked, map.destination.get)
            )
          }
      }
    }
  }
}
