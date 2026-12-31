package hanamaru.frontend.components

import hanamaru.shared.lessons.*
import hanamaru.shared.text.KanjiShown

import com.raquo.laminar.api.L.*

/** A town's map, drawn as the server made it: its streets, the river and its
  * bridges, the traffic lights, the places, where the learner stands and the
  * way they face; the place to go to, when there is one; the way, once
  * `routeShown`. A place is chosen by tapping it when `chosen` is given.
  */
class RouteMapView(
    map: RouteMap,
    chosen: Option[String => Unit],
    routeShown: Boolean
) extends ReactiveElement {

  private val cell = 120.0
  // room for the names in the blocks around the grid
  private val margin = 110.0
  private val width = margin * 2 + (map.columns - 1) * cell
  private val height = margin * 2 + (map.rows - 1) * cell

  private def point(corner: Int): (Double, Double) = {
    val (x, y) = map.at(corner)
    (margin + x * cell, margin + y * cell)
  }

  private def river: Option[SvgElement] = map.river.map(column =>
    svg.rect(
      svg.cls := "route-river",
      svg.x := (margin + column * cell + cell * 0.38).toString,
      svg.y := "0",
      svg.width := (cell * 0.24).toString,
      svg.height := height.toString
    )
  )

  private def street(street: RouteStreet): SvgElement = {
    val (x1, y1) = point(street.from)
    val (x2, y2) = point(street.to)
    svg.line(
      svg.cls := (if (street.bridge) "route-bridge" else "route-street"),
      svg.x1 := x1.toString,
      svg.y1 := y1.toString,
      svg.x2 := x2.toString,
      svg.y2 := y2.toString
    )
  }

  // on the corner itself: the lights of that crossing
  private def lights(corner: Int): SvgElement = {
    val (x, y) = point(corner)
    svg.g(
      svg.cls := "route-lights",
      svg.rect(
        svg.x := (x - 6).toString,
        svg.y := (y - 11).toString,
        svg.width := "12",
        svg.height := "22",
        svg.rx := "3"
      ),
      svg.circle(
        svg.cls := "route-lights-red",
        svg.cx := x.toString,
        svg.cy := (y - 5).toString,
        svg.r := "3.5"
      ),
      svg.circle(
        svg.cls := "route-lights-green",
        svg.cx := x.toString,
        svg.cy := (y + 5).toString,
        svg.r := "3.5"
      )
    )
  }

  // a place's name as the learner reads it: in kanji once read, else in kana
  private def name(place: RoutePlace): String =
    if (place.parts.isEmpty) place.word
    else
      place.parts
        .map(part =>
          if (part.shownAs == KanjiShown.Kana) part.text
          else part.written.getOrElse(part.text)
        )
        .mkString

  // in the middle of its block, a line to its corner
  private def place(place: RoutePlace): SvgElement = {
    val (x, y) = point(place.corner)
    val sideX = if (place.quadrant % 2 == 0) -1 else 1
    val sideY = if (place.quadrant < 2) -1 else 1
    val (labelX, labelY) = (x + sideX * cell / 2, y + sideY * cell / 2)
    val (pinX, pinY) = (x + sideX * 15, y + sideY * 15)
    val label = name(place)
    val fontSize = math.min(17.0, 92.0 / label.length)
    val boxWidth = fontSize * label.length + 14
    val kind =
      if (place.corner == map.start) " route-start"
      else if (map.destination.contains(place.corner)) " route-destination"
      else ""
    svg.g(
      svg.cls := s"route-place$kind" +
        (if (chosen.nonEmpty) " route-choice" else ""),
      chosen.map(choose => onClick --> (_ => choose(place.word))),
      svg.line(
        svg.cls := "route-pin-line",
        svg.x1 := labelX.toString,
        svg.y1 := labelY.toString,
        svg.x2 := pinX.toString,
        svg.y2 := pinY.toString
      ),
      svg.circle(
        svg.cls := "route-pin",
        svg.cx := pinX.toString,
        svg.cy := pinY.toString,
        svg.r := "4"
      ),
      svg.rect(
        svg.x := (labelX - boxWidth / 2).toString,
        svg.y := (labelY - 15).toString,
        svg.width := boxWidth.toString,
        svg.height := "30",
        svg.rx := "6"
      ),
      svg.text(
        svg.x := labelX.toString,
        svg.y := (labelY + fontSize * 0.35).toString,
        svg.textAnchor := "middle",
        svg.fontSize := s"${fontSize}px",
        label
      )
    )
  }

  private def route: Option[SvgElement] = Option.when(routeShown)(
    svg.polyline(
      svg.cls := "route-way",
      svg.points := map.route
        .map(point)
        .map((x, y) => s"$x,$y")
        .mkString(" ")
    )
  )

  // the learner, an arrow facing the way they face
  private def walker: SvgElement = {
    val (x, y) = point(map.start)
    svg.polygon(
      svg.cls := "route-walker",
      svg.points := "0,-16 11,10 0,4 -11,10",
      svg.transform := s"translate($x $y) rotate(${map.heading.ordinal * 90})"
    )
  }

  override lazy val node: HtmlElement = div(
    cls := "route-map",
    // the places' names, in Japanese
    lang := "ja",
    svg.svg(
      svg.viewBox := s"0 0 $width $height",
      river,
      map.streets.map(street),
      route,
      map.lights.map(lights),
      map.places.map(place),
      walker
    )
  )
}
