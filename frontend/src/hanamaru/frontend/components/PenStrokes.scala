package hanamaru.frontend.components

import hanamaru.shared.writing.*

import scala.scalajs.js
import scala.scalajs.js.timers.*

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** Strokes drawn with the pen in a character's box, in its units: the stroke
  * being drawn is kept in `drawing`; each one, once the pen is lifted, goes to
  * `ended`, and `started` is told when a stroke begins. Only the pen, or a
  * mouse, draws, and only while `draws`: the palm and fingers rest on the
  * screen, and what they do is none of the stroke's (a browser cancels a palm
  * touching as the pen comes near). A stroke the browser cancels is ended as
  * drawn, not lost. A pen that leaves the screen for an instant and comes back
  * where it left, going on the same way, has not ended its stroke: the stroke
  * goes on ([[StrokeBreaks]]).
  */
object PenStrokes {
  private val size = CharacterStrokes.boxSize

  def apply(
      drawing: Var[Option[List[DrawnPoint]]],
      draws: () => Boolean,
      ended: List[DrawnPoint] => Unit,
      started: () => Unit = () => ()
  ): Modifier[SvgElement] = {
    var strokeStart = 0.0
    // the pointer drawing the stroke under way
    var drawer = Option.empty[Double]
    // a stroke the pen has just left, ended only if it does not come back
    var lifted = Option.empty[(List[DrawnPoint], Double, SetTimeoutHandle)]
    def isDrawer(event: dom.PointerEvent) = drawer.contains(event.pointerId)
    def endLifted(): Unit = lifted.foreach { (points, _, waiting) =>
      clearTimeout(waiting)
      lifted = None
      ended(points)
      drawing.set(None)
    }
    def end(event: dom.PointerEvent): Unit = {
      drawer = None
      drawing.now().foreach { points =>
        lifted = Some(
          (
            points,
            event.timeStamp,
            setTimeout(StrokeBreaks.within)(endLifted())
          )
        )
      }
    }
    def byPen(event: dom.PointerEvent) =
      event.pointerType != "touch" && draws()
    def drawnPoint(box: dom.Element, event: dom.PointerEvent): DrawnPoint = {
      val bounds = box.getBoundingClientRect()
      DrawnPoint(
        ((event.clientX - bounds.left) / bounds.width * size).max(0).min(size),
        ((event.clientY - bounds.top) / bounds.height * size).max(0).min(size),
        event.pressure,
        event.timeStamp - strokeStart
      )
    }
    inContext { element =>
      Seq(
        onPointerDown.filter(byPen) --> { event =>
          drawer = Some(event.pointerId)
          element.ref.setPointerCapture(event.pointerId)
          lifted match {
            case Some((points, liftedAt, waiting))
                if StrokeBreaks.goesOn(
                  points.map(_.point),
                  drawnPoint(element.ref, event).point,
                  event.timeStamp - liftedAt
                ) =>
              clearTimeout(waiting)
              lifted = None
              drawing.set(Some(points :+ drawnPoint(element.ref, event)))
            case _ =>
              endLifted()
              strokeStart = event.timeStamp
              started()
              drawing.set(Some(List(drawnPoint(element.ref, event))))
          }
        },
        onPointerMove.filter(isDrawer) --> { event =>
          drawing.update(
            _.map(
              _ ++ movesOf(event).map(move => drawnPoint(element.ref, move))
            )
          )
        },
        onPointerUp.filter(isDrawer) --> (end(_)),
        onPointerCancel.filter(isDrawer) --> (end(_)),
        onUnmountCallback(_ => endLifted())
      )
    }
  }

  // A fast pen moves several times between two events: the browser keeps
  // those positions as the event's coalesced ones.
  private def movesOf(event: dom.PointerEvent): List[dom.PointerEvent] = {
    val dynamic = event.asInstanceOf[js.Dynamic]
    if (js.typeOf(dynamic.getCoalescedEvents) == "function") {
      val coalesced =
        dynamic.getCoalescedEvents().asInstanceOf[js.Array[dom.PointerEvent]]
      if (coalesced.isEmpty) List(event) else coalesced.toList
    } else {
      List(event)
    }
  }

  /** A stroke as drawn, as a line in the box. */
  def polyline(points: List[DrawnPoint]): SvgElement =
    svg.polyline(
      svg.points := points.map(point => s"${point.x},${point.y}").mkString(" ")
    )

  /** The dashed cross of practice paper, which helps place the strokes. */
  def guide: SvgElement = svg.g(
    svg.cls := "guide",
    svg.line(
      svg.x1 := s"${size / 2.0}",
      svg.y1 := "0",
      svg.x2 := s"${size / 2.0}",
      svg.y2 := s"$size"
    ),
    svg.line(
      svg.x1 := "0",
      svg.y1 := s"${size / 2.0}",
      svg.x2 := s"$size",
      svg.y2 := s"${size / 2.0}"
    )
  )
}
