package hanamaru.frontend.components

import hanamaru.shared.writing.*

import com.raquo.laminar.api.L.*

/** The box a character is drawn in with the pen, as practice paper: its cross,
  * `under` beneath what is drawn (a character's model, faint), the strokes
  * drawn (`drawn`) and the one under way, `over` above them (a stroke shown);
  * each stroke, once the pen is lifted, handed to `ended`, a slip of the pen
  * left out, and `started` told as one begins. It draws only while `draws`. The
  * pen on it leaves the focus, and the caret, where they were. Its controls are
  * its frame's ([[WritingBox]]).
  */
class StrokeBox(
    drawn: Signal[List[List[DrawnPoint]]],
    draws: () => Boolean,
    ended: List[DrawnPoint] => Unit,
    started: () => Unit = () => (),
    under: Seq[Modifier[SvgElement]] = Nil,
    over: Seq[Modifier[SvgElement]] = Nil
) extends ReactiveElement {
  private val size = CharacterStrokes.boxSize
  private val drawing = Var(Option.empty[List[DrawnPoint]])

  // a stroke shorter than this is a slip of the pen, not a stroke
  private val shortestStroke = 2.0

  private def strokeEnded(points: List[DrawnPoint]): Unit =
    if (StrokeMatcher.length(points.map(_.point)) >= shortestStroke) {
      ended(points)
    }

  override lazy val node: HtmlElement = div(
    cls := "stroke-box",
    svg.svg(
      svg.viewBox := s"0 0 $size $size",
      svg.cls := "writing-box",
      onPointerDown.preventDefault --> (_ => ()),
      onMouseDown.preventDefault --> (_ => ()),
      PenStrokes.guide,
      under,
      svg.g(
        svg.cls := "written",
        children <-- drawn.map(_.map(PenStrokes.polyline)),
        child.maybe <-- drawing.signal.map(_.map(PenStrokes.polyline))
      ),
      over,
      PenStrokes(drawing, draws, strokeEnded, started)
    )
  )
}
