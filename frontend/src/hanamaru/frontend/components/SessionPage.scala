package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.DrawnReviews
import hanamaru.shared.kana.{Kana, Script}
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.session.*
import hanamaru.shared.writing.{WritingAttempt, WritingStep}

import scala.scalajs.js

import com.raquo.laminar.api.L.*

/** An Express session: the time available and the context declared, then the
  * exercises the server plans one after the other, until the time is up or the
  * learner stops; then what it did.
  */
class SessionPage(bus: AppBus) extends ReactiveElement {
  private val durations = List(10, 15, 20)

  private val minutes = Var(10)
  private val stylus = Var(true)
  private val script = Var(Option.empty[Script])
  private val startedAgain = EventBus[Unit]()
  private val leaving = EventBus[Unit]()

  private val state: Signal[Option[SessionState]] = EventStream
    .merge(
      bus.events.events.collect {
        case AppEvent.PageShown(Page.Session) => None
        case AppEvent.SessionUpdated(state)   => Some(state)
      },
      startedAgain.events.mapTo(None)
    )
    .startWith(None)

  private val failure: Signal[Option[String]] = bus.events.events
    .collect {
      case AppEvent.RequestFailed(
            _: AppCommand.StartSession | _: AppCommand.AnswerSession |
            _: AppCommand.EndSession,
            reason
          ) =>
        Some(reason)
      case AppEvent.SessionUpdated(_) => None
    }
    .startWith(None)

  private def answer(session: Long, sessionAnswer: SessionAnswer): Unit =
    bus.send(AppCommand.AnswerSession(session, sessionAnswer))

  private def kanaOf(character: String): Kana =
    Kana.find(character).getOrElse(throw IllegalStateException(character))

  private def startForm: HtmlElement = div(
    cls := "session-start",
    p(Tr("How much time do you have?", "Combien de temps as-tu ?")),
    div(
      cls := "step-tabs",
      durations.map(each =>
        button(
          cls("is-selected") <-- minutes.signal.map(_ == each),
          s"$each min",
          onClick.mapTo(each) --> minutes.writer
        )
      )
    ),
    p(Tr("Which kana?", "Quels kana ?")),
    div(
      cls := "step-tabs",
      List(
        None -> Tr("Both", "Les deux"),
        Some(Script.Hiragana) -> "Hiragana",
        Some(Script.Katakana) -> "Katakana"
      ).map((each, name) =>
        button(
          cls("is-selected") <-- script.signal.map(_ == each),
          name,
          onClick.mapTo(each) --> script.writer
        )
      )
    ),
    label(
      cls := "session-context",
      input(
        typ := "checkbox",
        checked <-- stylus.signal,
        onInput.mapToChecked --> stylus.writer
      ),
      Tr("The stylus is at hand", "J'ai le stylet sous la main")
    ),
    p(
      cls := "placement-prompt",
      Tr(
        "The reviews due come first, then a few new kana if there is time left.",
        "Les révisions dues d'abord, puis quelques nouveaux kana s'il reste du temps."
      )
    ),
    button(
      cls := "primary",
      Tr("Start", "Commencer"),
      onClick --> (_ =>
        bus.send(
          AppCommand.StartSession(
            SessionStart(minutes.now(), stylus.now(), script.now())
          )
        )
      )
    )
  )

  // the reading just given, judged: a line, the session going on at once
  private def lastReading(state: SessionState): Option[HtmlElement] =
    state.lastReading.map(last =>
      p(
        cls := "session-last",
        cls := ExerciseFrame.verdictClass(last.review.judgement),
        span(cls := "summary-sign", ExerciseFrame.sign(last.review.judgement)),
        " ",
        span(lang := "ja", last.character),
        if (last.correct) s" : ${last.romaji}"
        else Tr(s" is read ${last.romaji}", s" se lit ${last.romaji}")
      )
    )

  private def remaining(endsAt: Long): String = {
    val minutesLeft = ((endsAt - js.Date.now()) / 60000).ceil.toLong
    if (minutesLeft <= 0) Tr("Time is up", "Temps écoulé")
    else Tr(s"$minutesLeft min left", s"Encore $minutesLeft min")
  }

  private def reading(session: Long, kana: Kana): ExerciseStep = {
    val question = ReadingQuestion(kana)
    StepOf(
      question.node.amend(
        question.answers.map(reading =>
          SessionAnswer.Reading(kana.character, reading.typed, reading.millis)
        ) --> (answer(session, _))
      ),
      question.actions
    )
  }

  private enum Written {
    case Writing
    case Done(attempt: WritingAttempt)
    case Forgotten(attempt: WritingAttempt)
  }

  // written from memory, its result shown before the answer is sent; not
  // remembered, shown and written again first, kept as missed
  private def writing(session: Long, kana: Kana): ExerciseStep = {
    val written = Var[Written](Written.Writing)
    StepsOf(written.signal.map {
      case Written.Writing       => fromMemory(kana, written.writer)
      case Written.Done(attempt) =>
        val review = DrawnReviews.review(attempt)
        StepOf(
          AnswerResult(
            bus,
            review,
            KanaReading(kana, "placement-reading"),
            List(attempt),
            QuestionContext(
              AskedFrom.Correction,
              task = Some(
                s"Write the kana ${kana.character} (${kana.romaji}) from memory"
              ),
              verdict = Some(AnswerResult.told(review))
            )
          ).node,
          Val(
            ExerciseFrame.Actions.Judged(
              review.judgement,
              () => answer(session, SessionAnswer.Writing(attempt)),
              Nil
            )
          )
        )
      case Written.Forgotten(attempt) =>
        Relearn(
          bus,
          kana.character,
          () => answer(session, SessionAnswer.Writing(attempt))
        )
    })
  }

