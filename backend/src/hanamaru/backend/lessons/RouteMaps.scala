package hanamaru.backend.lessons

import hanamaru.shared.kana.Romaji
import hanamaru.shared.lessons.*

import scala.util.Random

/** Ways told on a town's map, in the lesson on the way ([[point]]): a map drawn
  * at random (corners on a grid, streets, a river and its bridges, traffic
  * lights, places at corners), a way followed by a walker, step by step, and
  * the steps said in Japanese and in French, or read back from what the learner
  * wrote.
  *
  * What each step means, the walker at a corner, facing a way:
  *
  *   - つぎの かどを みぎに まがる: on to the next corner, there turn right; しんごうを: on to
  *     the first corner ahead with lights; Xの かどを: on to X's corner, straight
  *     ahead; みぎに まがる alone: at the next corner;
  *   - はしを わたる: on, over the first bridge ahead, to the corner after it;
  *   - しんごうを わたる: on to the first lights ahead, through them;
  *   - Xの まえを とおる: on to X's corner, past it;
  *   - つぎの かどまで, しんごうまで, Xまで いく: on to it, there;
  *   - まっすぐ いく: on, as the others say how far; the last step, on to the place
  *     to go to, if it is straight ahead.
  *
  * The way leads to the place to go to if the walker ends at its corner, or
  * faces it, straight ahead.
  */
object RouteMaps {

  /** The point whose lesson asks them. */
  val point = "wo-path"

  /** A place a map may have: its word, read, and said in French. */
  final case class Place(word: String, kana: String, french: String)

  /** The places a map may have, those of the units learned up to the lesson's.
    */
  val places: List[Place] = List(
    Place("駅", "えき", "la gare"),
    Place("学校", "がっこう", "l'école"),
    Place("病院", "びょういん", "l'hôpital"),
    Place("郵便局", "ゆうびんきょく", "la poste"),
    Place("図書館", "としょかん", "la bibliothèque"),
    Place("公園", "こうえん", "le parc"),
    Place("銀行", "ぎんこう", "la banque"),
    Place("本屋", "ほんや", "la librairie"),
    Place("花屋", "はなや", "le fleuriste"),
    Place("パン屋", "パンや", "la boulangerie"),
    Place("肉屋", "にくや", "la boucherie"),
    Place("魚屋", "さかなや", "la poissonnerie"),
    Place("薬屋", "くすりや", "la pharmacie"),
    Place("喫茶店", "きっさてん", "le café"),
    Place("映画館", "えいがかん", "le cinéma"),
    Place("ホテル", "ホテル", "l'hôtel"),
    Place("デパート", "デパート", "le grand magasin"),
    Place("スーパー", "スーパー", "le supermarché")
  )

  /** Where a step leads on to: the next corner, the first lights ahead, or a
    * place's corner.
    */
  enum Where {
    case Next, Lights
    case At(place: Place)
  }

  /** A step of a way. */
  enum Step {
    case Turn(right: Boolean, where: Where)
    case OverBridge
    case ThroughLights
    case Past(place: Place)
    case UpTo(where: Where)
    case Straight
  }

  /** A walker: the corner it is at, the way it faces. */
  final case class Walker(corner: Int, heading: Heading)

  /** Where a way led, or the step it could not take, and why, in French. */
  final case class Walked(
      corners: List[Int],
      end: Option[Walker],
      stopped: Option[String]
  )

