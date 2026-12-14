package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.Judgement
import hanamaru.shared.characters.*
import hanamaru.shared.kana.Kana

import com.raquo.laminar.api.L.*

/** A lesson session's kana and kanji, as the server planned them, one exercise
  * after the other ([[KanaExerciseView]], [[KanjiExerciseView]]), in a series
  * as every other ([[ExerciseSeries]]). Once all are done, `goOn` leads on;
  * gone over out of turn (not My lesson's), another series may be asked for.
  */
class CharacterPractice(
    bus: AppBus,
    goOn: () => Unit,
    of: CharactersOf = CharactersOf.MyLesson
) extends ExerciseRun {

  private def judgement(result: CardResult): Judgement = result match {
    case CardResult.Right  => Judgement.Right
    case CardResult.Missed => Judgement.Wrong
  }

  private def exerciseView(
      exercise: CharacterExercise,
      turn: ExerciseSeries.Turn[CharacterExercise]
  ): ExerciseStep = {
    val next = () => turn.next()
    val answered = (result: CardResult) => turn.judged(judgement(result))
    exercise match {
      case CharacterExercise.Kana(character, asked, isNew, inWord) =>
        Kana
          .find(character)
          .fold[ExerciseStep](unknown(character, next))(kana =>
            KanaExerciseView(
              bus,
              kana,
              asked,
              isNew,
              inWord,
              next,
              answered = answered
            )
          )
      case CharacterExercise.Kanji(kanji) =>
        KanjiExerciseView(bus, kanji, next, answered = answered)
      // a focus within the series: its cards in it, its own end leading on,
      // said, as the series' frame does not
      case CharacterExercise.Focus(character) =>
        val focus = FocusView(bus, character, next)
        StepOf(
          div(
            p(
              cls := "in-english",
              Tr(s"Focus on $character", s"Focus sur $character")
            ),
            focus.node
          ),
          focus.actions
        )
    }
  }

  // a kana the page does not know: passed
  private def unknown(character: String, next: () => Unit): ExerciseStep =
    StepOf(
      p(cls := "is-failed", character),
      Val(
        ExerciseFrame.Actions.Choosing(
          List(
            ExerciseFrame.Action(
              Tr("Continue", "Continuer"),
              next,
              ExerciseFrame.Emphasis.Primary
            )
          )
        )
      )
    )

  private val plan = new ExerciseSeries.Plan[CharacterExercise] {

    def load: EventStream[AppResult[List[CharacterExercise]]] =
      bus.request(AppCommand.LoadCharacterPractice(of)) {
        case AppEvent.CharacterPracticeLoaded(`of`, exercises) => exercises
      }

    def exercise(
        task: CharacterExercise,
        turn: ExerciseSeries.Turn[CharacterExercise]
    ): ExerciseStep = exerciseView(task, turn)

    def overSaid: String = Tr("Kana and kanji done", "Kana et kanji terminés")

    def after(again: () => Unit): List[ExerciseFrame.Action] =
      // gone over out of turn: as many series as the learner wants
      Option
        .when(of != CharactersOf.MyLesson)(
          ExerciseFrame.Action(
            Tr("Another series", "Nouvelle série"),
            again,
            ExerciseFrame.Emphasis.Plain
          )
        )
        .toList :+ ExerciseFrame.Action(
        Tr("Continue", "Continuer"),
        () => goOn(),
        ExerciseFrame.Emphasis.Primary
      )
  }

  private val series = ExerciseSeries(bus, EventStream.fromValue(()), plan)

  val actions: Signal[ExerciseFrame.Actions] = series.actions

  val progress: Signal[ExerciseFrame.Progress] = series.progress

  val over: Signal[Boolean] = series.over

  override lazy val node: HtmlElement =
    div(cls := "kanji-practice", series.node)
}
