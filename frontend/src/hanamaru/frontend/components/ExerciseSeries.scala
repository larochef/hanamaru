package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.Judgement

import com.raquo.laminar.api.L.*

/** A series of exercises, the same wherever it is (a lesson's, words, kana and
  * kanji, a free practice): its tasks loaded each time `starts` fires, then
  * asked one after the other, each its exercise as the series says (`plan`,
  * [[ExerciseSeries.Plan]]), which tells how it went ([[ExerciseSeries.Turn]]):
  * counted once judged, then on to the next, the task perhaps asked again a few
  * exercises later; open, the next task is written as the learner goes on, till
  * they stop. Once over, the series is kept as the plan says, then what it came
  * to: how many right, nearly and missed, the answers to go over, and what may
  * follow it.
  */
class ExerciseSeries[T](
    bus: AppBus,
    starts: EventStream[Unit],
    plan: ExerciseSeries.Plan[T]
) extends ExerciseRun {
  import ExerciseSeries.*

  private enum Phase {
    case Loading, Asking, Writing, Keeping, Over
    case Failed(reason: String, retried: Phase)
  }

  // the series in one value: set one after the other, each change would make
  // a view, and the bottom bar could keep the actions of one no longer shown
  final private case class State(
      tasks: List[T],
      // each exercise's own, for a turn to be taken once
      serial: Int,
      phase: Phase,
      right: Int,
      near: Int,
      missed: Int,
      // the counted exercises gone past, and whether the one under way is
      // judged
      passed: Int,
      judged: Boolean,
      toGoOver: List[HtmlElement]
  )

  private val state = Var(
    State(Nil, 0, Phase.Loading, 0, 0, 0, 0, judged = false, Nil)
  )
  private val loads = EventBus[Unit]()
  private val writes = EventBus[Unit]()
  private val keeps = EventBus[Unit]()

  private def moved(phase: Phase): Unit =
    state.update(now => now.copy(serial = now.serial + 1, phase = phase))

  // A Var set while an event is handled takes its value once the event is
  // through: each change is an update of the value it is then, and what to ask
  // the server for is told from the change, not read back.

  // no task left: another written, the series open, else kept, then over
  private def ending: Phase =
    if (plan.open) Phase.Writing else stopping

  private def stopping: Phase =
    if (plan.keeps) Phase.Keeping else Phase.Over

  // what a phase asks the server for
  private def asked(phase: Phase): Unit = phase match {
    case Phase.Loading => loads.writer.onNext(())
    case Phase.Writing => writes.writer.onNext(())
    case Phase.Keeping => keeps.writer.onNext(())
    case _             => ()
  }

  private def started(tasks: List[T]): Unit = {
    plan.started(tasks)
    val phase = if (tasks.isEmpty) ending else Phase.Asking
    state.update(now =>
      State(tasks, now.serial + 1, phase, 0, 0, 0, 0, judged = false, Nil)
    )
    asked(phase)
  }

  private def judged(
      serial: Int,
      judgement: Judgement,
      toGoOver: Option[HtmlElement]
  ): Unit = state.update(now =>
    if (now.serial != serial || now.judged) now
    else
      now.copy(
        right = now.right + (if (judgement == Judgement.Right) 1 else 0),
        near = now.near + (if (judgement == Judgement.Nearly) 1 else 0),
        missed = now.missed + (if (judgement == Judgement.Wrong) 1 else 0),
        judged = true,
        toGoOver = now.toGoOver ++ toGoOver
      )
  )

  // the tasks once the one under way is done
  private def remaining(
      tasks: List[T],
      back: Option[(Int, T)],
      dropping: T => Boolean
  ): List[T] = {
    val left = tasks.drop(1).filterNot(dropping)
    back.fold(left)((after, task) =>
      left.patch(after.min(left.size), List(task), 0)
    )
  }

  private def next(
      serial: Int,
      back: Option[(Int, T)],
      dropping: T => Boolean
  ): Unit =
    if (state.now().serial == serial) {
      val phase =
        if (remaining(state.now().tasks, back, dropping).isEmpty) ending
        else Phase.Asking
      state.update(now =>
        now.copy(
          tasks = remaining(now.tasks, back, dropping),
          serial = now.serial + 1,
          phase = phase,
          passed = now.passed + now.tasks.headOption.count(plan.counted),
          judged = false
        )
      )
      asked(phase)
    }

  // the task under way asked anew, as it is now, neither counted nor passed
  private def again(serial: Int): Unit =
    state.update(now =>
      if (now.serial != serial) now
      else now.copy(serial = now.serial + 1, judged = false)
    )

  private def stop(serial: Int): Unit =
    if (state.now().serial == serial) { val _ = stop() }

  /** The series over now, kept as its plan says, if it is under way: whether it
    * was.
    */
  def stop(): Boolean = {
    val underWay =
      state.now().phase == Phase.Asking || state.now().phase == Phase.Writing
    if (underWay) {
      moved(stopping)
      asked(stopping)
    }
    underWay
  }

  private def retried(phase: Phase): Unit = {
    moved(phase)
    asked(phase)
  }

  private def waiting(what: String): ExerciseStep =
    StepOf(div(), Val(ExerciseFrame.Actions.Waiting(what)))

  private def count(kind: String, said: String, counted: Int): HtmlElement =
    div(
      cls := kind,
      span(cls := "summary-count", counted.toString),
      said
    )

  private def summary(now: State): ExerciseStep = StepOf(
    div(
      cls := "run-summary",
      h2(cls := "summary-title", plan.overSaid),
      div(
        cls := "summary-score",
        count("is-right", Tr("right", "justes"), now.right),
        Option.when(now.near > 0)(
          count("is-near", Tr("nearly", "presque"), now.near)
        ),
        count("is-wrong", plan.missedSaid, now.missed)
      ),
      plan.summarised,
      Option.when(now.toGoOver.nonEmpty)(
        div(
          p(cls := "frame-label", Tr("To go over", "À revoir")),
          div(cls := "summary-rows", now.toGoOver)
        )
      )
    ),
    Val(
      ExerciseFrame.Actions.Choosing(
        plan.after(() => retried(Phase.Loading))
      )
    )
  )

  private def failed(reason: String, retried: Phase): ExerciseStep = StepOf(
    p(cls := "error", reason),
    Val(
      ExerciseFrame.Actions.Choosing(
        List(
          ExerciseFrame.Action(
            Tr("Try again", "Réessayer"),
            () => this.retried(retried),
            ExerciseFrame.Emphasis.Primary
          )
        )
      )
    )
  )

  private def shown(now: State): ExerciseStep = now.phase match {
    case Phase.Loading => waiting(plan.loadingSaid)
    case Phase.Writing =>
      waiting(
        Tr(
          "The tutor writes the next sentence…",
          "Le tuteur écrit la phrase suivante…"
        )
      )
    case Phase.Keeping => waiting("…")
    case Phase.Asking  =>
      now.tasks.headOption.fold(waiting("…"))(task =>
        plan.exercise(
          task,
          Turn(
            (judgement, toGoOver) => judged(now.serial, judgement, toGoOver),
            (back, dropping) => next(now.serial, back, dropping),
            () => again(now.serial),
            () => stop(now.serial)
          )
        )
      )
    case Phase.Over                    => summary(now)
    case Phase.Failed(reason, retried) => failed(reason, retried)
  }

  // each exercise's step built once
  private val steps = StepsOf(
    state.signal.distinctBy(now => (now.serial, now.phase)).map(shown)
  )

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  val progress: Signal[ExerciseFrame.Progress] = state.signal.map { now =>
    val shownNow = now.passed + (if (now.judged) 1 else 0)
    now.phase match {
      case Phase.Loading  => ExerciseFrame.Progress.Unknown
      case _ if plan.open =>
        ExerciseFrame.Progress.Open(now.passed + 1)
      case _ =>
        val left = now.tasks.count(plan.counted) - (if (now.judged) 1 else 0)
        ExerciseFrame.Progress.Counted(shownNow, shownNow + left.max(0))
    }
  }

  val over: Signal[Boolean] = state.signal.map(_.phase == Phase.Over).distinct

  /** Each time a series is over. */
  val finished: EventStream[Unit] = over.changes.filter(identity).mapTo(())

  override lazy val node: HtmlElement = div(
    cls := "exercise-series",
    plan.binders,
    EventStream
      .merge(starts, loads.events)
      .flatMapSwitch(_ => plan.load) --> {
      case Right(tasks) => started(tasks)
      case Left(reason) => moved(Phase.Failed(reason, Phase.Loading))
    },
    writes.events.flatMapSwitch(_ => plan.written) --> {
      case Right(None)       => val _ = stop()
      case Right(Some(task)) =>
        state.update(now =>
          now.copy(
            tasks = List(task),
            serial = now.serial + 1,
            phase = Phase.Asking
          )
        )
      case Left(reason) => moved(Phase.Failed(reason, Phase.Writing))
    },
    keeps.events.flatMapSwitch(_ => plan.kept) --> {
      case Right(_)     => moved(Phase.Over)
      case Left(reason) => moved(Phase.Failed(reason, Phase.Keeping))
    },
    steps.node
  )
}