  /** A town's map at random, its places among those given, the learner at the
    * first's corner (the station, when there is one).
    */
  def drawn(available: List[Place], random: Random = Random): Drawn = {
    val columns = 4
    val rows = 3
    def corner(x: Int, y: Int) = y * columns + x
    val across =
      for {
        y <- 0 until rows
        x <- 0 until columns - 1
      } yield (
        corner(x, y),
        corner(x + 1, y)
      )
    val down =
      for {
        y <- 0 until rows - 1
        x <- 0 until columns
      } yield (
        corner(x, y),
        corner(x, y + 1)
      )
    val river = Option.when(random.nextBoolean())(1)
    // the streets over the river: one or two kept, as bridges
    val (over, others) =
      across.partition((from, _) => river.contains(from % columns))
    val bridges = random.shuffle(over).take(1 + random.nextInt(2)).toSet
    val all = (others ++ down).toList
    // a few streets left out, the corners all still reached
    val streets = random
      .shuffle(all)
      .take(2 + random.nextInt(2))
      .foldLeft(all ++ bridges) { (kept, street) =>
        val fewer = kept.filterNot(_ == street)
        if (connected(fewer, columns * rows)) fewer else kept
      }
    val chosen = {
      val station = available.find(_.word == "駅").toList
      station ++ random
        .shuffle(available.filterNot(station.contains))
        .take(
          7 - station.size
        )
    }
    val corners = random.shuffle((0 until columns * rows).toList)
    // each place drawn in a block of its corner no other place is drawn in
    val laidOut = chosen
      .zip(corners)
      .foldLeft((List.empty[RoutePlace], Set.empty[(Int, Int)])) {
        case ((done, taken), (place, at)) =>
          def block(quadrant: Int) = (
            at % columns - (if (quadrant % 2 == 0) 1 else 0),
            at / columns - (if (quadrant < 2) 1 else 0)
          )
          val quadrant = random
            .shuffle((0 until 4).toList)
            .find(quadrant => !taken(block(quadrant)))
            .getOrElse(random.nextInt(4))
          (
            done :+ RoutePlace(place.word, Nil, at, quadrant),
            taken + block(quadrant)
          )
      }
      ._1
    val start = laidOut.head.corner
    val map = RouteMap(
      columns,
      rows,
      streets.map((from, to) => RouteStreet(from, to, bridges((from, to)))),
      random
        .shuffle(corners.filterNot(_ == start))
        .take(2 + random.nextInt(2))
        .sorted,
      river,
      laidOut,
      start,
      Heading.North,
      None,
      Nil
    )
    val faced = random
      .shuffle(Heading.values.toList)
      .find(heading => ahead(map, Walker(start, heading)).nonEmpty)
      .getOrElse(Heading.North)
    Drawn(map.copy(heading = faced), chosen)
  }

  /** A map drawn, with the places it has. */
  final case class Drawn(map: RouteMap, places: List[Place])

  // whether every corner is reached from the first by the streets
  private def connected(streets: List[(Int, Int)], corners: Int): Boolean = {
    val next =
      streets.flatMap((a, b) => List(a -> b, b -> a)).groupMap(_._1)(_._2)
    @annotation.tailrec
    def reached(seen: Set[Int], edge: List[Int]): Set[Int] = edge match {
      case Nil          => seen
      case head :: rest =>
        val fresh = next.getOrElse(head, Nil).filterNot(seen)
        reached(seen ++ fresh, rest ++ fresh)
    }
    reached(Set(0), List(0)).size == corners
  }

  /** The corner ahead of a walker, and whether the street to it is a bridge, if
    * there is a street that way.
    */
  def ahead(map: RouteMap, walker: Walker): Option[(Int, Boolean)] = {
    val (x, y) = map.at(walker.corner)
    val (nx, ny) = walker.heading match {
      case Heading.North => (x, y - 1)
      case Heading.East  => (x + 1, y)
      case Heading.South => (x, y + 1)
      case Heading.West  => (x - 1, y)
    }
    Option
      .when(nx >= 0 && ny >= 0 && nx < map.columns && ny < map.rows)(
        ny * map.columns + nx
      )
      .flatMap(next =>
        map.streets
          .find(street =>
            Set(street.from, street.to) == Set(walker.corner, next)
          )
          .map(street => (next, street.bridge))
      )
  }

