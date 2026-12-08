package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.characters.{CharacterExercise, CharactersOf}
import hanamaru.shared.kana.Kana

import com.raquo.laminar.api.L.*

/** A lesson session's kana and kanji, as the server planned them, one exercise
  * after the other ([[KanaExerciseView]], [[KanjiExerciseView]]). Once all are
  * done, `goOn` leads on; gone over out of turn (not My lesson's), another
  * series may be asked for.
  */
class CharacterPractice(
    bus: AppBus,
    goOn: () => Unit,
    of: CharactersOf = CharactersOf.MyLesson
) extends ExerciseRun {

  private val nexts = EventBus[Unit]()
  private val again = EventBus[Unit]()

  private type Series = Option[(AppResult[List[CharacterExercise]], Int)]

  // the series and the exercise at, in one value: changed one after the
  // other, each change makes a view, and the bottom bar may keep the actions
  // of one no longer shown
  private val series: Signal[Series] =
    EventStream
      .merge(
        EventStream
          .merge(EventStream.fromValue(()), again.events)
          .flatMapSwitch(_ =>
            bus.request(AppCommand.LoadCharacterPractice(of)) {
              case AppEvent.CharacterPracticeLoaded(`of`, exercises) =>
                exercises
            }
          )
          .map(loaded => (_: Series) => Some(loaded -> 0)),
        nexts.events.mapTo((now: Series) =>
          now.map((loaded, index) => loaded -> (index + 1))
        )
      )
      .scanLeft[Series](None)((now, move) => move(now))

  private def exerciseView(exercise: CharacterExercise): ExerciseStep = {
    val next = () => nexts.writer.onNext(())
    exercise match {
      case CharacterExercise.Kana(character, asked, isNew, inWord) =>
        Kana
          .find(character)
          .fold[ExerciseStep](failed(character))(kana =>
            KanaExerciseView(bus, kana, asked, isNew, inWord, next)
          )
      case CharacterExercise.Kanji(kanji) =>
        KanjiExerciseView(bus, kanji, next)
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

  private def failed(reason: String): ExerciseStep =
    StepOf(p(cls := "is-failed", reason), Val(ExerciseFrame.Actions.None))

  private def finished(total: Int): ExerciseStep = StepOf(
    div(
      cls := "run-summary",
      h2(
        cls := "summary-title",
        Tr("Kana and kanji done", "Kana et kanji terminés")
      ),
      p(
        Tr(
          s"$total exercises, each kept as a review.",
          s"$total exercices, chacun gardé comme une révision."
        )
      )
    ),
    Val(
      ExerciseFrame.Actions.Choosing(
        // gone over out of turn: as many series as the learner wants
        Option
          .when(of != CharactersOf.MyLesson)(
            ExerciseFrame.Action(
              Tr("Another series", "Nouvelle série"),
              () => again.writer.onNext(()),
              ExerciseFrame.Emphasis.Plain
            )
          )
          .toList :+ ExerciseFrame.Action(
          Tr("Continue", "Continuer"),
          () => goOn(),
          ExerciseFrame.Emphasis.Primary
        )
      )
    )
  )

  private val steps = StepsOf(
    series.map {
      case None =>
        StepOf(p(cls := "in-english", "…"), Val(ExerciseFrame.Actions.None))
      case Some((Left(reason), _))   => failed(reason)
      case Some((Right(all), index)) =>
        all.lift(index).fold(finished(all.size))(exerciseView)
    }
  )

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  val progress: Signal[ExerciseFrame.Progress] = series.map {
    case Some((Right(all), index)) =>
      ExerciseFrame.Progress.Counted(index.min(all.size), all.size)
    case _ => ExerciseFrame.Progress.Unknown
  }

  val over: Signal[Boolean] = series.map {
    case Some((Right(all), index)) => index >= all.size
    case _                         => false
  }

  override lazy val node: HtmlElement =
    div(cls := "kanji-practice", steps.node)
}
