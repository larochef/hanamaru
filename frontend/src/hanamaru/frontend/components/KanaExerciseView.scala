package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.answers.{AnswerReview, DrawnReviews}
import hanamaru.shared.characters.*
import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kana.Kana
import hanamaru.shared.placement.ReadingResult
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.writing.{WritingAttempt, WritingStep}

import com.raquo.laminar.api.L.*

/** A kana exercise: read (shown, its reading typed in romaji; a katakana in a
  * loanword, the word's reading typed in romaji too), or written from its
  * reading; a new kana is shown stroke by stroke first, then written over its
  * model, then from memory. Each answer is kept as a review by the server, or,
  * in a focus (`kept`), only judged; how it went is `answered`, and its result
  * shown as every answer's ([[AnswerResult]]). Once done, `next` leads on.
  */
class KanaExerciseView(
    bus: AppBus,
    kana: Kana,
    asked: CharacterAsked,
    isNew: Boolean,
    inWord: Option[DictionaryWord],
    next: () => Unit,
    kept: AnswerKept = AnswerKept.AsReview,
    answered: CardResult => Unit = _ => ()
) extends ExerciseStep {

  private enum Stage {
    case Shown, Guided, FromMemory, Read, Forgotten
    case Written(attempt: WritingAttempt)
    case Judged(answer: KanaReadingAnswer, result: ReadingResult)
  }

  private val stage = Var(
    if (asked == CharacterAsked.Reading) Stage.Read
    else if (isNew) Stage.Shown
    else Stage.FromMemory
  )

  private def heading: HtmlElement = div(
    cls := "character-heading",
    span(cls := "character-model", lang := "ja", kana.character),
    div(
      KanaReading(kana, "character-reading"),
      span(cls := "character-script", Tr("new kana", "nouveau kana"))
    )
  )

  private def shown: ExerciseStep = {
    val practice = WritingPractice(
      bus,
      kana.character,
      DrawingEnd.GoOnAnyTime(() => stage.set(Stage.Guided))
    )
    StepOf(div(heading, practice.node), practice.actions)
  }

  private def guided: ExerciseStep = {
    val writing = StrokesStep(
      bus,
      kana.character,
      WritingExercise(
        bus,
        _,
        WritingStep.Guided,
        DrawingEnd.GoOnOnceWritten(() => stage.set(Stage.FromMemory))
      )
    )
    StepOf(
      div(
        heading,
        p(
          cls := "placement-prompt",
          Tr("Write it over its model.", "Écris-le sur son modèle.")
        ),
        writing.node
      ),
      writing.actions
    )
  }

  private def writePrompt: HtmlElement = div(
    p(
      cls := "placement-prompt",
      Tr(
        s"Write from memory, in ${KanaReading.scriptName(kana.script)}:",
        s"Écris de mémoire, en ${KanaReading.scriptName(kana.script)} :"
      )
    ),
    KanaReading(kana, "placement-reading")
  )

  // written, it is kept as a review, and its result shown
  private def fromMemory: ExerciseStep = {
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
            exercise.attempts --> { attempt =>
              bus.send(
                if (kept == AnswerKept.InFocus) AppCommand.KeepWriting(attempt)
                else AppCommand.RecordWriting(attempt)
              )
              answered(CardResult.of(attempt))
              stage.set(
                if (attempt.forgotten) Stage.Forgotten
                else Stage.Written(attempt)
              )
            }
          ),
          exercise.actions
        )
      }
    )
    StepOf(div(writePrompt, writing.node), writing.actions)
  }

  private def about(answer: Option[String], review: AnswerReview) =
    QuestionContext(
      AskedFrom.Correction,
      word = inWord.flatMap(_.readings.headOption),
      task = Some(
        if (asked == CharacterAsked.Reading)
          s"Read ${inWord.flatMap(_.readings.headOption).getOrElse(kana.character)}, in romaji"
        else s"Write the kana ${kana.character} (${kana.romaji}) from memory"
      ),
      answer = answer,
      verdict = Some(AnswerResult.told(review))
    )

  private def result(review: AnswerReview, body: HtmlElement): ExerciseStep =
    StepOf(
      body,
      Val(ExerciseFrame.Actions.Judged(review.judgement, next, Nil))
    )

  private def written(attempt: WritingAttempt): ExerciseStep = {
    val review = DrawnReviews.review(attempt)
    result(
      review,
      AnswerResult(
        bus,
        review,
        KanaReading(kana, "placement-reading"),
        List(attempt),
        about(None, review)
      ).node
    )
  }

  private def judgedBy(answers: EventStream[KanaReadingAnswer]) =
    answers.flatMapSwitch(answer =>
      bus
        .request(AppCommand.AnswerKanaReading(answer)) {
          case AppEvent.KanaReadingJudged(`answer`, result) => result
        }
        .map(answer -> _)
    ) --> {
      case (answer, Right(result)) =>
        answered(if (result.correct) CardResult.Right else CardResult.Missed)
        stage.set(Stage.Judged(answer, result))
      case (_, Left(_)) => ()
    }

  private def read: ExerciseStep = inWord.fold[ExerciseStep] {
    val question = ReadingQuestion(kana)
    StepOf(
      question.node.amend(
        judgedBy(
          question.answers.map(reading =>
            KanaReadingAnswer(kana.character, reading.typed, kept = kept)
          )
        )
      ),
      question.actions
    )
  } { word =>
    // typed in romaji, left as typed: shown in katakana, or written with the
    // stylus, the word would only be copied
    val field = input(
      cls := "reading-input",
      placeholder := "romaji",
      autoComplete := "off",
      spellCheck := false,
      onMountFocus
    )
    val answers = EventBus[KanaReadingAnswer]()
    def answer(typed: Option[String]) =
      KanaReadingAnswer(kana.character, typed, Some(word.id), kept)
    def typed(): Unit =
      Option(field.ref.value.trim)
        .filter(_.nonEmpty)
        .foreach(each => answers.writer.onNext(answer(Some(each))))
    StepOf(
      div(
        p(
          cls := "placement-prompt",
          Tr(
            "How is this word read? Type its reading in romaji.",
            "Comment se lit ce mot ? Écris sa lecture en romaji."
          )
        ),
        span(
          cls := "word-big",
          lang := "ja",
          word.readings.headOption.getOrElse("")
        ),
        form(onSubmit.preventDefault --> (_ => typed()), field),
        judgedBy(answers.events)
      ),
      Val(
        ExerciseFrame.Actions.Answering(
          AnswerActions.GiveUp.Offered(() =>
            answers.writer.onNext(answer(None))
          ),
          () => typed(),
          Val(true)
        )
      )
    )
  }

  private def judged(
      answer: KanaReadingAnswer,
      outcome: ReadingResult
  ): ExerciseStep =
    result(
      outcome.review,
      AnswerResult(
        bus,
        outcome.review,
        span(
          lang := "ja",
          inWord.flatMap(_.readings.headOption).getOrElse(kana.character)
        ),
        Nil,
        about(answer.typed, outcome.review),
        inWord.map(word => p(cls := "series-meaning", word.firstMeaning))
      ).node
    )

  private val current: Signal[ExerciseStep] = stage.signal.map {
    case Stage.Shown                  => shown
    case Stage.Guided                 => guided
    case Stage.FromMemory             => fromMemory
    case Stage.Written(attempt)       => written(attempt)
    case Stage.Read                   => read
    case Stage.Judged(answer, result) => judged(answer, result)
    // not remembered: shown and written again, its review kept as missed
    case Stage.Forgotten => Relearn(bus, kana.character, next)
  }

  private val steps = StepsOf(current)

  val actions: Signal[ExerciseFrame.Actions] = steps.actions

  override lazy val node: HtmlElement =
    div(cls := "kana-exercise", steps.node)
}