  // on, straight ahead, until a corner reached is the one sought (over a
  // bridge, when `bridge`): the corners passed, or none if no street goes on
  private def onTo(
      map: RouteMap,
      walker: Walker,
      sought: Int => Boolean,
      bridge: Boolean = false
  ): Option[List[Int]] = {
    @annotation.tailrec
    def on(at: Walker, passed: List[Int]): Option[List[Int]] =
      ahead(map, at) match {
        case None                   => None
        case Some((next, isBridge)) =>
          val reached = passed :+ next
          if (if (bridge) isBridge else sought(next)) Some(reached)
          else on(Walker(next, at.heading), reached)
      }
    on(walker, Nil)
  }

  private def cornerOf(map: RouteMap, place: Place): Option[Int] =
    map.places.find(_.word == place.word).map(_.corner)

  private def sought(map: RouteMap, where: Where): Int => Boolean =
    where match {
      case Where.Next      => _ => true
      case Where.Lights    => map.lights.contains
      case Where.At(place) => corner => cornerOf(map, place).contains(corner)
    }

  /** A way walked on a map, step by step, from where the learner stands. */
  def walked(map: RouteMap, steps: List[Step]): Walked = {
    val start = Walker(map.start, map.heading)
    steps.zipWithIndex.foldLeft(Walked(List(map.start), Some(start), None)) {
      case (done @ Walked(_, None, _), _)                 => done
      case (Walked(corners, Some(walker), _), (step, at)) =>
        def moved(passed: Option[List[Int]], turned: Option[Boolean]) =
          passed match {
            case None =>
              Walked(
                corners,
                None,
                Some(s"« ${frenchOf(step)} » : la rue ne va pas jusque-là.")
              )
            case Some(passed) =>
              val there = passed.lastOption.getOrElse(walker.corner)
              val heading = turned.fold(walker.heading)(walker.heading.turned)
              val after = Walker(there, heading)
              if (turned.nonEmpty && ahead(map, after).isEmpty)
                Walked(
                  corners ++ passed,
                  None,
                  Some(
                    s"« ${frenchOf(step)} » : il n'y a pas de rue de ce côté."
                  )
                )
              else Walked(corners ++ passed, Some(after), None)
          }
        step match {
          case Step.Turn(right, where) =>
            moved(onTo(map, walker, sought(map, where)), Some(right))
          case Step.OverBridge =>
            moved(onTo(map, walker, _ => false, bridge = true), None)
          case Step.ThroughLights =>
            moved(onTo(map, walker, map.lights.contains), None)
          case Step.Past(place) =>
            moved(onTo(map, walker, sought(map, Where.At(place))), None)
          case Step.UpTo(where) =>
            moved(onTo(map, walker, sought(map, where)), None)
          // on to the place to go to, if it is the last step
          case Step.Straight if at == steps.size - 1 =>
            map.destination
              .flatMap(destination => onTo(map, walker, _ == destination))
              .fold(Walked(corners, Some(walker), None))(passed =>
                Walked(
                  corners ++ passed,
                  Some(Walker(passed.last, walker.heading)),
                  None
                )
              )
          case Step.Straight => Walked(corners, Some(walker), None)
        }
    }
  }

  /** Whether a way walked leads to the place to go to: there, or facing it
    * straight ahead.
    */
  def leadsTo(map: RouteMap, walked: Walked, destination: Int): Boolean =
    walked.end.exists(end =>
      end.corner == destination ||
        onTo(map, end, _ == destination).nonEmpty
    )

  /** The ways from the start a few steps long: their steps, and where each
    * leads; those told to be followed say where to stop, not the place there.
    */
  def ways(
      map: RouteMap,
      places: List[Place],
      steps: Int
  ): List[(List[Step], Int)] = {
    val turns = for {
      right <- List(true, false)
      where <- Where.Next :: Where.Lights :: places.map(Where.At(_))
    } yield Step.Turn(right, where)
    val moves = Step.OverBridge :: turns
    val ends = List(Step.UpTo(Where.Next), Step.UpTo(Where.Lights))
    def from(done: List[Step], left: Int): List[List[Step]] =
      ends.map(
        done :+ _
      ) ++ (if (left == 0) Nil
            else moves.flatMap(move => from(done :+ move, left - 1)))
    from(Nil, steps).flatMap { way =>
      val walk = walked(map, way)
      walk.end.map(end => (straightFirst(map, way), end.corner))
    }
  }

