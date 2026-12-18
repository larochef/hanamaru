package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.{AnswerReview, DrawnReviews}
import hanamaru.shared.characters.*
import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kanji.*
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.writing.{WritingAttempt, WritingStep}

import com.raquo.laminar.api.L.*

/** A kanji exercise, in a word the learner knows: a new kanji shown first (its
  * meanings, readings and strokes), then read in its word, its reading typed; a
  * kanji to write, written over its model the first time, then from memory from
  * the word's reading and meaning; each answer's result shown as every answer's
  * ([[AnswerResult]]). Once done, `next` leads on.
  */
class KanjiExerciseView(
    bus: AppBus,
    exercise: KanjiExercise,
    next: () => Unit,
    kept: AnswerKept = AnswerKept.AsReview,
    answered: CardResult => Unit = _ => ()
) extends ExerciseStep {

  private enum Stage {
    case Shown, Asked, Guided, FromMemory, Forgotten
    case Written(attempt: WritingAttempt)
  }

  private def readingOf(word: DictionaryWord): String =
    word.readings.headOption.getOrElse("")

  private def heading(kanji: Kanji): HtmlElement = div(
    cls := "kanji-heading",
    span(cls := "kanji-model", lang := "ja", kanji.literal),
    div(
      div(cls := "kanji-meanings", kanji.meanings.take(5).mkString(", ")),
      kanji.story.map(story => p(cls := "kanji-story", story)),
      Option.when(kanji.on.nonEmpty)(
        p(
          Tr("On readings: ", "Lectures on : "),
          span(lang := "ja", cls := "kanji-readings", kanji.on.mkString("・"))
        )
      ),
      Option.when(kanji.kun.nonEmpty)(
        p(
          Tr("Kun readings: ", "Lectures kun : "),
          span(lang := "ja", cls := "kanji-readings", kanji.kun.mkString("・"))
        )
      )
    )
  )

  // the word, whole: as written, its reading and its meaning
  private def wordShown(word: DictionaryWord): HtmlElement = div(
    cls := "unit-word",
    span(cls := "word-writing", lang := "ja", exercise.shown),
    span(cls := "word-reading", lang := "ja", readingOf(word)),
    span(cls := "unit-meaning", word.firstMeaning)
  )

  // words as a focus shows them, the kanji asked in its colour
  private def wordsShown(said: String, words: List[ShownWord]): HtmlElement =
    div(
      p(cls := "placement-prompt", said),
      div(
        cls := "unit-words",
        words.map(each =>
          div(
            cls := "unit-word",
            span(
              cls := "word-writing",
              WordToRead(
                exercise.kanji.literal,
                each.shown,
                each.characters
              ).node
            ),
            span(cls := "word-reading", lang := "ja", readingOf(each.word)),
            span(cls := "unit-meaning", each.word.firstMeaning)
          )
        )
      )
    )

  private def shown(next: () => Unit): ExerciseStep = {
    val practice = WritingPractice(
      bus,
      exercise.kanji.literal,
      DrawingEnd.GoOnAnyTime(next)
    )
    StepOf(
      div(
        p(
          cls := "placement-prompt",
          Tr(
            "A new kanji, in a word you know:",
            "Un nouveau kanji, dans un mot que tu connais :"
          )
        ),
        heading(exercise.kanji),
        if (exercise.readIn.isEmpty) wordShown(exercise.word)
        else
          wordsShown(
            Tr(
              "The words you will read it in:",
              "Les mots où tu vas le lire :"
            ),
            exercise.readIn
          ),
        Option.when(exercise.writtenWith.nonEmpty)(
          wordsShown(
            Tr(
              "Your other words, written with it from now on:",
              "Tes autres mots, écrits avec lui désormais :"
            ),
            exercise.writtenWith
          )
        ),
        practice.node
      ),
      practice.actions
    )
  }

  // its reading typed, or written with the stylus, then its result
  private def asked: ExerciseStep =
    ExerciseQuestion[KanjiReadingAnswer, KanjiReadingVerdict](
      bus,
      send => {
        def answer(typed: String) = KanjiReadingAnswer(
          exercise.kanji.literal,
          exercise.word.id,
          typed,
          kept
        )
        AnswerForm(
          AnswerKanaField(
            bus,
            Var(true),
            Var(KanaInput.Mode.Hiragana),
            Set(KanaInput.Mode.Hiragana, KanaInput.Mode.Katakana)
          ),
          typed => send(answer(typed)),
          () => send(answer("")),
          cls := "series-task",
          p(
            cls := "placement-prompt",
            Tr("How is it read?", "Comment se lit :")
          ),
          // its meaning only once answered: given, it gives the word away
          span(
            cls := "word-big",
            WordToRead(
              exercise.kanji.literal,
              exercise.shown,
              exercise.characters
            ).node
          ),
          Option.when(exercise.characters.exists(_.reading.nonEmpty))(
            p(
              cls := "in-english",
              Tr(
                s"Read the word: the reading of the kanji other than ${exercise.kanji.literal} you do not read yet is given above them.",
                s"Lis le mot : la lecture des kanji autres que ${exercise.kanji.literal} que tu ne lis pas encore est donnée au-dessus."
              )
            )
          )
        )
      },
      answer =>
        bus.request(AppCommand.AnswerKanjiReading(answer)) {
          case AppEvent.KanjiReadingJudged(`answer`, verdict) => verdict
        },
      (answer, verdict) =>
        result(
          verdict.review,
          Nil,
          Some(answer.typed).filter(_.nonEmpty),
          next
        ),
      {
        case Some((answer, verdict)) =>
          Some(
            about.copy(
              from = AskedFrom.Correction,
              answer = Some(answer.typed).filter(_.nonEmpty),
              verdict = Some(AnswerResult.told(verdict.review))
            )
          )
        case None => Some(about)
      },
      (_, verdict) =>
        answered(
          if (verdict.right || verdict.kanjiRead.nonEmpty) CardResult.Right
          else CardResult.Missed
        )
    )

  private def result(
      review: AnswerReview,
      ink: List[WritingAttempt],
      answer: Option[String],
      next: () => Unit
  ): ExerciseStep = StepOf(
    AnswerResult(
      bus,
      review,
      span(
        lang := "ja",
        if (reading) exercise.shown
        else s"${readingOf(exercise.word)} · ${exercise.word.firstMeaning}"
      ),
      ink,
      about.copy(
        from = AskedFrom.Correction,
        answer = answer,
        verdict = Some(AnswerResult.told(review))
      ),
      div(cls := "result-word", wordShown(exercise.word))
    ).node,
    Val(ExerciseFrame.Actions.Judged(review.judgement, next, Nil))
  )

  // the word with its kanji left blank, to be written
  private def withBlank: HtmlElement = div(
    cls := "series-task",
    p(cls := "placement-prompt", Tr("Write its kanji:", "Écris son kanji :")),
    span(
      cls := "word-big",
      lang := "ja",
      exercise.shown.map(character =>
        if (character.toString == exercise.kanji.literal) '□' else character
      )
    ),
    span(cls := "word-reading", lang := "ja", readingOf(exercise.word)),
    div(cls := "series-meaning", exercise.word.firstMeaning)
  )

  // its writing new: shown as it is written, practised freely, then written
  // from memory
  private def guided(next: () => Unit): ExerciseStep = {
    val practice = WritingPractice(
      bus,
      exercise.kanji.literal,
      DrawingEnd.GoOnAnyTime(next)
    )
    StepOf(
      div(
        withBlank,
        p(
          cls := "placement-prompt",
          Tr(
            "How it is written: practise it, then write it from memory.",
            "Comment il s'écrit : entraîne-toi, puis écris-le de mémoire."
          )
        ),
        practice.node
      ),
      practice.actions
    )
  }

  // written, it is kept, and its result shown; not remembered, `forgot`
  private def fromMemory(
      written: WritingAttempt => Unit,
      forgot: () => Unit
  ): ExerciseStep = {
    val writing = StrokesStep(
      bus,
      exercise.kanji.literal,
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
            exercise.attempts --> { attempt =>
              bus.send(
                if (kept == AnswerKept.InFocus) AppCommand.KeepWriting(attempt)
                else AppCommand.RecordKanjiWriting(attempt)
              )
              answered(CardResult.of(attempt))
              if (attempt.forgotten) forgot() else written(attempt)
            }
          ),
          exercise.actions
        )
      }
    )
    StepOf(div(withBlank, writing.node), writing.actions)
  }

  private val reading = exercise.asked == CharacterAsked.Reading

  // the kanji under way, as the tutor is told it
  private val about = QuestionContext(
    AskedFrom.Exercise,
    // as the dictionary writes it, for the server to find it there
    word = exercise.word.writings.headOption,
    task = Some(
      if (reading)
        s"Read the word ${exercise.shown}, for its kanji ${exercise.kanji.literal} (expected: ${readingOf(exercise.word)})"
      else
        s"Write the kanji ${exercise.kanji.literal} of the word ${exercise.shown} (${readingOf(exercise.word)})"
    )
  )

  private val stage = Var(
    if (exercise.isNew && reading) Stage.Shown
    else if (exercise.isNew) Stage.Guided
    else if (reading) Stage.Asked
    else Stage.FromMemory
  )

  private val steps = StepsOf(stage.signal.map {
    case Stage.Shown      => shown(() => stage.set(Stage.Asked))
    case Stage.Asked      => asked
    case Stage.Guided     => guided(() => stage.set(Stage.FromMemory))
    case Stage.FromMemory =>
      fromMemory(
        attempt => stage.set(Stage.Written(attempt)),
        () => stage.set(Stage.Forgotten)
      )
    case Stage.Written(attempt) =>
      result(DrawnReviews.review(attempt), List(attempt), None, next)
    // not remembered: shown and written again, its review kept as missed
    case Stage.Forgotten =>
      val relearn = Relearn(bus, exercise.kanji.literal, next)
      StepOf(div(wordShown(exercise.word), relearn.node), relearn.actions)
  })

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  override lazy val node: HtmlElement = div(
    cls := "kanji-exercise",
    // asked, the question tells the tutor
    TutorContext(
      bus,
      stage.signal.map {
        case Stage.Asked => None
        case _           => Some(about)
      }
    ).node,
    steps.node
  )
}
