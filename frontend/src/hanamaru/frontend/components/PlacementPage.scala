package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.kana.Kana
import hanamaru.shared.placement.*
import hanamaru.shared.writing.{WritingAttempt, WritingStep}

import com.raquo.laminar.api.L.*

/** The kana placement test: what it is, its questions one by one, then what it
  * found, script by script.
  */
class PlacementPage(bus: AppBus) extends ReactiveElement {

  private val pageShown: EventStream[Unit] = bus.events.events.collect {
    case AppEvent.PageShown(Page.Placement) => ()
  }

  // loaded when the page is shown, then as each command moves it on
  private val loaded: EventStream[AppResult[PlacementState]] =
    pageShown.flatMapSwitch(_ =>
      bus.request(AppCommand.LoadPlacement) {
        case AppEvent.PlacementUpdated(state) => state
      }
    )

  private val state: Signal[Option[PlacementState]] =
    loaded.collect { case Right(state) => Some(state) }.startWith(None)

  private val failure: Signal[Option[String]] = EventStream
    .merge(
      loaded.collect { case Left(reason) => Some(reason) },
      bus.events.events.collect {
        case AppEvent.RequestFailed(
              AppCommand.StartPlacement | _: AppCommand.AnswerPlacement,
              reason
            ) =>
          Some(reason)
        case AppEvent.PlacementUpdated(_) => None
      }
    )
    .startWith(None)

  private def answer(placementAnswer: PlacementAnswer): Unit =
    bus.send(AppCommand.AnswerPlacement(placementAnswer))

  private def introduction: HtmlElement = div(
    p(
      Tr(
        "It finds what you already know of hiragana and katakana: you read each kana by typing its reading in romaji, and write a few of them with the stylus. It stops by itself when mistakes outweigh right answers. You can stop it and come back to it later.",
        "Il mesure ce que tu sais déjà des hiragana et des katakana : tu lis chaque kana en tapant sa lecture en romaji, et tu en écris quelques-uns au stylet. Il s'arrête de lui-même quand les erreurs l'emportent. Tu peux l'interrompre et le reprendre plus tard."
      )
    ),
    p(
      Tr(
        "What you get right is not trusted blindly: it comes back in a review in a week or so, to be confirmed.",
        "Ce que tu réussis n'est pas acquis d'office : il revient en révision d'ici une semaine environ, pour être confirmé."
      )
    ),
    button(
      cls := "primary",
      Tr("Start", "Commencer"),
      onClick.mapTo(AppCommand.StartPlacement) --> (bus.send(_))
    )
  )

  // the reading just given, judged: a line, the test going on at once
  private def lastReading(state: PlacementState): Option[HtmlElement] =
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

  private def reading(state: PlacementState, kana: Kana): ExerciseStep = {
    lazy val question: ReadingQuestion = ReadingQuestion(
      kana,
      button(
        cls := "link",
        Tr(
          s"I don't know the ${KanaReading.scriptName(kana.script)} at all",
          s"Je ne connais pas du tout les ${KanaReading.scriptName(kana.script)}"
        ),
        onClick --> { _ =>
          if (question.claimAnswer()) {
            answer(PlacementAnswer.SkipScript(kana.script))
          }
        }
      )
    )
    StepOf(
      div(
        cls := "placement-question",
        lastReading(state),
        question.node.amend(
          question.answers.map(reading =>
            PlacementAnswer
              .Reading(kana.character, reading.typed, reading.millis)
          ) --> (answer(_))
        )
      ),
      question.actions
    )
  }

