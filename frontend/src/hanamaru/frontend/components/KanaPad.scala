package hanamaru.frontend.components

import hanamaru.frontend.model.PadTaking
import hanamaru.shared.kana.Script
import hanamaru.shared.writing.*

import scala.scalajs.js.timers.*

import com.raquo.laminar.api.L.*

/** Characters written one after the other with the stylus, in one box, each
  * recognised among what `asked` says (as it stands then): a kana, once the pen
  * rests a moment, among those of a script, taken as a character, out of
  * `written`, and the box cleared for the next one, a drawing far from any kana
  * left in the box, to be finished, erased or taken all the same (said by the
  * frame, [[taking]]); a kanji, among a few, once the pen rests and it looks
  * written to its end ([[CharacterRecognizer.finished]]), else when the learner
  * says it is written. Or, as the learner chooses ([[PadTaking]]), each only
  * when they say so. `strokes` are the characters'. Its controls are its
  * frame's ([[WritingBox]]).
  */
class KanaPad(strokes: List[CharacterStrokes], asked: () => KanaPad.Asked)
    extends ReactiveElement {
  import KanaPad.*

  private val recognisers = Script.values.toList
    .map(each => each -> CharacterRecognizer.ofKana(strokes, each))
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
  private val unrecognised = Var(false)
  private val taken = EventBus[Written]()
  private var resting = Option.empty[SetTimeoutHandle]

  val written: EventStream[Written] = taken.events

  /** The box emptied, what was drawn in it dropped. */
  def clear(): Unit = {
    stopWaiting()
    drawn.set(Nil)
    unrecognised.set(false)
  }

  /** How the box's frame takes what is drawn: each character recognised in
    * `recognised` (what `mode`, among `available`, says), a drawing not
    * recognised said there, in place of what it recognises, so that nothing
    * moves.
    */
  def taking(
      mode: Var[KanaInput.Mode],
      recognised: Signal[KanaInput.Mode],
      available: Set[KanaInput.Mode]
  ): WritingBox.Taking.Recognised = WritingBox.Taking.Recognised(
    mode,
    recognised,
    available,
    () => takeNow(),
    unrecognised.signal
  )

  /** What acts on what is drawn, from the box's frame. */
  val drawing: WritingBox.Drawing = WritingBox.Drawing(
    drawn.signal.map(_.nonEmpty),
    () => {
      stopWaiting()
      unrecognised.set(false)
      drawn.update(_.dropRight(1))
    },
    () => clear()
  )

  /** What is drawn taken as a character now, recognised or not. */
  def takeNow(): Unit = if (drawn.now().nonEmpty) take(anyway = true)

  /** What is drawn, if anything, as a character, the box cleared: given back at
    * once rather than through `written`, for an answer given with it.
    */
  def drawnNow(): Option[Written] = {
    stopWaiting()
    val strokesDrawn = drawn.now()
    Option.when(strokesDrawn.nonEmpty) {
      drawn.set(Nil)
      unrecognised.set(false)
      Written(
        strokesDrawn,
        recogniser
          .ranked(strokesDrawn.map(_.map(_.point)))
          .take(candidates)
          .map(_.character)
      )
    }
  }

  private def stopWaiting(): Unit = {
    resting.foreach(clearTimeout)
    resting = None
  }

  private def strokeEnded(points: List[DrawnPoint]): Unit = {
    drawn.update(_ :+ points)
    stopWaiting()
    if (PadTaking.chosen.now() == PadTaking.WhenPenRests) {
      resting = Some(setTimeout(restDelay)(take(anyway = false)))
    }
  }

  private def take(anyway: Boolean): Unit = {
    stopWaiting()
    val strokesDrawn = drawn.now()
    val points = strokesDrawn.map(_.map(_.point))
    val ranked = recogniser.ranked(points)
    def takeIt(): Unit = {
      drawn.set(Nil)
      unrecognised.set(false)
      taken.writer.onNext(
        Written(strokesDrawn, ranked.take(candidates).map(_.character))
      )
    }
    asked() match {
      // a kanji is taken once it looks written to its end, else left to be
      // written on, as the pen rests to think of the next strokes
      case Asked.Kanji(_) =>
        if (anyway) takeIt()
        else if (recogniser.finished(points).nonEmpty) takeIt()
        // nothing it could still become: said, to be taken all the same
        else if (strokesDrawn.size >= recogniser.mostStrokes)
          unrecognised.set(true)
      case Asked.KanaOf(_) =>
        ranked.headOption match {
          case Some(best)
              if anyway || best.distance <= CharacterRecognizer.recognisedWithin =>
            takeIt()
          case _ => unrecognised.set(strokesDrawn.nonEmpty)
        }
    }
  }

  override lazy val node: HtmlElement = div(
    cls := "kana-pad",
    // taken only when asked from now on: nothing taken by itself
    PadTaking.chosen.signal.changes.filter(_ == PadTaking.WhenAsked) --> (_ =>
      stopWaiting()
    ),
    StrokeBox(
      drawn.signal,
      () => true,
      strokeEnded,
      started = () => {
        stopWaiting()
        unrecognised.set(false)
      }
    ).node,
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