  // まっすぐ いって first, when the first step goes further than the next corner
  private def straightFirst(map: RouteMap, way: List[Step]): List[Step] = {
    val first = walked(map, way.take(1))
    if (first.corners.size > 2) Step.Straight :: way else way
  }

  /** The shortest way from the start to a place, told as the learner might: on
    * to the place itself at the end.
    */
  def shortest(
      map: RouteMap,
      places: List[Place],
      to: Place
  ): Option[List[Step]] = {
    val turns = for {
      right <- List(true, false)
      where <- Where.Next :: Where.Lights :: places.map(Where.At(_))
    } yield Step.Turn(right, where)
    val moves = Step.OverBridge :: turns
    // the fewest steps, then the fewest streets
    def leads(way: List[Step]) = {
      val walk = walked(map, way)
      Option.when(
        walk.stopped.isEmpty &&
          walk.end.exists(end => cornerOf(map, to).contains(end.corner))
      )(walk.corners.size)
    }
    (0 to 3).view
      .map { count =>
        def from(done: List[Step], left: Int): List[List[Step]] =
          if (left == 0) List(done :+ Step.UpTo(Where.At(to)))
          else moves.flatMap(move => from(done :+ move, left - 1))
        from(Nil, count).flatMap(way => leads(way).map(way -> _))
      }
      .find(_.nonEmpty)
      .map(_.minBy(_._2)._1)
      .map(way => straightFirst(map, way))
  }

  /** A place's French name after "de": « de la gare », « du parc ». */
  def fromPlace(place: Place): String =
    if (place.french.startsWith("le ")) "du " + place.french.drop(3)
    else "de " + place.french

  /** A place's French name after "à": « à la gare », « au parc ». */
  def toPlace(place: Place): String =
    if (place.french.startsWith("le ")) "au " + place.french.drop(3)
    else "à " + place.french

  /** "à" a place, said in French from its word, with its kana: « à la gare (えき)
    * ».
    */
  def toWord(word: String): String =
    places
      .find(_.word == word)
      .fold(s"à $word")(place => s"${toPlace(place)} (${place.kana})")

  private def side(right: Boolean) = if (right) "右" else "左"

  private def japaneseOf(step: Step): String = step match {
    case Step.Turn(right, Where.Next)      => s"次の角を${side(right)}に曲がって"
    case Step.Turn(right, Where.Lights)    => s"信号を${side(right)}に曲がって"
    case Step.Turn(right, Where.At(place)) =>
      s"${place.word}の角を${side(right)}に曲がって"
    case Step.OverBridge            => "橋を渡って"
    case Step.ThroughLights         => "信号を渡って"
    case Step.Past(place)           => s"${place.word}の前を通って"
    case Step.UpTo(Where.Next)      => "次の角まで行って"
    case Step.UpTo(Where.Lights)    => "信号まで行って"
    case Step.UpTo(Where.At(place)) => s"${place.word}まで行って"
    case Step.Straight              => "まっすぐ行って"
  }

  private def frenchOf(step: Step): String = {
    def turned(right: Boolean) = if (right) "à droite" else "à gauche"
    step match {
      case Step.Turn(right, Where.Next) =>
        s"tournez ${turned(right)} au prochain coin"
      case Step.Turn(right, Where.Lights) => s"tournez ${turned(right)} au feu"
      case Step.Turn(right, Where.At(place)) =>
        s"tournez ${turned(right)} au coin ${fromPlace(place)}"
      case Step.OverBridge            => "traversez le pont"
      case Step.ThroughLights         => "traversez au feu"
      case Step.Past(place)           => s"passez devant ${place.french}"
      case Step.UpTo(Where.Next)      => "allez jusqu'au prochain coin"
      case Step.UpTo(Where.Lights)    => "allez jusqu'au feu"
      case Step.UpTo(Where.At(place)) => s"allez jusqu'${toPlace(place)}"
      case Step.Straight              => "allez tout droit"
    }
  }

