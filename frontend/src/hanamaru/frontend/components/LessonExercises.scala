package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.lessons.*
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.text.{KanjiShown, SentencePart}

import com.raquo.laminar.api.L.*

/** A lesson's exercises, one after the other: a sentence's particles typed, a
  * form chosen, a sentence translated from French, one's meaning given in
  * French, a kanji written; each judged by the code, else corrected by the
  * tutor (a meaning, the tutor away, by the learner), then the series recorded
  * as one review of the point (the kanji written are the kanji's reviews);
  * `onDone` offers to go on, in a session. Free ([[ExercisesOf.Free]]), they
  * start at once, are recorded as nothing, only counted, and come one by one,
  * each written by the tutor while the learner answers the one before, as long
  * as the learner goes on; a sentence may also be read, in kana. They start
  * once shown; each answer's result is shown as every answer's
  * ([[AnswerResult]]).
  */
class LessonExercises(
    bus: AppBus,
    of: ExercisesOf,
    onDone: Option[() => Unit] = None
) extends ExerciseRun {

  private enum Step {
    case Loading
    case Writing(index: Int)
    case Asking(index: Int)
    case Judging(index: Int)
    case Judged(index: Int, answer: String, verdict: ExerciseVerdict)
    case Done(right: Int, total: Int)
    case Failed(reason: String)
  }

  // exercises as they come, and the free practice
  final private case class Loaded(
      exercises: List[LessonExercise],
      practice: Option[Long]
  )

  private val step = Var[Step](Step.Loading)
  private val exercises = Var(List.empty[LessonExercise])
  private val practice = Var(Option.empty[Long])
  // the free practice's last exercise asked, as the server counts them: one
  // it wrote nothing for is passed
  private val asked = Var(0)
  private val toWrite = EventBus[(Long, Int)]()
  // how each exercise went, sent once all are done: the server counts them
  private val outcomes = Var(List.empty[ExerciseOutcome])
  private val finished = EventBus[ExercisesDone]()
  private val loads = EventBus[Unit]()
  private val answers = EventBus[ExerciseAnswer]()
  // sentences written with the stylus, besides the keyboard
  private val stylus = Var(true)

  // sent once: a second click, or Enter, while it is judged is let go
  private def submit(index: Int, answer: String): Unit =
    if (step.now() == Step.Asking(index)) {
      step.set(Step.Judging(index))
      answers.writer.onNext(ExerciseAnswer(exercises.now()(index), answer))
    }

  // how the exercise went kept, and all kept so far: a Var set while an event
  // is handled takes its value once the event is through
  private def kept(
      kind: ExerciseKind,
      right: Boolean
  ): List[ExerciseOutcome] = {
    val done = outcomes.now() :+ ExerciseOutcome(kind, right)
    outcomes.set(done)
    done
  }

  // the next exercise (free, once written), or the series recorded, with how
  // each went (`done`: kept in the same event, the Var not set yet)
  private def next(
      index: Int,
      done: List[ExerciseOutcome] = outcomes.now()
  ): Unit =
    // once: a second click on the way on would pass the next exercise
    if (!onExercise(index)) ()
    else if (index + 1 < exercises.now().size) {
      step.set(Step.Asking(index + 1))
    } else
      (of, practice.now()) match {
        case (ExercisesOf.Lesson(point), _) =>
          step.set(Step.Loading)
          finished.writer.onNext(ExercisesDone(point, done))
        case (ExercisesOf.Free(_), Some(id)) => writeNext(id)
        case (ExercisesOf.Free(_), None)     => stop()
      }

  // whether the exercise at `index` is the one asked or judged now
  private def onExercise(index: Int): Boolean = step.now() match {
    case Step.Asking(at)       => at == index
    case Step.Judged(at, _, _) => at == index
    case _                     => false
  }

  private def writeNext(id: Long): Unit = {
    val next = asked.now() + 1
    asked.set(next)
    step.set(Step.Writing(exercises.now().size))
    toWrite.writer.onNext(id -> next)
  }

  // a free practice left: only counted
  private def stop(): Unit = {
    val done = outcomes.now()
    step.set(Step.Done(done.count(_.right), done.size))
  }

  private def free: Boolean = of match {
    case ExercisesOf.Free(_)   => true
    case ExercisesOf.Lesson(_) => false
  }

  // the exercise under way, as the tutor is told it
  private def asking(exercise: LessonExercise): QuestionContext =
    QuestionContext(
      AskedFrom.Exercise,
      Some(exercise.point),
      Some(exercise.japanese),
      Some(exercise.french),
      task = Some(LessonExercises.taskSaid(exercise))
    )

  private def sentence(
      parts: List[SentencePart],
      blanked: Boolean
  ): HtmlElement = p(
    cls := "word-sentence",
    lang := "ja",
    parts.map(part =>
      span(
        cls("is-asked") := part.marked && !blanked,
        Option.when(part.spaceBefore)(" "),
        if (part.marked && blanked) span("＿＿") else PartText(part).node
      )
    )
  )

  // the sentence, each blank a kana field for its particle, typed or written
  // with the stylus in the blank chosen, the next one chosen once it is as
  // long as its particle; sent one per blank, spaced
  private def particlesAsked(
      index: Int,
      exercise: LessonExercise
  ): ExerciseStep = {
    // particles are written in hiragana, all blanks alike
    val mode = Var(KanaInput.Mode.Hiragana)
    val fields = exercise.parts
      .filter(_.marked)
      .map(_ =>
        KanaInput(
          mode,
          place = KanaInput.Place.InSentence,
          stylus = stylus.signal
        )
      )
    val current = Var(0)
    val lengths = exercise.parts.filter(_.marked).map(_.text.length)
    def typed = fields.map(_.value.filterNot(_.isWhitespace)).mkString(" ")
    val (shown, _) = exercise.parts.foldLeft(
      (List.empty[HtmlElement], fields.zipWithIndex)
    ) {
      case ((done, (field, blank) :: rest), part) if part.marked =>
        (
          done :+ span(
            Option.when(part.spaceBefore)(" "),
            field.node.amend(
              cls("is-current") <-- current.signal.map(_ == blank),
              field.focused.mapTo(blank) --> current.writer
            )
          ),
          rest
        )
      case ((done, left), part) =>
        (
          done :+ span(
            Option.when(part.spaceBefore)(" "),
            PartText(part).node
          ),
          left
        )
    }
    val panel = AnswerPanel(
      bus,
      stylus,
      mode,
      Set(KanaInput.Mode.Hiragana),
      AnswerPanel.Entry.Typed(
        () => fields(current.now()),
        p(cls := "word-sentence", lang := "ja", shown),
        // a blank written as long as its particle: on to the next one
        afterWriting = () => {
          val at = current.now()
          if (at + 1 < fields.size && fields(at).value.length >= lengths(at)) {
            current.set(at + 1)
            fields(at + 1).focus()
          }
        }
      )
    )
    // a blank at least filled
    val ready = Signal
      .combineSeq(fields.map(_.filled))
      .map(_.exists(identity))
    def answered(): Unit =
      if (fields.exists(_.value.trim.nonEmpty)) {
        panel.keep(typed.filterNot(_.isWhitespace))
        submit(index, typed)
      }
    StepOf(
      div(
        p(
          cls := "placement-prompt",
          if (fields.size == 1)
            Tr("Write the particle:", "Écris la particule :")
          else Tr("Write the particles:", "Écris les particules :")
        ),
        p(cls := "example-french", exercise.french),
        form(
          cls := "written-answer",
          onMountCallback(_ => fields.headOption.foreach(_.focus())),
          onSubmit.preventDefault --> (_ => answered()),
          panel.node
        )
      ),
      answering(
        () => submit(index, fields.map(_ => "").mkString(" ")),
        () => answered(),
        ready
      )
    )
  }

  // the actions of an exercise answered with the keyboard or the stylus
  // the answer sent once something is written (`ready`)
  private def answering(
      dontKnow: () => Unit,
      answer: () => Unit,
      ready: Signal[Boolean]
  ): Signal[ExerciseFrame.Actions] =
    Val(
      ExerciseFrame.Actions
        .Answering(AnswerActions.GiveUp.Offered(dontKnow), answer, ready)
    )

  private def asked(index: Int, exercise: LessonExercise): ExerciseStep =
    exercise.kind match {
      case ExerciseKind.Particle => particlesAsked(index, exercise)
      case ExerciseKind.Form     =>
        StepOf(
          div(
            p(cls := "placement-prompt", Tr("Which form?", "Quelle forme ?")),
            sentence(exercise.parts, blanked = true),
            p(cls := "example-french", exercise.french),
            div(
              cls := "exercise-choices",
              exercise.choices.map(choice =>
                button(
                  lang := "ja",
                  choice,
                  onClick --> (_ => submit(index, choice))
                )
              )
            )
          ),
          Val(
            ExerciseFrame.Actions.Choosing(
              List(
                ExerciseFrame.Action(
                  Tr("I don't know", "Je ne sais pas"),
                  () => submit(index, ""),
                  ExerciseFrame.Emphasis.Plain
                )
              )
            )
          )
        )
      case ExerciseKind.Meaning =>
        val meant = Var("")
        val field = input(
          cls := "meaning-input",
          placeholder := Tr("its meaning, in French", "son sens, en français"),
          autoComplete := "off",
          onMountFocus,
          onInput.mapToValue --> meant.writer
        )
        def answered(): Unit =
          if (field.ref.value.trim.nonEmpty) submit(index, field.ref.value)
        StepOf(
          div(
            p(
              cls := "placement-prompt",
              Tr("What does it mean?", "Que veut dire :")
            ),
            sentence(exercise.parts, blanked = false),
            form(
              onSubmit.preventDefault --> (_ => answered()),
              field
            )
          ),
          answering(
            () => submit(index, ""),
            () => answered(),
            meant.signal.map(_.trim.nonEmpty)
          )
        )
      case ExerciseKind.Reading =>
        val mode = Var(KanaInput.Mode.Hiragana)
        val field = KanaInput(mode, stylus = stylus.signal)
        val panel = AnswerPanel(
          bus,
          stylus,
          mode,
          Set(KanaInput.Mode.Hiragana, KanaInput.Mode.Katakana),
          AnswerPanel.Entry.Typed(() => field, field.node)
        )
        def answered(): Unit =
          if (field.value.trim.nonEmpty) {
            panel.keep(field.value)
            submit(index, field.value)
          }
        StepOf(
          div(
            p(
              cls := "placement-prompt",
              Tr("Read it, in kana:", "Lis-la, en kana :")
            ),
            sentence(exercise.parts, blanked = false),
            form(
              cls := "written-answer",
              onSubmit.preventDefault --> (_ => answered()),
              panel.node
            )
          ),
          answering(() => submit(index, ""), () => answered(), field.filled)
        )
      case ExerciseKind.KanjiWriting =>
        val writing = exercise.kanji.map(kanji =>
          KanjiExerciseView(
            bus,
            kanji,
            () => {
              next(index, kept(ExerciseKind.KanjiWriting, right = true))
            }
          )
        )
        StepOf(
          div(
            p(
              cls := "placement-prompt",
              Tr("A kanji to write, in:", "Un kanji à écrire, dans :")
            ),
            sentence(exercise.parts, blanked = false),
            p(cls := "example-french", exercise.french),
            writing.map(_.node)
          ),
          writing.fold(Val(ExerciseFrame.Actions.None))(_.actions)
        )
      case ExerciseKind.Translation =>
        val mode = Var(KanaInput.Mode.Hiragana)
        val field =
          KanaInput(mode, kanji = exercise.kanjiWritten, stylus = stylus.signal)
        val panel = AnswerPanel(
          bus,
          stylus,
          mode,
          Set(KanaInput.Mode.Hiragana, KanaInput.Mode.Katakana) ++
            Option.when(exercise.kanjiWritten.nonEmpty)(KanaInput.Mode.Kanji),
          AnswerPanel.Entry.Typed(() => field, field.node)
        )
        def answered(): Unit =
          if (field.value.trim.nonEmpty) {
            panel.keep(field.value)
            submit(index, field.value)
          }
        val inKatakana = exercise.wordsInKatakana
        StepOf(
          div(
            p(
              cls := "placement-prompt",
              if (exercise.kanjiWritten.isEmpty)
                Tr(
                  "Say it in Japanese, in kana:",
                  "Dis-le en japonais, en kana :"
                )
              else
                Tr(
                  "Say it in Japanese, with the kanji you write:",
                  "Dis-le en japonais, avec les kanji que tu sais écrire :"
                )
            ),
            div(cls := "series-meaning", exercise.french),
            p(
              cls := "expected-script",
              Tr("Written in ", "Écrit en "),
              span(cls := "script-name", "hiragana"),
              Option.when(inKatakana > 0)(
                List[Modifier[HtmlElement]](
                  if (inKatakana == 1)
                    Tr(", with one word in ", ", avec un mot en ")
                  else
                    Tr(
                      s", with $inKatakana words in ",
                      s", avec $inKatakana mots en "
                    ),
                  span(cls := "script-name", "katakana")
                )
              )
            ),
            form(
              cls := "written-answer",
              onSubmit.preventDefault --> (_ => answered()),
              panel.node
            )
          ),
          answering(() => submit(index, ""), () => answered(), field.filled)
        )
    }

  // the tutor away: the learner compares their meaning with the one expected
  private def selfGraded(
      index: Int,
      exercise: LessonExercise,
      answer: String
  ): ExerciseStep = StepOf(
    div(
      cls := "result-comparison",
      span(cls := "result-key", Tr("Asked", "Énoncé")),
      div(cls := "result-value", sentence(exercise.parts, blanked = false)),
      div(cls := "result-line"),
      span(cls := "result-key", Tr("Sent", "Envoyé")),
      div(cls := "result-value", answer),
      span(cls := "result-key", Tr("It means", "Elle veut dire")),
      div(cls := "result-value", exercise.french),
      p(
        cls := "in-english self-grade-note",
        Tr(
          "The tutor is away: say whether your meaning is the same.",
          "Le tuteur est absent : dis si ton sens est le même."
        )
      )
    ),
    Val(
      ExerciseFrame.Actions.Choosing(
        List(
          ExerciseFrame.Action(
            Tr("Not quite", "Pas tout à fait"),
            () => next(index, kept(exercise.kind, right = false)),
            ExerciseFrame.Emphasis.Plain
          ),
          ExerciseFrame.Action(
            Tr("Same meaning", "Même sens"),
            () => next(index, kept(exercise.kind, right = true)),
            ExerciseFrame.Emphasis.Primary
          )
        )
      )
    )
  )

  // what was asked, in a line, for the answer's result
  private def askedShown(exercise: LessonExercise): HtmlElement =
    exercise.kind match {
      case ExerciseKind.Particle | ExerciseKind.Form =>
        div(
          sentence(exercise.parts, blanked = true),
          p(cls := "example-french", exercise.french)
        )
      case ExerciseKind.Translation => span(exercise.french)
      case _                        => sentence(exercise.parts, blanked = false)
    }

  private def judged(
      index: Int,
      exercise: LessonExercise,
      answer: String,
      verdict: ExerciseVerdict
  ): ExerciseStep =
    if (verdict.toSelfGrade) selfGraded(index, exercise, answer)
    else
      StepOf(
        AnswerResult(
          bus,
          verdict.review,
          askedShown(exercise),
          Nil,
          LessonExercises.toldOf(exercise, answer, verdict),
          // the tutor's correction of the learner's own sentence
          verdict.correction.map(corrected =>
            div(
              p(
                cls := "frame-label",
                Tr("Your sentence, corrected", "Ta phrase corrigée")
              ),
              sentence(corrected, blanked = false)
            )
          ),
          div(
            cls := "result-word",
            p(cls := "frame-label", Tr("The sentence", "La phrase")),
            sentence(
              if (exercise.kind == ExerciseKind.Reading)
                withReadings(exercise.parts)
              else exercise.parts,
              blanked = false
            ),
            p(cls := "example-french", exercise.french)
          )
        ).node,
        Val(
          ExerciseFrame.Actions.Judged(
            verdict.review.judgement,
            () => next(index),
            Option
              .when(free)(
                ExerciseFrame.Action(
                  Tr("Stop here", "M'arrêter là"),
                  () => stop(),
                  ExerciseFrame.Emphasis.Plain
                )
              )
              .toList
          )
        )
      )

  // the sentence read, its words in kanji with their reading above
  private def withReadings(parts: List[SentencePart]): List[SentencePart] =
    parts.map(part =>
      if (part.shownAs == KanjiShown.Kanji)
        part.copy(shownAs = KanjiShown.WithReading)
      else part
    )

  private def waiting(what: String): ExerciseStep =
    StepOf(div(), Val(ExerciseFrame.Actions.Waiting(what)))

  private def shown(now: Step, all: List[LessonExercise]): ExerciseStep =
    now match {
      case Step.Loading =>
        waiting(
          Tr(
            "The tutor prepares the exercises…",
            "Le tuteur prépare les exercices…"
          )
        )
      case Step.Writing(_) =>
        waiting(
          Tr(
            "The tutor writes the next sentence…",
            "Le tuteur écrit la phrase suivante…"
          )
        )
      case Step.Asking(index) => asked(index, all(index))
      case Step.Judging(_)    => waiting(Tr("Checking…", "Correction…"))
      case Step.Judged(index, answer, verdict) =>
        judged(index, all(index), answer, verdict)
      case Step.Done(rightOnes, total) =>
        StepOf(
          div(
            cls := "run-summary",
            h2(
              cls := "summary-title",
              Tr("Exercises over", "Exercices terminés")
            ),
            div(
              cls := "summary-score",
              div(
                cls := "is-right",
                span(cls := "summary-count", rightOnes.toString),
                Tr("right", "justes")
              ),
              div(
                cls := "is-wrong",
                span(cls := "summary-count", (total - rightOnes).toString),
                Tr("missed", "ratés")
              )
            )
          ),
          Val(
            ExerciseFrame.Actions.Choosing(
              ExerciseFrame.Action(
                Tr("Practise again", "Recommencer"),
                () => loads.writer.onNext(()),
                if (onDone.isEmpty) ExerciseFrame.Emphasis.Primary
                else ExerciseFrame.Emphasis.Plain
              ) :: onDone.toList.map(goOn =>
                ExerciseFrame.Action(
                  Tr("Go on", "Continuer la séance"),
                  () => goOn(),
                  ExerciseFrame.Emphasis.Primary
                )
              )
            )
          )
        )
      case Step.Failed(reason) =>
        StepOf(
          p(cls := "error", reason),
          Val(
            ExerciseFrame.Actions.Choosing(
              List(
                ExerciseFrame.Action(
                  Tr("Try again", "Réessayer"),
                  // free, under way: the practice goes on, with the next
                  // exercise
                  () =>
                    practice
                      .now()
                      .filter(_ => free && exercises.now().nonEmpty)
                      .fold(loads.writer.onNext(()))(writeNext),
                  ExerciseFrame.Emphasis.Primary
                )
              )
            )
          )
        )
    }

  // each step built once, the exercises it is on as they were then
  private val steps = StepsOf(
    step.signal.map(now => shown(now, exercises.now()))
  )

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  val progress: Signal[ExerciseFrame.Progress] =
    step.signal.combineWith(exercises.signal).map { (now, all) =>
      val done = now match {
        case Step.Asking(index)       => index
        case Step.Judging(index)      => index
        case Step.Writing(index)      => index
        case Step.Judged(index, _, _) => index + 1
        case Step.Done(_, total)      => total
        case _                        => 0
      }
      // free: the exercise shown, its result included
      val shown = now match {
        case Step.Judged(index, _, _) => index + 1
        case _                        => done + 1
      }
      if (free) ExerciseFrame.Progress.Open(shown)
      else ExerciseFrame.Progress.Counted(done, all.size)
    }

  val over: Signal[Boolean] = step.signal.map {
    case Step.Done(_, _) => true
    case _               => false
  }

  override lazy val node: HtmlElement = div(
    cls := "lesson-exercises",
    loads.events --> (_ => step.set(Step.Loading)),
    // started once shown
    onMountCallback(_ => loads.writer.onNext(())),
    loads.events.flatMapSwitch(_ =>
      of match {
        case ExercisesOf.Lesson(point) =>
          bus.request(AppCommand.LoadExercises(point)) {
            case AppEvent.ExercisesLoaded(`point`, loaded) =>
              Loaded(loaded, None)
          }
        case ExercisesOf.Free(choice) =>
          bus.request(AppCommand.StartFreePractice(choice)) {
            case AppEvent.FreePracticeStarted(first) =>
              Loaded(List(first.exercise), Some(first.practice))
          }
      }
    ) --> {
      case Right(loaded) =>
        exercises.set(loaded.exercises)
        asked.set(0)
        practice.set(loaded.practice)
        outcomes.set(Nil)
        step.set(
          if (loaded.exercises.isEmpty) Step.Done(0, 0) else Step.Asking(0)
        )
      case Left(reason) => step.set(Step.Failed(reason))
    },
    toWrite.events.flatMapSwitch((id, index) =>
      bus.request(AppCommand.LoadFreeExercise(id, index)) {
        case AppEvent.FreeExerciseLoaded(written)
            if written.practice == id && written.index == index =>
          written.exercise
      }
    ) --> {
      case Right(written) =>
        // a Var set while an event is handled takes its value once the event
        // is through: now() would still give the list without it
        val all = exercises.now() :+ written
        exercises.set(all)
        step.set(Step.Asking(all.size - 1))
      case Left(reason) => step.set(Step.Failed(reason))
    },
    answers.events.flatMapSwitch(answer =>
      bus
        .request(AppCommand.AnswerExercise(answer)) {
          case AppEvent.ExerciseJudged(`answer`, verdict) => verdict
        }
        .map(answer -> _)
    ) --> {
      case (answer, Right(verdict)) =>
        // left to the learner, it is kept once they say
        if (!verdict.toSelfGrade) kept(answer.exercise.kind, verdict.right)
        val index = exercises.now().indexOf(answer.exercise)
        step.set(Step.Judged(index, answer.answer, verdict))
      case (_, Left(reason)) => step.set(Step.Failed(reason))
    },
    finished.events.flatMapSwitch(done =>
      bus.request(AppCommand.FinishExercises(done)) {
        case AppEvent.ExercisesFinished(`done`, tally) => tally
      }
    ) --> {
      case Right(tally) => step.set(Step.Done(tally.right, tally.total))
      case Left(reason) => step.set(Step.Failed(reason))
    },
    steps.node,
    // what the tutor is told: the exercise under way, then the answer and
    // its verdict
    TutorContext(
      bus,
      step.signal.combineWith(exercises.signal).map {
        case (Step.Asking(index), all)  => all.lift(index).map(asking)
        case (Step.Judging(index), all) => all.lift(index).map(asking)
        case (Step.Judged(index, answer, verdict), all) =>
          all
            .lift(index)
            .map(LessonExercises.toldOf(_, answer, verdict))
        case _ => None
      }
    ).node
  )
}

