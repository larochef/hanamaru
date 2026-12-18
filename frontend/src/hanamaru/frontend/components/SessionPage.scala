package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.*
import hanamaru.shared.kana.{Kana, Script}
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.session.*
import hanamaru.shared.writing.{WritingAttempt, WritingStep}

import scala.scalajs.js

import com.raquo.laminar.api.L.*

/** An Express session: the time available and the context declared, then the
  * exercises the server plans one after the other, in a series as every other
  * ([[ExerciseSeries]]), each answer's result shown, until the time is up or
  * the learner stops; then what it did: the kana read and written, how many
  * right and missed, those to go over, the new ones.
  */
class SessionPage(bus: AppBus) extends ReactiveElement {
  private val durations = List(10, 15, 20)

  private val minutes = Var(10)
  private val stylus = Var(true)
  private val script = Var(Option.empty[Script])
  // the series shown, else the form that starts it
  private val shown = Var(false)
  private val starts = EventBus[Unit]()
  private val leaving = EventBus[Unit]()

  // the session as the server said it last: its next exercise, its end
  private val session = Var(Option.empty[SessionState])
  // the kana read and written so far
  private val readCount = Var(0)
  private val writtenCount = Var(0)

  private def kanaOf(character: String): Kana =
    Kana.find(character).getOrElse(throw IllegalStateException(character))