  /** A way said in Japanese, as written, each step in its て form, the last
    * asked with ください.
    */
  def japanese(way: List[Step]): String =
    way.map(japaneseOf).mkString("、") + "ください。"

  /** A way said in French. */
  def french(way: List[Step]): String = {
    val said = way.map(frenchOf).mkString(", puis ")
    said.head.toUpper.toString + said.tail + "."
  }

  // the forms the learner may give each verb: て, ます, the dictionary's
  private val ru = "(?:って|ります|る|り)"
  private val go = "(?:い(?:って|きます|く|き)|ある(?:いて|きます|く|き)|すす(?:んで|みます|む|み))"

  /** A way read back from what the learner wrote, in kana: its steps, and what
    * was not understood, if anything.
    */
  def read(kana: String, places: List[Place]): (List[Step], List[String]) = {
    val text = Romaji.asHiragana(kana).filterNot(_.isWhitespace)
    val named = places
      .sortBy(-_.kana.length)
      .map(place => Romaji.asHiragana(place.kana) -> place)
    val place = named.map((said, _) => said).mkString("(", "|", ")(?:さん)?")
    def placeOf(said: String) = named.collectFirst {
      case (kana, place) if kana == said => place
    }
    val turn =
      s"(?:(?:(つぎの)|${place}の)?(かど|しんごう)を?)?(みぎ|ひだり)(?:に|へ)?まが$ru"
    val over = s"(はし|しんごう)を?わた$ru"
    val past = s"${place}の?まえを?とお$ru"
    val upTo = s"(?:(?:つぎの)?(かど|しんごう)|$place)まで(?:まっすぐ)?$go"
    val straight = s"(?:このみちを?)?まっすぐ(?:$go)?"
    val all = s"($turn)|($over)|($past)|($upTo)|($straight)".r
    val found = all.findAllMatchIn(text).toList
    // the groups: 1 a turn (2 つぎの, 3 a place, 4 かど or しんごう, 5 the side),
    // 6 a crossing (7 what), 8 a place passed (9 which), 10 a place reached (11
    // かど or しんごう, 12 a place), else まっすぐ
    val steps = found.map { found =>
      def group(index: Int) = Option(found.group(index))
      if (group(1).nonEmpty) {
        val where = group(3)
          .flatMap(placeOf)
          .map(Where.At(_))
          .orElse(Option.when(group(4).contains("しんごう"))(Where.Lights))
          .getOrElse(Where.Next)
        Step.Turn(group(5).contains("みぎ"), where)
      } else if (group(6).nonEmpty) {
        if (group(7).contains("はし")) Step.OverBridge else Step.ThroughLights
      } else if (group(8).nonEmpty) {
        group(9).flatMap(placeOf).fold(Step.Straight)(Step.Past(_))
      } else if (group(10).nonEmpty) {
        group(12)
          .flatMap(placeOf)
          .map(place => Step.UpTo(Where.At(place)))
          .getOrElse(
            Step.UpTo(
              if (group(11).contains("しんごう")) Where.Lights else Where.Next
            )
          )
      } else Step.Straight
    }
    val between = (0 :: found.map(_.end))
      .zip(found.map(_.start) :+ text.length)
      .map((from, to) => text.substring(from, to))
    val filler =
      "[、。,.!！?？]|ください|そして|それから|すると|まして|ます|です|て|で|ね|よ|から".r
    (steps, between.map(filler.replaceAllIn(_, "")).filter(_.length >= 2))
  }
}
