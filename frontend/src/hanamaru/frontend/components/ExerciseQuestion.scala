package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.questions.QuestionContext

import com.raquo.laminar.api.L.*

/** A question, the same in every exercise: asked (`asking`, given the way to
  * send its answer, which says whether it was taken), its answer taken once,
  * however given (typed, drawn, "I don't know"), and judged (`judge`), the
  * question left shown while it is; the judging failed, asked again, the reason
  * said; then its result (`judged`), built once the verdict is in, `onVerdict`
  * told first. What the tutor is told (`told`): the question, then its answer
  * and verdict.
  */
class ExerciseQuestion[A, V](
    bus: AppBus,
    asking: (A => Boolean) => ExerciseStep,
    judge: A => EventStream[AppResult[V]],
    judged: (A, V) => ExerciseStep,
    told: Option[(A, V)] => Option[QuestionContext],
    onVerdict: (A, V) => Unit = (_: A, _: V) => ()
) extends ExerciseStep {

  private enum State {
    case Open(failure: Option[String])
    case Judging(answer: A)
    case Judged(answer: A, verdict: V)
  }

  private val state = Var[State](State.Open(None))
  private val answers = EventBus[A]()

  // taken at once, not once the event is through, as a Var would be: two
  // answers in the same event are one
  private var open = true

  private def send(answer: A): Boolean =
    if (open) {
      open = false
      state.set(State.Judging(answer))
      answers.writer.onNext(answer)
      true
    } else false

  private val question = asking(send)

  private val verdict: Signal[Option[(A, V)]] = state.signal.map {
    case State.Judged(answer, verdict) => Some(answer -> verdict)
    case _                             => None
  }.distinct

  private val steps = StepsOf(
    verdict.map(
      _.fold[ExerciseStep](question)((answer, verdict) =>
        judged(answer, verdict)
      )
    )
  )

  val actions: Signal[ExerciseFrame.Actions] = state.signal
    .map {
      case State.Judging(_) => true
      case _                => false
    }
    .distinct
    .flatMapSwitch(judging =>
      if (judging)
        Val(ExerciseFrame.Actions.Waiting(Tr("Checking…", "Correction…")))
      else steps.actions
    )

  override lazy val node: HtmlElement = div(
    cls := "exercise-question",
    cls("is-judging") <-- state.signal.map {
      case State.Judging(_) => true
      case _                => false
    },
    TutorContext(bus, verdict.map(told)).node,
    answers.events.flatMapSwitch(answer => judge(answer).map(answer -> _)) --> {
      case (answer, Right(verdict)) =>
        onVerdict(answer, verdict)
        state.set(State.Judged(answer, verdict))
      case (_, Left(reason)) =>
        open = true
        state.set(State.Open(Some(reason)))
    },
    steps.node,
    child.maybe <-- state.signal.map {
      case State.Open(failure) =>
        failure.map(reason => p(cls := "is-failed", reason))
      case _ => None
    }
  )
}
