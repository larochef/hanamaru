package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.Judgement
import hanamaru.shared.lessons.*
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.text.{KanjiShown, SentencePart}

import com.raquo.laminar.api.L.*

/** A lesson's exercises, one after the other: a sentence's particles typed, a
  * form chosen, a て form written, a sentence translated from French, one's
  * meaning given in French, a kanji written; each judged by the code, else
  * corrected by the tutor (a meaning, the tutor away, by the learner), then the
  * series recorded as one review of the point (the kanji written are the
  * kanji's reviews); `onDone` offers to go on, in a session. Free
  * ([[ExercisesOf.Free]]), they start at once, are recorded as nothing, only
  * counted, and come one by one, each written by the tutor while the learner
  * answers the one before, as long as the learner goes on; a sentence may also
  * be read, in kana. They start once shown; each answer's result is shown as
  * every answer's ([[AnswerResult]]).
  */
class LessonExercises(
    bus: AppBus,
    of: ExercisesOf,
    onDone: Option[() => Unit] = None
) extends ExerciseRun {

  // the free practice, as the server counts its exercises: the last one asked
  // (one it wrote nothing for is passed)
  private val practice = Var(Option.empty[Long])
  private val askedLast = Var(0)
  // how each exercise went, sent once all are done: the server counts them
  private val outcomes = Var(List.empty[ExerciseOutcome])
  // sentences written with the stylus, besides the keyboard
  private val stylus = Var(true)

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

  // the sentence, each blank a kana field for its particle (or its て form,
  // in a wider one), typed or written
  // with the stylus in the blank chosen, the next one chosen once it is as
  // long as its particle; sent one per blank, spaced
  private class Blanks(exercise: LessonExercise) extends AnswerField {
    // written in hiragana, all blanks alike
    private val mode = Var(KanaInput.Mode.Hiragana)
    private val blanks = exercise.parts.filter(_.marked)
    private val fields = blanks.map(_ =>
      KanaInput(
        mode,
        place = KanaInput.Place.InSentence,
        stylus = stylus.signal
      )
    )
    private val current = Var(0)

    private val shown = exercise.parts
      .foldLeft((List.empty[HtmlElement], fields.zipWithIndex)) {
        case ((done, (field, blank) :: rest), part) if part.marked =>
          (
            done :+ span(
              Option.when(part.spaceBefore)(" "),
              field.node.amend(
                cls("is-word") := exercise.kind == ExerciseKind.TeForm,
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
      ._1

    private val panel = AnswerPanel(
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
          if (
            at + 1 < fields.size &&
            fields(at).value.length >= blanks(at).text.length
          ) {
            current.set(at + 1)
            fields(at + 1).focus()
          }
        }
      )
    )

    /** None written, one per blank. */
    val none: String = fields.map(_ => "").mkString(" ")

    def value: String =
      fields.map(_.value.filterNot(_.isWhitespace)).mkString(" ")

    // a blank at least filled
    val filled: Signal[Boolean] =
      Signal.combineSeq(fields.map(_.filled)).map(_.exists(identity))

    val framed = true

    override def sent(): Unit = panel.keep(value.filterNot(_.isWhitespace))

    override lazy val node: HtmlElement = panel.node.amend(
      onMountCallback(_ => fields.headOption.foreach(_.focus()))
    )
  }

  // what each て form is made from, in the order of the blanks
  private def madeFrom(exercise: LessonExercise): Option[HtmlElement] =
    Option.when(exercise.madeFrom.nonEmpty)(
      div(
        cls := "series-meaning",
        lang := "ja",
        exercise.madeFrom.mkString("、")
      )
    )

  private def prompt(said: String): HtmlElement =
    p(cls := "placement-prompt", said)

  // an exercise answered in a field
  private def inField(
      exercise: LessonExercise,
      send: ExerciseAnswer => Boolean,
      field: AnswerField,
      none: String,
      asked: Modifier[HtmlElement]*
  ): ExerciseStep =
    AnswerForm(
      field,
      answer => send(ExerciseAnswer(exercise, answer)),
      () => send(ExerciseAnswer(exercise, none)),
      asked*
    )

  private def kanaField(exercise: LessonExercise): AnswerField =
    AnswerKanaField(
      bus,
      stylus,
      Var(KanaInput.Mode.Hiragana),
      Set(KanaInput.Mode.Hiragana, KanaInput.Mode.Katakana) ++
        Option.when(exercise.kanjiWritten.nonEmpty)(KanaInput.Mode.Kanji),
      exercise.kanjiWritten
    )

  private def question(
      exercise: LessonExercise,
      send: ExerciseAnswer => Boolean
  ): ExerciseStep =
    exercise.kind match {
      case ExerciseKind.Particle =>
        val particles = Blanks(exercise)
        inField(
          exercise,
          send,
          particles,
          particles.none,
          prompt(
            if (exercise.parts.count(_.marked) == 1)
              Tr("Write the particle:", "Écris la particule :")
            else Tr("Write the particles:", "Écris les particules :")
          ),
          p(cls := "example-french", exercise.french)
        )
      case ExerciseKind.TeForm =>
        val blank = Blanks(exercise)
        inField(
          exercise,
          send,
          blank,
          blank.none,
          prompt(Tr("Put in the て / で form:", "Mets à la forme en て / で :")),
          madeFrom(exercise),
          p(cls := "example-french", exercise.french)
        )
      case ExerciseKind.Form =>
        StepOf(
          div(
            prompt(Tr("Which form?", "Quelle forme ?")),
            sentence(exercise.parts, blanked = true),
            p(cls := "example-french", exercise.french),
            div(
              cls := "exercise-choices",
              exercise.choices.map(choice =>
                button(
                  lang := "ja",
                  choice,
                  onClick --> (_ => send(ExerciseAnswer(exercise, choice)))
                )
              )
            )
          ),
          Val(
            ExerciseFrame.Actions.Choosing(
              List(
                ExerciseFrame.Action(
                  Tr("I don't know", "Je ne sais pas"),
                  () => send(ExerciseAnswer(exercise, "")),
                  ExerciseFrame.Emphasis.Plain
                )
              )
            )
          )
        )
      case ExerciseKind.Meaning =>
        inField(
          exercise,
          send,
          AnswerTextField(
            AnswerTextField.Kind.Meaning(
              Tr("its meaning, in French", "son sens, en français")
            )
          ),
          "",
          prompt(Tr("What does it mean?", "Que veut dire :")),
          sentence(exercise.parts, blanked = false)
        )
      case ExerciseKind.Reading =>
        inField(
          exercise,
          send,
          kanaField(exercise.copy(kanjiWritten = Nil)),
          "",
          prompt(Tr("Read it, in kana:", "Lis-la, en kana :")),
          sentence(exercise.parts, blanked = false)
        )
      case ExerciseKind.Translation =>
        val inKatakana = exercise.wordsInKatakana
        inField(
          exercise,
          send,
          kanaField(exercise),
          "",
          prompt(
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
          )
        )
      case ExerciseKind.RouteFollowed =>
        StepOf(
          div(
            prompt(
              Tr(
                "Where does this way lead? Tap the place.",
                "Où mène ce chemin ? Touche l'endroit."
              )
            ),
            sentence(exercise.parts, blanked = false),
            routeMap(
              exercise,
              Some(place => send(ExerciseAnswer(exercise, place))),
              routeShown = false
            )
          ),
          Val(
            ExerciseFrame.Actions.Choosing(
              List(
                ExerciseFrame.Action(
                  Tr("I don't know", "Je ne sais pas"),
                  () => send(ExerciseAnswer(exercise, "")),
                  ExerciseFrame.Emphasis.Plain
                )
              )
            )
          )
        )
      case ExerciseKind.RouteTold =>
        inField(
          exercise,
          send,
          kanaField(exercise),
          "",
          prompt(
            Tr("Tell the way, in Japanese:", "Indique le chemin, en japonais :")
          ),
          div(cls := "series-meaning", exercise.french),
          sentence(exercise.parts, blanked = false),
          routeMap(exercise, None, routeShown = false)
        )
      // written in the kanji exercise, never sent here
      case ExerciseKind.KanjiWriting =>
        StepOf(div(), Val(ExerciseFrame.Actions.None))
    }

  // a way's map, the learner at its start facing the arrow
  private def routeMap(
      exercise: LessonExercise,
      chosen: Option[String => Unit],
      routeShown: Boolean
  ): Option[HtmlElement] =
    exercise.map.map(map =>
      div(
        RouteMapView(map, chosen, routeShown).node,
        p(
          cls := "route-key",
          Tr(
            "You stand at the arrow, facing the way it points.",
            "Tu es à la flèche, tourné dans le sens où elle pointe."
          )
        )
      )
    )

  // a kanji written: the kanji's own review, not counted among the lesson's
  private def kanjiWritten(
      exercise: LessonExercise,
      turn: ExerciseSeries.Turn[LessonExercise]
  ): ExerciseStep = {
    val writing =
      exercise.kanji.map(kanji =>
        KanjiExerciseView(bus, kanji, () => turn.next())
      )
    StepOf(
      div(
        prompt(Tr("A kanji to write, in:", "Un kanji à écrire, dans :")),
        sentence(exercise.parts, blanked = false),
        p(cls := "example-french", exercise.french),
        writing.map(_.node)
      ),
      writing.fold(Val(ExerciseFrame.Actions.None))(_.actions)
    )
  }

  // how the exercise went kept, for the server to count, and counted
  private def outcomeKept(
      exercise: LessonExercise,
      right: Boolean,
      judgement: Judgement,
      turn: ExerciseSeries.Turn[LessonExercise]
  ): Unit = {
    outcomes.update(_ :+ ExerciseOutcome(exercise.kind, right))
    turn.judged(if (right) Judgement.Right else judgement)
  }

  // the tutor away: the learner compares their meaning with the one expected
  private def selfGraded(
      exercise: LessonExercise,
      answer: String,
      turn: ExerciseSeries.Turn[LessonExercise]
  ): ExerciseStep = {
    def graded(right: Boolean)(): Unit = {
      outcomeKept(exercise, right, Judgement.Wrong, turn)
      turn.next()
    }
    StepOf(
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
              graded(false),
              ExerciseFrame.Emphasis.Plain
            ),
            ExerciseFrame.Action(
              Tr("Same meaning", "Même sens"),
              graded(true),
              ExerciseFrame.Emphasis.Primary
            )
          )
        )
      )
    )
  }

  // what was asked, in a line, for the answer's result
  private def askedShown(exercise: LessonExercise): HtmlElement =
    exercise.kind match {
      case ExerciseKind.Particle | ExerciseKind.Form | ExerciseKind.TeForm =>
        div(
          madeFrom(exercise),
          sentence(exercise.parts, blanked = true),
          p(cls := "example-french", exercise.french)
        )
      case ExerciseKind.Translation => span(exercise.french)
      // the way drawn: the one followed, or one that leads there
      case ExerciseKind.RouteFollowed | ExerciseKind.RouteTold =>
        div(
          sentence(exercise.parts, blanked = false),
          routeMap(exercise, None, routeShown = true)
        )
      case _ => sentence(exercise.parts, blanked = false)
    }

  private def judged(
      exercise: LessonExercise,
      answer: String,
      verdict: ExerciseVerdict,
      turn: ExerciseSeries.Turn[LessonExercise]
  ): ExerciseStep =
    if (verdict.toSelfGrade) selfGraded(exercise, answer, turn)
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
                if (exercise.kind == ExerciseKind.RouteTold)
                  Tr("A way that leads there", "Un chemin qui y mène")
                else Tr("Your sentence, corrected", "Ta phrase corrigée")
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
            () => turn.next(),
            Option
              .when(free)(
                ExerciseFrame.Action(
                  Tr("Stop here", "M'arrêter là"),
                  () => turn.stop(),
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

  private val plan = new ExerciseSeries.Plan[LessonExercise] {

    def load: EventStream[AppResult[List[LessonExercise]]] = of match {
      case ExercisesOf.Lesson(point) =>
        bus.request(AppCommand.LoadExercises(point)) {
          case AppEvent.ExercisesLoaded(`point`, loaded) => loaded
        }
      case ExercisesOf.Free(choice) =>
        bus.request(AppCommand.StartFreePractice(choice)) {
          case AppEvent.FreePracticeStarted(first) =>
            practice.set(Some(first.practice))
            List(first.exercise)
        }
    }

    override def started(tasks: List[LessonExercise]): Unit = {
      askedLast.set(0)
      outcomes.set(Nil)
    }

    def exercise(
        task: LessonExercise,
        turn: ExerciseSeries.Turn[LessonExercise]
    ): ExerciseStep =
      if (task.kind == ExerciseKind.KanjiWriting) kanjiWritten(task, turn)
      else
        ExerciseQuestion[ExerciseAnswer, ExerciseVerdict](
          bus,
          send => question(task, send),
          answer =>
            bus.request(AppCommand.AnswerExercise(answer)) {
              case AppEvent.ExerciseJudged(`answer`, verdict) => verdict
            },
          (answer, verdict) => judged(task, answer.answer, verdict, turn),
          {
            case Some((answer, verdict)) =>
              Some(LessonExercises.toldOf(task, answer.answer, verdict))
            case None => Some(asking(task))
          },
          // left to the learner, it is kept once they say
          (_, verdict) =>
            if (!verdict.toSelfGrade)
              outcomeKept(task, verdict.right, verdict.review.judgement, turn)
        )

    override def open: Boolean = free

    override def written: EventStream[AppResult[Option[LessonExercise]]] =
      practice.now().fold(EventStream.empty) { id =>
        val index = askedLast.now() + 1
        askedLast.set(index)
        bus.request(AppCommand.LoadFreeExercise(id, index)) {
          case AppEvent.FreeExerciseLoaded(written)
              if written.practice == id && written.index == index =>
            Some(written.exercise)
        }
      }

    override def keeps: Boolean = !free

    override def kept: EventStream[AppResult[Unit]] = of match {
      case ExercisesOf.Lesson(point) =>
        val done = ExercisesDone(point, outcomes.now())
        bus.request(AppCommand.FinishExercises(done)) {
          case AppEvent.ExercisesFinished(`done`, _) => ()
        }
      case ExercisesOf.Free(_) => EventStream.empty
    }

    override def loadingSaid: String =
      Tr(
        "The tutor prepares the exercises…",
        "Le tuteur prépare les exercices…"
      )

    def overSaid: String = Tr("Exercises over", "Exercices terminés")

    def after(again: () => Unit): List[ExerciseFrame.Action] =
      ExerciseFrame.Action(
        Tr("Practise again", "Recommencer"),
        again,
        if (onDone.isEmpty) ExerciseFrame.Emphasis.Primary
        else ExerciseFrame.Emphasis.Plain
      ) :: onDone.toList.map(goOn =>
        ExerciseFrame.Action(
          Tr("Go on", "Continuer la séance"),
          () => goOn(),
          ExerciseFrame.Emphasis.Primary
        )
      )
  }

  // started once shown
  private val series =
    ExerciseSeries(bus, EventStream.fromValue(()), plan)

  val actions: Signal[ExerciseFrame.Actions] = series.actions

  val progress: Signal[ExerciseFrame.Progress] = series.progress

  val over: Signal[Boolean] = series.over

  override lazy val node: HtmlElement =
    div(cls := "lesson-exercises", series.node)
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
      case ExerciseKind.TeForm =>
        s"Write the て (or で) form of ${exercise.madeFrom.mkString(", ")}, each in its blank: $blanked (expected: ${exercise.expected})"
      case ExerciseKind.Translation =>
        s"Translate into Japanese, in kana: ${exercise.french} (expected: ${exercise.expected})"
      case ExerciseKind.Meaning =>
        s"Give the French meaning of: ${exercise.japanese}"
      case ExerciseKind.Reading =>
        s"Write the reading, in kana, of: ${exercise.japanese} (expected: ${exercise.expected})"
      case ExerciseKind.KanjiWriting =>
        s"Write the kanji ${exercise.expected} of the marked word, in: ${exercise.japanese}"
      case ExerciseKind.RouteFollowed =>
        s"Follow this way on a map of a town and say which place it leads to: ${exercise.japanese} (expected: ${exercise.expected})"
      case ExerciseKind.RouteTold =>
        s"Tell in Japanese the way on a map of a town ${exercise.japanese} (${exercise.french}); one way that leads there: ${exercise.expected}"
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