object LessonExercises {

  /** What an exercise asks, in words, for the tutor. */
  def taskSaid(exercise: LessonExercise): String = {
    val blanked = exercise.parts
      .map(part => if (part.marked) "＿" else part.text)
      .mkString
    exercise.kind match {
      case ExerciseKind.Particle =>
        s"Write the missing particles, each blank one: $blanked (expected: ${exercise.expected})"
      case ExerciseKind.Form =>
        s"Choose the missing form among ${exercise.choices.mkString(", ")}: $blanked (expected: ${exercise.expected})"
      case ExerciseKind.Translation =>
        s"Translate into Japanese, in kana: ${exercise.french} (expected: ${exercise.expected})"
      case ExerciseKind.Meaning =>
        s"Give the French meaning of: ${exercise.japanese}"
      case ExerciseKind.Reading =>
        s"Write the reading, in kana, of: ${exercise.japanese} (expected: ${exercise.expected})"
      case ExerciseKind.KanjiWriting =>
        s"Write the kanji ${exercise.expected} of the marked word, in: ${exercise.japanese}"
    }
  }

  /** An exercise answered, as the tutor is told it: what was asked, the answer,
    * and its verdict.
    */
  def toldOf(
      exercise: LessonExercise,
      answer: String,
      verdict: ExerciseVerdict
  ): QuestionContext =
    QuestionContext(
      AskedFrom.Correction,
      Some(exercise.point),
      Some(exercise.japanese),
      Some(exercise.french),
      task = Some(taskSaid(exercise)),
      answer = Some(answer).filter(_.exists(!_.isWhitespace)),
      verdict = Some(verdictSaid(exercise, verdict))
    )

  /** A verdict as the learner was shown it, in words, for the tutor. */
  def verdictSaid(exercise: LessonExercise, verdict: ExerciseVerdict): String =
    List(
      Some(
        if (verdict.toSelfGrade) "not judged (the tutor was away)"
        else AnswerResult.told(verdict.review)
      ),
      verdict.correction.map(parts =>
        s"the answer corrected: ${parts.map(_.text).mkString}"
      ),
      verdict.explanation
    ).flatten.mkString("; ")
}
