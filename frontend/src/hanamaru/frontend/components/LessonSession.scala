package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.characters.CharactersOf
import hanamaru.shared.lessons.*
import hanamaru.shared.vocabulary.SeriesOf

import com.raquo.laminar.api.L.*

/** A session on the unit under way, in My lesson's pop-in: the grammar points
  * due for review, each practised in its exercises; a series of words, the
  * unit's new ones among them; then the unit's lesson, read, then practised,
  * when it was never learned; then the kana and kanji due, and the unit's new
  * ones; then what was done, and where the unit stands: acquired, the choice to
  * move on to the next unit or to go on with this one, each starting a session
  * again. Planned once shown. A run of exercises, each step's own shown as it
  * goes, `where` the learner is in it.
  */
class LessonSession(bus: AppBus) extends ExerciseRun {

  private enum Step {
    case Review(point: GrammarPoint)
    case Series(of: SeriesOf, inKanji: List[String])
    case Learn(point: GrammarPoint)
    case Characters(of: CharactersOf)
  }

  // a session again: going on with an acquired unit
  private val again = EventBus[Unit]()

  // a plan come, or a step gone on to: one change, so that a plan never
  // meets the step of the one before
  private enum Change {
    case Planned(steps: AppResult[List[Step]])
    case Moved(to: Int)
  }

  private val moves = EventBus[Int]()

  // planned once shown, and again once moved on from a unit or going on with
  // it, from its first step
  private val state: Signal[(Option[AppResult[List[Step]]], Int)] =
    EventStream
      .merge(
        EventStream
          .merge(
            EventStream.fromValue(()),
            again.events,
            bus.events.events.collect { case AppEvent.UnitMovedOn(_) => () }
          )
          .flatMapSwitch(_ =>
            bus.request(AppCommand.LoadLessonPlan) {
              case AppEvent.LessonPlanLoaded(plan) =>
                plan.reviews.map(Step.Review(_)) ++
                  plan.series.map(Step.Series(_, plan.inKanji)) ++
                  plan.next.map(Step.Learn(_)) ++
                  plan.characters.map(Step.Characters(_))
            }
          )
          .map(Change.Planned(_)),
        moves.events.map(Change.Moved(_))
      )
      .scanLeft((Option.empty[AppResult[List[Step]]], 0)) {
        case (_, Change.Planned(steps))     => (Some(steps), 0)
        case ((steps, _), Change.Moved(to)) => (steps, to)
      }

  // a step left aside: under the step, apart from its own actions
  private def skip(label: String, goOn: () => Unit): HtmlElement = div(
    cls := "step-skip",
    button(cls := "link", label, onClick --> (_ => goOn()))
  )

  private def nothing(body: HtmlElement): ExerciseStep =
    StepOf(body, Val(ExerciseFrame.Actions.None))

  private def stepView(step: Step, index: Int): ExerciseStep = {
    val goOn = () => moves.writer.onNext(index + 1)
    step match {
      case Step.Review(point) =>
        val exercises =
          LessonExercises(bus, ExercisesOf.Lesson(point.id), Some(goOn))
        StepOf(
          div(
            h2(cls := "session-step-title", point.title),
            exercises.node,
            skip(Tr("Skip this review", "Passer cette révision"), goOn)
          ),
          exercises.actions
        ).asRunOf(exercises)
      case Step.Series(of, inKanji) =>
        val series =
          VocabularySeries(bus, EventStream.fromValue(()), of, Some(goOn))
        StepOf(
          div(
            // the known words whose kanji are now all written
            Option.when(inKanji.nonEmpty)(
              div(
                cls := "in-kanji-now",
                h3(Tr("Words to write in kanji", "Mots à écrire en kanji")),
                p(
                  Tr(
                    "You now write all the kanji of these words you know:",
                    "Tu sais maintenant écrire tous les kanji de ces mots que tu connais :"
                  ),
                  " ",
                  span(lang := "ja", inKanji.mkString("、"))
                )
              )
            ),
            series.node,
            skip(Tr("Skip the words", "Passer les mots"), goOn)
          ),
          series.actions
        ).asRunOf(series)
      case Step.Characters(of) =>
        val characters = CharacterPractice(bus, goOn, of)
        StepOf(
          div(
            characters.node,
            skip(
              Tr("Skip the kana and kanji", "Passer les kana et kanji"),
              goOn
            )
          ),
          characters.actions
        ).asRunOf(characters)
      case Step.Learn(point) => learn(point, goOn)
    }
  }