  private def fromMemory(
      kana: Kana,
      written: Observer[Written]
  ): ExerciseStep = {
    val writing = StrokesStep(
      bus,
      kana.character,
      strokes => {
        val exercise = WritingExercise(
          bus,
          strokes,
          WritingStep.FromMemory,
          end = DrawingEnd.Done,
          showCorrection = false,
          forgetting = AnswerPanel.Forgetting.Offered
        )
        StepOf(
          exercise.node.amend(
            exercise.attempts.map(attempt =>
              if (attempt.forgotten) Written.Forgotten(attempt)
              else Written.Done(attempt)
            ) --> written
          ),
          exercise.actions
        )
      }
    )
    StepOf(
      div(
        p(
          cls := "placement-prompt",
          Tr(
            s"Write from memory, in ${KanaReading.scriptName(kana.script)}:",
            s"Écris de mémoire, en ${KanaReading.scriptName(kana.script)} :"
          )
        ),
        KanaReading(kana, "placement-reading"),
        writing.node
      ),
      writing.actions
    )
  }

  private def underWay(
      state: SessionState,
      exercise: SessionExercise
  ): ExerciseStep = {
    val step = exercise match {
      case SessionExercise.Reading(character) =>
        reading(state.id, kanaOf(character))
      case SessionExercise.Writing(character) =>
        writing(state.id, kanaOf(character))
      case SessionExercise.NewKana(character, withStylus) =>
        NewKanaLesson(bus, state.id, kanaOf(character), withStylus)
    }
    StepOf(div(lastReading(state), step.node), step.actions)
  }

  private def summary(state: SessionState): ExerciseStep = StepOf(
    div(
      cls := "run-summary",
      h2(cls := "summary-title", Tr("Session over", "Séance terminée")),
      lastReading(state),
      div(
        cls := "summary-score",
        div(
          span(cls := "summary-count", state.summary.reviewed.toString),
          Tr("reviews", "révisions")
        ),
        div(
          cls := "is-right",
          span(cls := "summary-count", state.summary.right.toString),
          Tr("right", "réussies")
        )
      ),
      Option.when(state.summary.introduced.nonEmpty)(
        p(
          Tr("New kana: ", "Nouveaux kana : "),
          span(lang := "ja", state.summary.introduced.mkString(" "))
        )
      )
    ),
    Val(
      ExerciseFrame.Actions.Choosing(
        List(
          ExerciseFrame.Action(
            Tr("See the chart", "Voir le tableau"),
            () => bus.send(AppCommand.ShowPage(Page.Chart)),
            ExerciseFrame.Emphasis.Plain
          ),
          ExerciseFrame.Action(
            Tr("Another session", "Nouvelle séance"),
            () => startedAgain.writer.onNext(()),
            ExerciseFrame.Emphasis.Plain
          ),
          ExerciseFrame.Action(
            Tr("Back to today", "Retour à Aujourd'hui"),
            () => bus.send(AppCommand.ShowPage(Page.Home)),
            ExerciseFrame.Emphasis.Primary
          )
        )
      )
    )
  )

  // the session under way, each exercise built once, then its summary
  private val run = RunOf(
    StepsOf(
      state.map {
        case Some(now) =>
          now.exercise.fold(summary(now))(underWay(now, _))
        case None => StepOf(div(), Val(ExerciseFrame.Actions.None))
      }
    ),
    state.map(
      _.fold(ExerciseFrame.Progress.Unknown)(now =>
        ExerciseFrame.Progress.Open(now.summary.reviewed + 1)
      )
    ),
    state.map(_.forall(_.exercise.isEmpty))
  )

  // how long is left, said every 15 seconds
  private val where: Signal[String] = state
    .flatMapSwitch {
      case Some(now) if now.exercise.nonEmpty =>
        EventStream
          .periodic(15000)
          .map(_ =>
            s"${Tr("Express session", "Séance express")} · ${remaining(now.endsAt)}"
          )
          .toSignal(Tr("Express session", "Séance express"))
      case _ => Val(Tr("Express session", "Séance express"))
    }

  override lazy val node: HtmlElement = div(
    cls := "session-page",
    child.maybe <-- failure.map(_.map(reason => p(cls := "is-failed", reason))),
    child.maybe <-- state.map(now =>
      Option.when(now.isEmpty)(
        div(h1(Tr("Express session", "Séance express")), startForm)
      )
    ),
    div(
      hidden <-- state.map(_.isEmpty),
      ExerciseFrame(
        where,
        run,
        Some(() => leaving.writer.onNext(()))
      ).node
    ),
    // left under way, the session ends; over, the page starts again
    leaving.events.sample(state) --> {
      case Some(now) if now.exercise.nonEmpty =>
        bus.send(AppCommand.EndSession(now.id))
      case _ => startedAgain.writer.onNext(())
    }
  )
}
