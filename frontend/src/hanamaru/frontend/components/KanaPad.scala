package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.PadTaking
import hanamaru.shared.kana.Script
import hanamaru.shared.writing.*

import scala.scalajs.js.timers.*

import com.raquo.laminar.api.L.*

/** Characters written one after the other with the stylus, in one box, each
  * recognised among what `asked` says (as it stands then): a kana, once the pen
  * rests a moment, among those of a script, taken as a character, out of
  * `written`, and the box cleared for the next one, a drawing far from any kana
  * left in the box, to be finished, erased or taken all the same; a kanji,
  * among a few, only once the learner says it is written, as the pen rests
  * between its many strokes. Or, as the learner chooses ([[PadTaking]]), each
  * only when they say so. The pen on the box leaves the focus where it was.
  * `strokes` are the characters'. Its controls are its frame's
  * ([[WritingBox]]).
  */
class KanaPad(strokes: List[CharacterStrokes], asked: () => KanaPad.Asked)
    extends ReactiveElement {
  import KanaPad.*

  private val size = CharacterStrokes.boxSize
  private val recognisers = Script.values.toList
    .map(each => each -> CharacterRecognizer.ofKana(strokes, each))
    .toMap

  private val strokeCounts =
    strokes
      .map(character => character.character -> character.strokes.size)
      .toMap

  private def recogniser: CharacterRecognizer = asked() match {
    case Asked.KanaOf(script) => recognisers(script)
    case Asked.Kanji(among)   =>
      CharacterRecognizer(
        strokes
          .filter(character => among.contains(character.character))
          .map(character =>
            character.character -> character.strokes
              .map(stroke => SvgPath.points(stroke.path))
          )
      )
  }

  private val drawn = Var(List.empty[List[DrawnPoint]])
  private val drawing = Var(Option.empty[List[DrawnPoint]])
  private val unrecognised = Var(false)
  private val taken = EventBus[Written]()
  private var resting = Option.empty[SetTimeoutHandle]

  val written: EventStream[Written] = taken.events

  /** Whether anything is drawn in the box. */
  val hasDrawn: Signal[Boolean] = drawn.signal.map(_.nonEmpty)

  /** The box emptied, what was drawn in it dropped. */
  def clear(): Unit = {
    stopWaiting()
    drawn.set(Nil)
    unrecognised.set(false)
  }

  /** The last stroke drawn taken away. */
  def undo(): Unit = {
    stopWaiting()
    unrecognised.set(false)
    drawn.update(_.dropRight(1))
  }

  /** What is drawn taken as a character now, recognised or not. */
  def takeNow(): Unit = if (drawn.now().nonEmpty) take(anyway = true)

  private def stopWaiting(): Unit = {
    resting.foreach(clearTimeout)
    resting = None
  }

  // a stroke shorter than this is a slip of the pen, not a stroke
  private val shortestStroke = 2.0

  private def strokeEnded(points: List[DrawnPoint]): Unit =
    if (StrokeMatcher.length(points.map(_.point)) >= shortestStroke) {
      drawn.update(_ :+ points)
      stopWaiting()
      if (PadTaking.chosen.now() == PadTaking.WhenPenRests) {
        resting = Some(setTimeout(restDelay)(take(anyway = false)))
      }
    }

  private def take(anyway: Boolean): Unit = {
    stopWaiting()
    val strokesDrawn = drawn.now()
    val ranked = recogniser.ranked(strokesDrawn.map(_.map(_.point)))
    // a kanji is taken once it has all its strokes, not while it is begun
    def whole(best: Recognised) = asked() match {
      case Asked.KanaOf(_) => true
      case Asked.Kanji(_)  =>
        strokeCounts.get(best.character).forall(_ <= strokesDrawn.size)
    }
    ranked.headOption match {
      case Some(best)
          if anyway || (best.distance <= CharacterRecognizer.recognisedWithin &&
            whole(best)) =>
        drawn.set(Nil)
        unrecognised.set(false)
        taken.writer.onNext(
          Written(strokesDrawn, ranked.take(candidates).map(_.character))
        )
      case Some(best) if !whole(best) => ()
      case _                          => unrecognised.set(strokesDrawn.nonEmpty)
    }
  }

  override lazy val node: HtmlElement = div(
    cls := "kana-pad",
    // taken only when asked from now on: nothing taken by itself
    PadTaking.chosen.signal.changes.filter(_ == PadTaking.WhenAsked) --> (_ =>
      stopWaiting()
    ),
    svg.svg(
      svg.viewBox := s"0 0 $size $size",
      svg.cls := "writing-box",
      // the pen on the box leaves the focus, and the caret, in the answer
      onPointerDown.preventDefault --> (_ => ()),
      onMouseDown.preventDefault --> (_ => ()),
      PenStrokes.guide,
      svg.g(
        svg.cls := "written",
        children <-- drawn.signal.map(_.map(PenStrokes.polyline)),
        child.maybe <-- drawing.signal.map(_.map(PenStrokes.polyline))
      ),
      PenStrokes(
        drawing,
        () => true,
        strokeEnded,
        started = () => {
          stopWaiting()
          unrecognised.set(false)
        }
      )
    ),
    child.maybe <-- unrecognised.signal.map(
      Option.when(_)(
        p(
          cls := "writing-message is-failed",
          Tr(
            "Not recognised as a kana: finish it, erase a stroke, or take it all the same.",
            "Pas reconnu comme un kana : termine-le, efface un trait, ou passe au suivant quand même."
          )
        )
      )
    ),
    onUnmountCallback(_ => stopWaiting())
  )
}

object KanaPad {

  /** What a character written is recognised among. */
  enum Asked {
    case KanaOf(script: Script)
    case Kanji(among: List[String])
  }

  /** A character written: its strokes, and the kana it may be, closest first.
    */
  final case class Written(
      strokes: List[List[DrawnPoint]],
      candidates: List[String]
  )

  /** How long the pen rests before what is drawn is taken as a character, in
    * milliseconds: longer than a pause between two strokes of a kana.
    */
  val restDelay: Double = 900

  private val candidates = 4
}
