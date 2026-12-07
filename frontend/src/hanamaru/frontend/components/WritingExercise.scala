package hanamaru.frontend.components

import hanamaru.frontend.components.KanaInput.Mode
import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.AppBus
import hanamaru.shared.kana.{Kana, Script}
import hanamaru.shared.writing.*

import com.raquo.laminar.api.L.*

/** A character written with the stylus. Guided, over its faint model, each
  * stroke is judged as it ends: a wrong one is said, erased, and drawn again,
  * in the box the answers are written in ([[WritingBox]]). From memory, it is
  * written as every answer is ([[AnswerPanel]]), a word of one character: the
  * learner writes it as they think it goes, then gives it, and only then is it
  * corrected (shown here when `showCorrection`, else left to the page); they
  * may say they do not remember when `forgetting` offers it. Each attempt ended
  * comes out of `attempts`: what becomes of it is for the page to say; in its
  * actions, what follows it (`end`).
  */
class WritingExercise(
    bus: AppBus,
    character: CharacterStrokes,
    step: WritingStep,
    end: DrawingEnd,
    showCorrection: Boolean = true,
    forgetting: AnswerPanel.Forgetting = AnswerPanel.Forgetting.Not
) extends ExerciseStep {
  private val guided = step == WritingStep.Guided
  private val model =
    character.strokes.map(stroke => SvgPath.points(stroke.path))

  // guided: the strokes accepted
  private val accepted = Var(List.empty[List[DrawnPoint]])
  private val corrected = Var(Option.empty[WritingAttempt])
  private val judged = Var(List.empty[JudgedStroke])
  // from memory, each start its own answer
  private val rounds = Var(0)

  /** The last wrong stroke: which stroke was expected, and why it was refused.
    */
  private val refused = Var(Option.empty[(Int, StrokeVerdict)])
  private val ended = Var(false)
  private val attemptsEnded = EventBus[WritingAttempt]()

  val attempts: EventStream[WritingAttempt] = attemptsEnded.events
  // A Var set while an event is handled takes its value once the event is
  // through: new values are worked out here before they are set.
  private def strokeEnded(points: List[DrawnPoint]): Unit = {
    val expected = accepted.now().size
    val judgement = StrokeMatcher.judge(points.map(_.point), model, expected)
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

  private def record(strokes: List[JudgedStroke], completed: Boolean): Unit =
    attemptsEnded.writer.onNext(
      WritingAttempt(character.character, step, strokes, completed, model.size)
    )

  // from memory: the character as written, corrected; or not remembered,
  // said so rather than guessed, what was drawn till then kept
  private def answered(drawn: AnswerPanel.Drawn): Unit = {
    val attempt = drawn match {
      case AnswerPanel.Drawn.Written(_, characters) =>
        characters.headOption.getOrElse(notDrawn)
      case AnswerPanel.Drawn.Forgotten(_, characters) =>
        characters.headOption.getOrElse(notDrawn).copy(forgotten = true)
    }
    ended.set(true)
    drawn match {
      case AnswerPanel.Drawn.Written(_, _)   => corrected.set(Some(attempt))
      case AnswerPanel.Drawn.Forgotten(_, _) => ()
    }
    attemptsEnded.writer.onNext(attempt)
  }

  private def notDrawn: WritingAttempt =
    WritingCorrection.attempt(character.character, Nil, model)

  private def restart(): Unit = {
    if (guided && !ended.now() && judged.now().nonEmpty) {
      record(judged.now(), completed = false)
    }
    accepted.set(Nil)
    corrected.set(None)
    judged.set(Nil)
    refused.set(None)
    ended.set(false)
    rounds.update(_ + 1)
  }

  // the stroke that was expected, drawn from its start, so its direction shows
  private def expectedStroke(index: Int): SvgElement = svg.g(
    svg.cls := "expected",
    svg.path(svg.d := character.strokes(index).path, svg.pathLength := "1")
  )

  // the last stroke taken away drops its judgement too, the refused ones
  // before it kept
  private def undo(): Unit = {
    val strokes = judged.now()
    val last = strokes.lastIndexWhere(
      _.judgement.verdict == StrokeVerdict.Accepted
    )
    if (last >= 0) judged.set(strokes.patch(last, Nil, 1))
    refused.set(None)
    accepted.update(_.dropRight(1))
  }

  // the drawing rubbed out, not ended: what was judged stays, as when a
  // stroke is refused
  private def rubbedOut(): Unit = {
    accepted.set(Nil)
    refused.set(None)
  }

  private def guidedBox: HtmlElement = WritingBox(
    StrokeBox(
      accepted.signal,
      () => !ended.now(),
      strokeEnded,
      under = List(
        svg.g(
          svg.cls := "model",
          character.strokes.map(stroke => svg.path(svg.d := stroke.path))
        )
      ),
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

  // the script the character is written in, the box recognising it in
  private def script: Mode =
    Kana.find(character.character).map(_.script) match {
      case Some(Script.Hiragana) => Mode.Hiragana
      case Some(Script.Katakana) => Mode.Katakana
      case None                  => Mode.Kanji
    }

  // from memory, a new answer each time it is started again
  private val panel: Signal[AnswerPanel] = rounds.signal.map(_ =>
    AnswerPanel(
      bus,
      Var(true),
      Var(script),
      Set(script),
      AnswerPanel.Entry.Drawn(
        Map(script -> character.character),
        AnswerPanel.Keyboard.Never,
        forgetting,
        answered
      )
    )
  )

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

  val actions: Signal[ExerciseFrame.Actions] =
    if (guided)
      ended.signal.map(DrawingEnd.actions(end, () => restart(), _))
    else
      ended.signal.flatMapSwitch(isEnded =>
        if (isEnded) Val(DrawingEnd.actions(end, () => restart(), ended = true))
        else panel.flatMapSwitch(_.actions)
      )

  override lazy val node: HtmlElement = div(
    cls := "writing-exercise",
    if (guided)
      Seq(
        child <-- corrected.signal.map {
          case Some(attempt) if showCorrection =>
            CorrectionView(character, attempt).node
          case _ => div(guidedBox)
        },
        child.maybe <-- message
      )
    else
      // kept as it is once given
      child <-- panel
        .combineWith(corrected.signal.map(_.filter(_ => showCorrection)))
        .map {
          case (_, Some(attempt)) => CorrectionView(character, attempt).node
          case (answering, _)     => answering.node
        }
  )
}