  // a new lesson: read, then practised
  private def learn(point: GrammarPoint, goOn: () => Unit): ExerciseStep = {
    val practising = Var(false)
    val lesson = bus.request(AppCommand.LoadLesson(point.id)) {
      case AppEvent.LessonLoaded(lesson) if lesson.point.id == point.id =>
        lesson
    }
    StepsOf(practising.signal.map { now =>
      if (now) {
        val exercises =
          LessonExercises(bus, ExercisesOf.Lesson(point.id), Some(goOn))
        StepOf(
          div(h2(cls := "session-step-title", point.title), exercises.node),
          exercises.actions
        ).asRunOf(exercises)
      } else
        StepOf(
          div(
            child <-- lesson.map {
              case Right(loaded) =>
                LessonView(bus, loaded, LessonView.Exercises.InSession).node
              case Left(reason) => p(cls := "error", reason)
            }
          ),
          Val(
            ExerciseFrame.Actions.Choosing(
              List(
                ExerciseFrame.Action(
                  Tr("Skip the lesson", "Passer la leçon"),
                  goOn,
                  ExerciseFrame.Emphasis.Plain
                ),
                ExerciseFrame.Action(
                  Tr("Practise", "S'exercer"),
                  () => practising.set(true),
                  ExerciseFrame.Emphasis.Primary
                )
              )
            )
          )
        )
    })
  }

  // the unit as the session left it: acquired, the choice to move on
  private def acquired: HtmlElement = div(
    child.maybe <-- bus
      .request(AppCommand.LoadUnit) { case AppEvent.UnitLoaded(unit) => unit }
      .map(
        _.toOption.flatten
          .flatMap(_.onward)
          .map(onward =>
            UnitAcquired(
              bus,
              onward,
              button(
                Tr("Go on with this unit", "Continuer sur cette unité"),
                onClick --> (_ => again.writer.onNext(()))
              )
            ).node
          )
      )
  )

  private def summary(steps: List[Step]): ExerciseStep = StepOf(
    div(
      cls := "run-summary",
      acquired,
      h2(cls := "summary-title", Tr("Session over", "Séance terminée")),
      if (steps.isEmpty)
        p(
          Tr(
            "Nothing to review or practise, and every lesson is learned.",
            "Rien à réviser ni à pratiquer, et toutes les leçons sont apprises."
          )
        )
      else
        div(
          cls := "summary-rows",
          steps.map(step =>
            div(
              // done or skipped alike: the plan, as it went
              cls := "summary-row",
              span(cls := "summary-sign", "·"),
              span(step match {
                case Step.Review(point) =>
                  Tr("Review: ", "Révision : ") + point.title
                case Step.Series(_, _) =>
                  Tr("A series of words", "Une série de mots")
                case Step.Learn(point) =>
                  Tr("Lesson: ", "Leçon : ") + point.title
                case Step.Characters(_) =>
                  Tr("Kana and kanji", "Des kana et kanji")
              })
            )
          )
        )
    ),
    Val(
      ExerciseFrame.Actions.Choosing(
        List(
          ExerciseFrame.Action(
            Tr("Another session", "Une autre séance"),
            () => again.writer.onNext(()),
            ExerciseFrame.Emphasis.Primary
          )
        )
      )
    )
  )

  // each step built once, the plan as it was then
  private val current: Signal[ExerciseStep] =
    state.map {
      case (None, _) =>
        nothing(p(cls := "in-english", Tr("Planning…", "Préparation…")))
      case (Some(Left(reason)), _)     => nothing(p(cls := "error", reason))
      case (Some(Right(steps)), index) =>
        steps.lift(index).fold(summary(steps))(stepView(_, index))
    }

  private val steps = StepsOf(current)

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  // the step's own progress, when it is a run
  val progress: Signal[ExerciseFrame.Progress] = current.flatMapSwitch {
    case run: ExerciseRun => run.progress
    case _                => Val(ExerciseFrame.Progress.Unknown)
  }

  val over: Signal[Boolean] = state.map {
    case (Some(Right(steps)), index) => index >= steps.size
    case _                           => false
  }

  /** Where the learner is in the session: the step, of how many, and what it
    * is.
    */
  val where: Signal[String] = state.map {
    case (Some(Right(steps)), index) =>
      steps
        .lift(index)
        .fold(Tr("My lesson", "Ma leçon")) { step =>
          val what = step match {
            case Step.Review(_)     => Tr("a review", "une révision")
            case Step.Series(_, _)  => Tr("the words", "les mots")
            case Step.Learn(_)      => Tr("a new lesson", "une nouvelle leçon")
            case Step.Characters(_) => Tr("kana and kanji", "kana et kanji")
          }
          Tr(
            s"My lesson · step ${index + 1} of ${steps.size}: $what",
            s"Ma leçon · étape ${index + 1} sur ${steps.size} : $what"
          )
        }
    case _ => Tr("My lesson", "Ma leçon")
  }

  override lazy val node: HtmlElement =
    div(cls := "lesson-session", steps.node)
}