object ExerciseSeries {

  /** How a task's exercise tells the series how it went: `judged`, counted
    * (once), with its line among the answers to go over, if any; `next`, on to
    * the next task (once), a task put back so many exercises later (`back`),
    * the tasks `dropping` says taken away; `again`, the same task asked anew,
    * as it is now, neither counted nor passed; `stop`, the series over now.
    */
  final class Turn[T](
      counting: (Judgement, Option[HtmlElement]) => Unit,
      moving: (Option[(Int, T)], T => Boolean) => Unit,
      anew: () => Unit,
      stopping: () => Unit
  ) {

    def judged(
        judgement: Judgement,
        toGoOver: Option[HtmlElement] = None
    ): Unit = counting(judgement, toGoOver)

    def next(
        back: Option[(Int, T)] = None,
        dropping: T => Boolean = (_: T) => false
    ): Unit = moving(back, dropping)

    def again(): Unit = anew()

    def stop(): Unit = stopping()
  }

  /** What a series is made of, and what is done with it. */
  trait Plan[T] {

    /** Its tasks, loaded each time it starts. */
    def load: EventStream[AppResult[List[T]]]

    /** Told of the tasks loaded, before the first is asked. */
    def started(tasks: List[T]): Unit = ()

    /** A task's exercise, telling `turn` how it went. */
    def exercise(task: T, turn: Turn[T]): ExerciseStep

    /** Whether a task counts in how far the series is: a word only shown does
      * not.
      */
    def counted(task: T): Boolean = true

    /** Whether it goes on as long as the learner wishes, each task written as
      * the one before is answered (`written`).
      */
    def open: Boolean = false

    /** The next task, the series open; none, it is over. */
    def written: EventStream[AppResult[Option[T]]] = EventStream.empty

    /** Whether, once over, it is kept (`kept`). */
    def keeps: Boolean = false

    /** The series kept, once over. */
    def kept: EventStream[AppResult[Unit]] = EventStream.empty

    /** What is waited for while its tasks load. */
    def loadingSaid: String = "…"

    /** Its summary's title. */
    def overSaid: String

    /** What its summary says besides how many were right and missed. */
    def summarised: Modifier[HtmlElement] = emptyMod

    /** The answers missed, in a word. */
    def missedSaid: String = Tr("missed", "ratés")

    /** What may follow it, once over: `again`, another series. */
    def after(again: () => Unit): List[ExerciseFrame.Action]

    /** What it listens to while shown. */
    def binders: Modifier[HtmlElement] = emptyMod
  }
}