  private def answered(
      answer: SessionAnswer
  ): EventStream[AppResult[SessionState]] =
    session
      .now()
      .fold(EventStream.empty)(now =>
        bus.request(AppCommand.AnswerSession(now.id, answer)) {
          case AppEvent.SessionUpdated(state) => state
        }
      )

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
      onClick --> { _ =>
        shown.set(true)
        starts.writer.onNext(())
      }
    )
  )

  private def remaining(endsAt: Long): String = {
    val minutesLeft = ((endsAt - js.Date.now()) / 60000).ceil.toLong
    if (minutesLeft <= 0) Tr("Time is up", "Temps écoulé")
    else Tr(s"$minutesLeft min left", s"Encore $minutesLeft min")
  }

  // a kana to go over, with what was answered
  private def toGoOver(
      kana: Kana,
      review: AnswerReview,
      yours: String
  ): HtmlElement = div(
    cls := "summary-row",
    cls := ExerciseFrame.verdictClass(review.judgement),
    span(cls := "summary-sign", ExerciseFrame.sign(review.judgement)),
    span(cls := "summary-word", lang := "ja", kana.character),
    span(kana.romaji),
    span(cls := "summary-yours", yours)
  )

  private def result(
      review: AnswerReview,
      body: HtmlElement,
      turn: ExerciseSeries.Turn[SessionExercise]
  ): ExerciseStep = StepOf(
    body,
    Val(ExerciseFrame.Actions.Judged(review.judgement, () => turn.next(), Nil))
  )

  // a kana shown, its reading typed in romaji
  private def reading(
      kana: Kana,
      turn: ExerciseSeries.Turn[SessionExercise]
  ): ExerciseStep = {
    val about = QuestionContext(
      AskedFrom.Exercise,
      task = Some(s"Read the kana ${kana.character}, in romaji")
    )
    def correction(answer: SessionAnswer, review: AnswerReview) =
      about.copy(
        from = AskedFrom.Correction,
        answer = typedOf(answer),
        verdict = Some(AnswerResult.told(review))
      )
    ExerciseQuestion[SessionAnswer, SessionState](
      bus,
      send => {
        val shownAt = js.Date.now()
        def answer(typed: Option[String]) =
          SessionAnswer.Reading(kana.character, typed, js.Date.now() - shownAt)
        AnswerForm(
          AnswerTextField(AnswerTextField.Kind.Romaji),
          typed => send(answer(Some(typed.trim))),
          () => send(answer(None)),
          cls := "reading-question",
          p(
            cls := "placement-prompt",
            Tr("How is it read?", "Comment se lit-il ?")
          ),
          span(cls := "placement-kana", lang := "ja", kana.character)
        )
      },
      answered,
      (answer, state) =>
        state.lastReading.fold(StepOf(div(), Val(ExerciseFrame.Actions.None))) {
          last =>
            result(
              last.review,
              AnswerResult(
                bus,
                last.review,
                span(lang := "ja", kana.character),
                Nil,
                correction(answer, last.review)
              ).node,
              turn
            )
        },
      {
        case Some((answer, state)) =>
          state.lastReading.map(last => correction(answer, last.review))
        case None => Some(about)
      },
      (answer, state) => {
        session.set(Some(state))
        readCount.update(_ + 1)
        state.lastReading.foreach(last =>
          turn.judged(
            last.review.judgement,
            Option.when(last.review.judgement != Judgement.Right)(
              toGoOver(kana, last.review, yours(answer))
            )
          )
        )
      }
    )
  }

  private def typedOf(answer: SessionAnswer): Option[String] = answer match {
    case SessionAnswer.Reading(_, typed, _) => typed.filter(_.nonEmpty)
    case SessionAnswer.Writing(_)           => None
  }

  // what was answered, in a few words
  private def yours(answer: SessionAnswer): String = answer match {
    case SessionAnswer.Writing(attempt) if !attempt.forgotten =>
      Tr("written wrong", "mal écrit")
    case _ =>
      typedOf(answer).fold(Tr("“I don't know”", "« je ne sais pas »"))(typed =>
        Tr(s"you answered: $typed", s"tu as répondu : $typed")
      )
  }

  // a reading given, its kana written from memory: its result shown; not
  // remembered, shown and written again, kept as missed
  private def writing(
      kana: Kana,
      turn: ExerciseSeries.Turn[SessionExercise]
  ): ExerciseStep = {
    val about = QuestionContext(
      AskedFrom.Correction,
      task = Some(
        s"Write the kana ${kana.character} (${kana.romaji}) from memory"
      )
    )
    def attemptOf(answer: SessionAnswer): Option[WritingAttempt] =
      answer match {
        case SessionAnswer.Writing(attempt) => Some(attempt)
        case SessionAnswer.Reading(_, _, _) => None
      }
    def reviewOf(attempt: WritingAttempt): AnswerReview =
      DrawnReviews.review(attempt)
    ExerciseQuestion[SessionAnswer, SessionState](
      bus,
      send => fromMemory(kana, attempt => send(SessionAnswer.Writing(attempt))),
      answered,
      (answer, _) =>
        attemptOf(answer).fold(StepOf(div(), Val(ExerciseFrame.Actions.None))) {
          attempt =>
            if (attempt.forgotten)
              Relearn(bus, kana.character, () => turn.next())
            else
              result(
                reviewOf(attempt),
                AnswerResult(
                  bus,
                  reviewOf(attempt),
                  KanaReading(kana, "placement-reading"),
                  List(attempt),
                  about.copy(verdict =
                    Some(AnswerResult.told(reviewOf(attempt)))
                  )
                ).node,
                turn
              )
        },
      {
        case Some((answer, _)) =>
          attemptOf(answer).map(attempt =>
            about.copy(verdict = Some(AnswerResult.told(reviewOf(attempt))))
          )
        case None => None
      },
      (answer, state) => {
        session.set(Some(state))
        writtenCount.update(_ + 1)
        attemptOf(answer).foreach { attempt =>
          val review = reviewOf(attempt)
          val judgement =
            if (attempt.forgotten) Judgement.Wrong else review.judgement
          turn.judged(
            judgement,
            Option.when(judgement != Judgement.Right)(
              toGoOver(kana, review, yours(answer))
            )
          )
        }
      }
    )
  }

  private def fromMemory(
      kana: Kana,
      written: WritingAttempt => Boolean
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
          exercise.node.amend(exercise.attempts --> (written(_))),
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

  // a kana new: shown, then asked as every kana is
  private def introduced(
      kana: Kana,
      withStylus: Boolean,
      turn: ExerciseSeries.Turn[SessionExercise]
  ): ExerciseStep = {
    val asked = Var(false)
    StepsOf(asked.signal.map { now =>
      if (!now) NewKanaLesson(bus, kana, withStylus, () => asked.set(true))
      else if (withStylus) writing(kana, turn)
      else reading(kana, turn)
    })
  }

  private val plan = new ExerciseSeries.Plan[SessionExercise] {

    def load: EventStream[AppResult[List[SessionExercise]]] =
      bus
        .request(
          AppCommand.StartSession(
            SessionStart(minutes.now(), stylus.now(), script.now())
          )
        ) { case AppEvent.SessionUpdated(state) => state }
        .map(_.map { state =>
          session.set(Some(state))
          state.exercise.toList
        })

    override def started(tasks: List[SessionExercise]): Unit = {
      readCount.set(0)
      writtenCount.set(0)
    }

    def exercise(
        task: SessionExercise,
        turn: ExerciseSeries.Turn[SessionExercise]
    ): ExerciseStep = task match {
      case SessionExercise.Reading(character) =>
        reading(kanaOf(character), turn)
      case SessionExercise.Writing(character) =>
        writing(kanaOf(character), turn)
      case SessionExercise.NewKana(character, withStylus) =>
        introduced(kanaOf(character), withStylus, turn)
    }

    // the next exercise, as the server said with the last answer: none, the
    // time is up
    override def open: Boolean = true

    override def written: EventStream[AppResult[Option[SessionExercise]]] =
      EventStream.fromValue(Right(session.now().flatMap(_.exercise)))

    override def keeps: Boolean = true

    override def kept: EventStream[AppResult[Unit]] =
      session.now().fold(EventStream.fromValue(Right(()))) { now =>
        bus.request(AppCommand.EndSession(now.id)) {
          case AppEvent.SessionUpdated(state) => session.set(Some(state))
        }
      }

    def overSaid: String = Tr("Session over", "Séance terminée")

    override def summarised: Modifier[HtmlElement] =
      List[Modifier[HtmlElement]](
        p(
          cls := "summary-done",
          Tr(
            s"${readCount.now()} kana read, ${writtenCount.now()} written",
            s"${readCount.now()} kana lus, ${writtenCount.now()} écrits"
          )
        ),
        session
          .now()
          .map(_.summary.introduced)
          .filter(_.nonEmpty)
          .map(introduced =>
            p(
              Tr("New kana: ", "Nouveaux kana : "),
              span(lang := "ja", introduced.mkString(" "))
            )
          )
      )

    def after(again: () => Unit): List[ExerciseFrame.Action] = List(
      ExerciseFrame.Action(
        Tr("See the chart", "Voir le tableau"),
        () => bus.send(AppCommand.ShowPage(Page.Chart)),
        ExerciseFrame.Emphasis.Plain
      ),
      ExerciseFrame.Action(
        Tr("Another session", "Nouvelle séance"),
        () => shown.set(false),
        ExerciseFrame.Emphasis.Plain
      ),
      ExerciseFrame.Action(
        Tr("Back to today", "Retour à Aujourd'hui"),
        () => bus.send(AppCommand.ShowPage(Page.Home)),
        ExerciseFrame.Emphasis.Primary
      )
    )
  }

  private val series = ExerciseSeries(bus, starts.events, plan)

  // how long is left, said every 15 seconds
  private val where: Signal[String] = series.over
    .combineWith(session.signal)
    .flatMapSwitch {
      case (false, Some(now)) =>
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
    bus.events.events.collect { case AppEvent.PageShown(Page.Session) =>
      false
    } --> shown.writer,
    child.maybe <-- shown.signal.map(now =>
      Option.when(!now)(
        div(h1(Tr("Express session", "Séance express")), startForm)
      )
    ),
    div(
      hidden <-- shown.signal.map(!_),
      ExerciseFrame(where, series, Some(() => leaving.writer.onNext(()))).node
    ),
    // left under way, the session ends, its summary shown; else the page
    // starts again
    leaving.events --> (_ => if (!series.stop()) shown.set(false))
  )
}
