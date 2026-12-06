package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.shared.writing.*

import com.raquo.laminar.api.L.*

/** A character written with the stylus. Guided, over its faint model, each
  * stroke is judged as it ends: a wrong one is said, erased, and drawn again.
  * From memory, in an empty box, the learner writes the whole character as they
  * think it goes, then says it is done, and only then is it corrected (shown
  * here when `showCorrection`, else left to the page). Written in the box the
  * answers are written in ([[WritingBox]]), its whole drawing taken at once.
  * Each attempt ended comes out of `attempts`: what becomes of it is for the
  * page to say; under it, what follows it (`end`).
  */
class WritingExercise(
    character: CharacterStrokes,
    step: WritingStep,
    end: DrawingEnd,
    showCorrection: Boolean = true,
    canForget: Boolean = false
) extends ReactiveElement {
  private val guided = step == WritingStep.Guided
  private val model =
    character.strokes.map(stroke => SvgPath.points(stroke.path))

  // guided: the strokes accepted; from memory: every stroke drawn
  private val accepted = Var(List.empty[List[DrawnPoint]])
  private val corrected = Var(Option.empty[WritingAttempt])
  private val judged = Var(List.empty[JudgedStroke])

  /** The last wrong stroke: which stroke was expected, and why it was refused.
    */
  private val refused = Var(Option.empty[(Int, StrokeVerdict)])
  private val ended = Var(false)
  private val attemptsEnded = EventBus[WritingAttempt]()

  val attempts: EventStream[WritingAttempt] = attemptsEnded.events
  // A Var set while an event is handled takes its value once the event is
  // through: new values are worked out here before they are set.
  private def strokeEnded(points: List[DrawnPoint]): Unit = {
    val line = points.map(_.point)
    if (!guided) {
      accepted.set(accepted.now() :+ points)
    } else {
      val expected = accepted.now().size
      val judgement = StrokeMatcher.judge(line, model, expected)
      val judgedSoFar =
        judged.now() :+ JudgedStroke(points, expected, judgement)
      judged.set(judgedSoFar)
      if (judgement.verdict == StrokeVerdict.Accepted) {
        val acceptedSoFar = accepted.now() :+ points
        accepted.set(acceptedSoFar)
        refused.set(None)
        if (acceptedSoFar.size == model.size) {
          ended.set(true)
          record(judgedSoFar, completed = true)
        }
      } else {
        refused.set(Some(expected -> judgement.verdict))
      }
    }
  }

  private def record(strokes: List[JudgedStroke], completed: Boolean): Unit =
    attemptsEnded.writer.onNext(
      WritingAttempt(character.character, step, strokes, completed, model.size)
    )

  // from memory: the character written as it stands, corrected
  private def finish(): Unit = {
    val attempt =
      WritingCorrection.attempt(character.character, accepted.now(), model)
    ended.set(true)
    corrected.set(Some(attempt))
    attemptsEnded.writer.onNext(attempt)
  }

  // from memory: not remembered, said so rather than guessed; the strokes
  // drawn till then kept
  private def forget(): Unit = {
    ended.set(true)
    attemptsEnded.writer.onNext(
      WritingCorrection
        .attempt(character.character, accepted.now(), model)
        .copy(forgotten = true)
    )
  }

  private def restart(): Unit = {
    if (guided && !ended.now() && judged.now().nonEmpty) {
      record(judged.now(), completed = false)
    }
    accepted.set(Nil)
    corrected.set(None)
    judged.set(Nil)
    refused.set(None)
    ended.set(false)
  }

  // the stroke that was expected, drawn from its start, so its direction shows
  private def expectedStroke(index: Int): SvgElement = svg.g(
    svg.cls := "expected",
    svg.path(svg.d := character.strokes(index).path, svg.pathLength := "1")
  )

  // guided, the last stroke taken away drops its judgement too, the
  // refused ones before it kept
  private def undo(): Unit = {
    if (guided) {
      val strokes = judged.now()
      val last = strokes.lastIndexWhere(
        _.judgement.verdict == StrokeVerdict.Accepted
      )
      if (last >= 0) judged.set(strokes.patch(last, Nil, 1))
      refused.set(None)
    }
    accepted.update(_.dropRight(1))
  }

  // the drawing rubbed out, not ended: guided, what was judged stays, as when
  // a stroke is refused
  private def rubbedOut(): Unit = {
    accepted.set(Nil)
    refused.set(None)
  }

  private def box: HtmlElement = WritingBox(
    StrokeBox(
      accepted.signal,
      () => !ended.now(),
      strokeEnded,
      under = Option
        .when(guided)(
          svg.g(
            svg.cls := "model",
            character.strokes.map(stroke => svg.path(svg.d := stroke.path))
          )
        )
        .toList,
      over = List(
        child.maybe <-- refused.signal.map(
          _.map((index, _) => expectedStroke(index))
        )
      )
    ).node,
    WritingBox.Drawing(
      accepted.signal
        .combineWith(ended.signal)
        .map((strokes, isEnded) => strokes.nonEmpty && !isEnded),
      () => undo(),
      () => rubbedOut()
    ),
    WritingBox.Taking.Whole
  ).node

  private def refusal(index: Int, verdict: StrokeVerdict): String = {
    val number = index + 1
    verdict match {
      case StrokeVerdict.WrongDirection =>
        Tr(
          s"Stroke $number goes the other way.",
          s"Le trait $number va dans l'autre sens."
        )
      case StrokeVerdict.WrongOrder(drawn) =>
        Tr(
          s"That is stroke $drawn: stroke $number comes first.",
          s"C'est le trait $drawn : le trait $number vient avant."
        )
      case StrokeVerdict.Misdrawn | StrokeVerdict.Accepted =>
        Tr(
          s"That is not stroke $number.",
          s"Ce n'est pas le trait $number."
        )
    }
  }

  private val message: Signal[Option[HtmlElement]] =
    refused.signal.combineWith(ended.signal).map {
      case (_, true) if accepted.now().size == model.size =>
        Some(
          p(
            cls := "writing-message is-done",
            Tr("Well written!", "Bien écrit !")
          )
        )
      case (Some((index, verdict)), isEnded) =>
        val next =
          if (isEnded) {
            Tr(" It is shown in red.", " Il est montré en rouge.")
          } else {
            Tr(" Draw it again.", " Recommence-le.")
          }
        Some(
          p(cls := "writing-message is-failed", refusal(index, verdict) + next)
        )
      case _ => None
    }

  // from memory, the end of the answer, as every answer's ([[AnswerActions]])
  // when it may be forgotten
  private def freeControls: HtmlElement = {
    val ready = accepted.signal
      .combineWith(ended.signal)
      .map((strokes, isEnded) => strokes.nonEmpty && !isEnded)
    if (canForget)
      AnswerActions(() => forget(), Some(() => finish()), ready).node
    else
      div(
        cls := "writing-controls",
        button(
          cls := "primary",
          Tr("Done", "Terminé"),
          disabled <-- ready.map(!_),
          onClick --> (_ => finish())
        )
      )
  }

  override lazy val node: HtmlElement = div(
    cls := "writing-exercise",
    child <-- corrected.signal.map {
      case Some(attempt) if showCorrection =>
        CorrectionView(character, attempt).node
      case _ => div(box)
    },
    Option.when(!guided)(
      child.maybe <-- ended.signal.map(isEnded =>
        Option.unless(isEnded)(freeControls)
      )
    ),
    Option.when(guided)(child.maybe <-- message),
    ending
  )

  private def startAgain: HtmlElement = button(
    typ := "button",
    cls := "replay",
    Tr("Start again", "Recommencer"),
    onClick --> (_ => restart())
  )

  // started again once it is ended: till then, the box's frame rubs it out
  private def ending: Modifier[HtmlElement] = end match {
    case DrawingEnd.Done       => emptyMod
    case DrawingEnd.StartAgain =>
      child.maybe <-- ended.signal.map(Option.when(_)(startAgain))
    case DrawingEnd.GoOnAnyTime(go) =>
      child <-- ended.signal.map(isEnded =>
        ContinueButton(go, Option.when(isEnded)(startAgain)).node
      )
    case DrawingEnd.GoOnOnceWritten(go) =>
      child.maybe <-- ended.signal.map(
        Option.when(_)(ContinueButton(go, startAgain).node)
      )
  }
}