  // written, corrected in place, then sent
  private def writing(kana: Kana): ExerciseStep = {
    val written = Var(Option.empty[WritingAttempt])
    val exercise = StrokesStep(
      bus,
      kana.character,
      strokes => {
        val writing = WritingExercise(
          bus,
          strokes,
          WritingStep.FromMemory,
          end = DrawingEnd.Done
        )
        StepOf(
          writing.node.amend(writing.attempts.map(Some(_)) --> written.writer),
          writing.actions
        )
      }
    )
    StepOf(
      div(
        cls := "placement-question",
        p(
          cls := "placement-prompt",
          Tr(
            s"Write from memory, in ${KanaReading.scriptName(kana.script)}:",
            s"Écris de mémoire, en ${KanaReading.scriptName(kana.script)} :"
          )
        ),
        KanaReading(kana, "placement-reading"),
        exercise.node
      ),
      written.signal.flatMapSwitch {
        case Some(attempt) =>
          Val(
            ExerciseFrame.Actions.Choosing(
              List(
                ExerciseFrame.Action(
                  Tr("Continue", "Continuer"),
                  () => answer(PlacementAnswer.Writing(attempt)),
                  ExerciseFrame.Emphasis.Primary
                )
              )
            )
          )
        case None => exercise.actions
      }
    )
  }

  private def question(
      state: PlacementState,
      asked: PlacementQuestion
  ): ExerciseStep =
    asked match {
      case PlacementQuestion.Reading(character) =>
        reading(
          state,
          Kana.find(character).getOrElse(throw IllegalStateException(character))
        )
      case PlacementQuestion.Writing(character) =>
        writing(
          Kana.find(character).getOrElse(throw IllegalStateException(character))
        )
    }

  private def scriptSummary(result: ScriptResult): HtmlElement = div(
    cls := "placement-result",
    h3(KanaReading.scriptName(result.script).capitalize),
    if (result.skipped) {
      p(
        Tr(
          "Not tested: to be learned from the start.",
          "Non testés : à apprendre depuis le début."
        )
      )
    } else {
      p(
        Tr(
          s"Read right: ${result.read} of ${result.readAsked}. Written right: ${result.written} of ${result.writtenAsked}.",
          s"Bien lus : ${result.read} sur ${result.readAsked}. Bien écrits : ${result.written} sur ${result.writtenAsked}."
        )
      )
    },
    Option.when(!result.skipped)(
      p(result.startAt match {
        case Some(character) =>
          span(
            Tr(
              "To learn from the row of ",
              "À apprendre à partir de la ligne de "
            ),
            span(lang := "ja", character),
            "."
          )
        case None =>
          span(
            Tr(
              "All known: the reviews will confirm it.",
              "Tout est connu : les révisions le confirmeront."
            )
          )
      })
    )
  )

  private def summary(state: PlacementState): ExerciseStep = StepOf(
    div(
      cls := "run-summary",
      h2(cls := "summary-title", Tr("The test is over", "Le test est terminé")),
      state.scripts.map(scriptSummary)
    ),
    Val(
      ExerciseFrame.Actions.Choosing(
        List(
          ExerciseFrame.Action(
            Tr("Take the test again", "Repasser le test"),
            () => bus.send(AppCommand.StartPlacement),
            ExerciseFrame.Emphasis.Plain
          ),
          ExerciseFrame.Action(
            Tr("See the chart", "Voir le tableau"),
            () => bus.send(AppCommand.ShowPage(Page.Chart)),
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

  private val started: Signal[Boolean] = state.map(_.exists(_.started))

  // the questions one by one, each built once, then the summary
  private val run = RunOf(
    StepsOf(state.map {
      case Some(now) if now.started =>
        now.question.fold(summary(now))(question(now, _))
      case _ => StepOf(div(), Val(ExerciseFrame.Actions.None))
    }),
    Val(ExerciseFrame.Progress.Unknown),
    state.map(_.forall(now => !now.started || now.question.isEmpty))
  )

  override lazy val node: HtmlElement = div(
    cls := "placement-page",
    child.maybe <-- failure.map(_.map(reason => p(cls := "is-failed", reason))),
    child.maybe <-- state.map {
      case None                      => Some(p(Tr("Loading…", "Chargement…")))
      case Some(now) if !now.started =>
        Some(
          div(
            h1(Tr("Kana placement test", "Test de placement des kana")),
            introduction
          )
        )
      case _ => None
    },
    div(
      hidden <-- started.map(!_),
      ExerciseFrame(
        Val(Tr("Kana placement test", "Test de placement des kana")),
        run,
        Some(() => bus.send(AppCommand.ShowPage(Page.Home)))
      ).node
    )
  )
}
