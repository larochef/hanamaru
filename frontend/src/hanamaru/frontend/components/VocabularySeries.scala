package hanamaru.frontend.components

import hanamaru.frontend.i18n.{Language, Tr}
import hanamaru.frontend.model.*
import hanamaru.shared.answers.Judgement
import hanamaru.shared.dictionary.{DictionaryWord, Meaning}
import hanamaru.shared.kana.Romaji
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.vocabulary.*
import hanamaru.shared.writing.WritingAttempt

import scala.scalajs.js

import com.raquo.laminar.api.L.*

/** A rapid series: a few words, those due and some new ones, asked both ways in
  * a mixed order. A new word is shown first, unless the learner already knows
  * it, then asked twice for itself; a word missed comes back a few questions
  * later. After each answer the whole word is shown. A series is asked each
  * time `starts` fires; once it is over, `goOn`, when given, leads on to what
  * follows it. Its words are those `of` says ([[SeriesOf]]). It is shown in the
  * frame of every exercise ([[ExerciseFrame]]), `where` the learner is, left
  * with `leave` when it is not in a window of its own.
  */
class VocabularySeries(
    bus: AppBus,
    starts: EventStream[Unit],
    of: SeriesOf,
    goOn: Option[() => Unit] = None
) extends ExerciseRun {

  private type Turn = ExerciseSeries.Turn[SeriesTask]

  private val known = Var(Set.empty[Long])

  // the sentences written for the stable words, fetched one after the other,
  // the tutor answering one request at a time
  private val sentences = Var(Map.empty[Long, WordSentence])
  private val sentencesWanted = Var(List.empty[Long])
  // the word whose sentence this series waits for: another series, on another
  // page, asks for its own on the same bus
  private val awaited = Var(Option.empty[Long])
  // the other word given for a word, with its meaning (よる for ばん)
  private val apart = Var(Map.empty[Long, String])

  // the word asked for itself is written with the stylus, or typed
  private val stylus = Var(true)

  private def started(tasks: List[SeriesTask]): Unit = {
    val wanted = tasks.collect {
      case SeriesTask.Ask(word, _, _, _) if word.inSentence => word.word.id
    }.distinct
    sentences.set(Map.empty)
    apart.set(Map.empty)
    sentencesWanted.set(wanted.drop(1))
    awaited.set(wanted.headOption)
    wanted.headOption.foreach(word => bus.send(AppCommand.LoadSentence(word)))
    known.set(Set.empty)
  }

  private def frenchFirst(word: DictionaryWord): (List[Meaning], Boolean) = {
    val french = word.meanings.filter(_.language == "fre")
    if (french.nonEmpty && Language.current.code == "fr") (french, false)
    else
      (word.meanings.filter(_.language == "eng"), Language.current.code == "fr")
  }

  private def written(word: DictionaryWord): List[String] =
    if (word.usuallyKana) Nil else word.writings.take(1)

  private def wordShown(word: DictionaryWord): HtmlElement = div(
    cls := "word-shown",
    span(
      cls := "word-big",
      lang := "ja",
      word.readings.headOption.getOrElse("")
    ),
    written(word).map(form => span(cls := "word-writing", lang := "ja", form))
  )

  // what tells the word from others of nearly the same meanings
  private def clueShown(word: SeriesWord): Option[HtmlElement] =
    word.clue.map(clue => p(cls := "word-clue", clue))

  private def meaningsShown(word: SeriesWord): HtmlElement = {
    val (meanings, inEnglish) = frenchFirst(word.word)
    div(
      cls := "word-meanings",
      clueShown(word),
      meanings
        .take(3)
        .map(meaning => div(meaning.glosses.take(4).mkString(", "))),
      Option.when(inEnglish)(span(cls := "in-english", Tr("", "en anglais"))),
      Option.when(!inEnglish)(
        word.word.meanings
          .find(_.language == "eng")
          .map(english =>
            div(cls := "in-english", english.glosses.take(2).mkString(", "))
          )
      )
    )
  }

  private def intro(word: SeriesWord): HtmlElement = div(
    cls := "series-task",
    p(cls := "placement-prompt", Tr("A new word:", "Un nouveau mot :")),
    wordShown(word.word),
    meaningsShown(word)
  )

  private def sentenceLoaded(
      word: Long,
      sentence: Option[WordSentence]
  ): Unit = if (awaited.now().contains(word)) {
    sentence.foreach(written =>
      sentences.set(sentences.now() + (word -> written))
    )
    val rest = sentencesWanted.now()
    sentencesWanted.set(rest.drop(1))
    awaited.set(rest.headOption)
    rest.headOption.foreach(next => bus.send(AppCommand.LoadSentence(next)))
  }

  /** A sentence in kana, its words spaced, the word asked blanked until
    * `revealed`.
    */
  private def sentenceShown(
      sentence: WordSentence,
      revealed: Boolean
  ): HtmlElement = p(
    cls := "word-sentence",
    lang := "ja",
    sentence.parts.map(part =>
      span(
        cls("is-asked") := part.marked,
        Option.when(part.spaceBefore)(" "),
        if (part.marked && !revealed) span("＿＿＿") else PartText(part).node
      )
    )
  )

  // the other word given for the word asked for itself, if any
  private def apartFrom(task: SeriesTask.Ask): Option[String] =
    Option
      .when(task.direction == Direction.Production)(
        apart.now().get(task.word.word.id)
      )
      .flatten

  // the other word given for it, said not to be the one asked
  private def apartNote(word: DictionaryWord): Option[HtmlElement] =
    apart
      .now()
      .get(word.id)
      .map(other =>
        p(
          cls := "apart-note",
          span(lang := "ja", other),
          Tr(
            " says it too: the word asked is another.",
            " le dit aussi : le mot demandé est un autre."
          )
        )
      )

  // the word asked for itself in a sentence, when one is ready; after another
  // word with its meaning, the sentence in French too, which tells them apart
  private def inSentence(word: DictionaryWord): Option[HtmlElement] =
    sentences
      .now()
      .get(word.id)
      .map(sentence =>
        div(
          cls := "series-sentence",
          sentenceShown(sentence, revealed = false),
          Option.when(apart.now().contains(word.id))(
            p(cls := "apart-french", sentence.french)
          ),
          p(
            cls := "in-english",
            Tr(
              "The missing word, in its dictionary form:",
              "Le mot qui manque, sous sa forme du dictionnaire :"
            )
          )
        )
      )

  // the word asked for itself, written with the stylus: in kana, its script
  // the learner's to know, or with the kanji they write
  private def writtenByHand(
      task: SeriesTask.Ask,
      answerOf: (String, List[WritingAttempt]) => VocabularyAnswer,
      send: VocabularyAnswer => Boolean
  ): ExerciseStep = {
    val word = task.word.word
    val reading = word.readings.headOption.getOrElse("")
    val forms = Map(
      KanaInput.Mode.Hiragana -> reading,
      KanaInput.Mode.Katakana -> reading
    ) ++ task.word.inKanji.map(KanaInput.Mode.Kanji -> _)
    val panel = AnswerPanel(
      bus,
      stylus,
      Var(
        if (task.word.inKanji.nonEmpty) KanaInput.Mode.Kanji
        else KanaInput.Mode.Hiragana
      ),
      forms.keySet,
      AnswerPanel.Entry.Drawn(
        forms,
        AnswerPanel.Keyboard.Offered,
        AnswerPanel.Forgetting.Offered,
        {
          case AnswerPanel.Drawn.Written(form, characters) =>
            send(answerOf(form, characters))
          case AnswerPanel.Drawn.Forgotten(_, _) => send(answerOf("", Nil))
        }
      )
    )
    StepOf(panel.node, panel.actions)
  }

  // the word asked for itself, typed, its script said
  private def typedIn(
      task: SeriesTask.Ask,
      answerOf: (String, List[WritingAttempt]) => VocabularyAnswer,
      send: VocabularyAnswer => Boolean
  ): ExerciseStep = {
    val katakana =
      task.word.word.readings.headOption.exists(Romaji.isKatakana)
    AnswerForm(
      AnswerKanaField(
        bus,
        stylus,
        Var(
          if (katakana) KanaInput.Mode.Katakana else KanaInput.Mode.Hiragana
        ),
        Set(KanaInput.Mode.Hiragana, KanaInput.Mode.Katakana)
      ),
      typed => send(answerOf(typed, Nil)),
      () => send(answerOf("", Nil)),
      p(
        cls := "expected-script",
        Tr("Written in ", "S'écrit en "),
        span(cls := "script-name", if (katakana) "katakana" else "hiragana")
      )
    )
  }

  private def asked(
      task: SeriesTask.Ask,
      send: VocabularyAnswer => Boolean
  ): ExerciseStep = {
    val shownAt = js.Date.now()
    val word = task.word.word
    val sentence = sentences.now().get(word.id).map(_.japanese)
    def answerOf(
        typed: String,
        characters: List[WritingAttempt]
    ): VocabularyAnswer =
      VocabularyAnswer(
        word.id,
        task.direction,
        typed,
        js.Date.now() - shownAt,
        alreadyKnown =
          task.direction != Direction.InKanji && known.now().contains(word.id),
        written = characters,
        sentence = sentence.filter(_ => task.direction == Direction.Production),
        attempt = task.attempt,
        apartFrom = apartFrom(task)
      )
    task.direction match {
      // a known word, written in kanji from memory, always by hand
      case Direction.InKanji =>
        val (meanings, _) = frenchFirst(word)
        val form = task.word.inKanji.getOrElse(written(word).mkString)
        val panel = AnswerPanel(
          bus,
          Var(true),
          Var(KanaInput.Mode.Kanji),
          Set(KanaInput.Mode.Kanji),
          AnswerPanel.Entry.Drawn(
            Map(KanaInput.Mode.Kanji -> form),
            AnswerPanel.Keyboard.Never,
            AnswerPanel.Forgetting.Offered,
            {
              case AnswerPanel.Drawn.Written(_, characters) =>
                send(
                  answerOf(characters.map(_.character).mkString, characters)
                )
              case AnswerPanel.Drawn.Forgotten(_, _) => send(answerOf("", Nil))
            },
            task.word.pieces
          )
        )
        StepOf(
          div(
            cls := "series-task",
            p(
              cls := "placement-prompt",
              if (task.word.isNew)
                Tr(
                  "New: you write all its kanji now. Write it in kanji, from memory:",
                  "Nouveau : tu sais écrire tous ses kanji. Écris-le en kanji, de mémoire :"
                )
              else
                Tr(
                  "Write it in kanji, from memory:",
                  "Écris-le en kanji, de mémoire :"
                )
            ),
            div(
              cls := "series-meaning",
              meanings.headOption.fold("")(_.glosses.take(3).mkString(", "))
            ),
            clueShown(task.word),
            span(
              cls := "word-reading",
              lang := "ja",
              word.readings.headOption.getOrElse("")
            ),
            panel.node
          ),
          panel.actions
        )
      case Direction.Production =>
        val (meanings, inEnglish) = frenchFirst(word)
        val answering = StepsOf(
          stylus.signal.map(on =>
            if (on) writtenByHand(task, answerOf, send)
            else typedIn(task, answerOf, send)
          )
        )
        StepOf(
          div(
            cls := "series-task",
            p(
              cls := "placement-prompt",
              Tr("How do you say:", "Comment dit-on :")
            ),
            apartNote(word),
            inSentence(word),
            div(
              cls := "series-meaning",
              meanings.headOption.fold("")(_.glosses.take(3).mkString(", "))
            ),
            clueShown(task.word),
            Option.when(!inEnglish)(
              word.meanings
                .find(_.language == "eng")
                .map(english =>
                  div(
                    cls := "in-english",
                    english.glosses.take(2).mkString(", ")
                  )
                )
            ),
            answering.node
          ),
          answering.actions
        )
      case Direction.Meaning =>
        AnswerForm(
          AnswerTextField(
            AnswerTextField.Kind.Meaning(Tr("its meaning", "son sens"))
          ),
          typed => send(answerOf(typed, Nil)),
          () => send(answerOf("", Nil)),
          cls := "series-task",
          p(
            cls := "placement-prompt",
            Tr("What does it mean?", "Que veut dire :")
          ),
          wordShown(word)
        )
    }
  }

  // what was asked, in a line, for the answer's result
  private def askedShown(task: SeriesTask.Ask): HtmlElement = {
    val word = task.word.word
    val (meanings, _) = frenchFirst(word)
    val meaning = meanings.headOption.fold("")(_.glosses.take(3).mkString(", "))
    task.direction match {
      case Direction.Production => span(meaning)
      case Direction.InKanji    =>
        span(
          span(lang := "ja", word.readings.headOption.getOrElse("")),
          s" · $meaning"
        )
      case Direction.Meaning =>
        span(
          lang := "ja",
          (written(word) ++ word.readings.take(1)).mkString(" · ")
        )
    }
  }

  private def judgedView(
      task: SeriesTask.Ask,
      answer: VocabularyAnswer,
      verdict: VocabularyVerdict
  ): HtmlElement = AnswerResult(
    bus,
    verdict.review,
    askedShown(task),
    answer.written,
    corrected(task, answer, verdict),
    // answered in kana: the word as the learner writes it, kanji and all
    verdict.inKanji.map(written =>
      p(
        cls := "kanji-reminder",
        Tr(
          "With the kanji you write: ",
          "Avec les kanji que tu sais écrire : "
        ),
        span(lang := "ja", written)
      )
    ),
    div(
      cls := "result-word",
      wordShown(task.word.word),
      meaningsShown(task.word)
    ),
    // asked in a sentence: the sentence whole, and in French
    answer.sentence
      .flatMap(_ => sentences.now().get(task.word.word.id))
      .map(sentence =>
        div(
          cls := "series-sentence",
          sentenceShown(sentence, revealed = true),
          p(cls := "in-english", sentence.french)
        )
      )
  ).node

  // asked again, a few questions later
  private def comingBack(
      task: SeriesTask.Ask,
      after: Option[Int]
  ): Option[(Int, SeriesTask)] =
    after.map(_ -> task.copy(attempt = task.attempt + 1))

  // the code could not tell: the learner says whether they meant the same
  private def selfGrading(
      task: SeriesTask.Ask,
      typed: String,
      turn: Turn
  ): ExerciseStep = {
    val grades = EventBus[SelfGrade]()
    val failure = Var(Option.empty[String])
    // taken once, given again if it could not be kept
    var open = true
    def graded(right: Boolean)(): Unit =
      if (open) {
        open = false
        grades.writer.onNext(
          SelfGrade(
            task.word.word.id,
            task.direction,
            typed,
            right,
            task.attempt
          )
        )
      }
    StepOf(
      div(
        cls := "series-task",
        p(
          Tr(
            s"« $typed » is not among its meanings. Did you mean the same?",
            s"« $typed » n'est pas parmi ses sens. Voulais-tu dire la même chose ?"
          )
        ),
        wordShown(task.word.word),
        meaningsShown(task.word),
        grades.events.flatMapSwitch(grade =>
          bus
            .request(AppCommand.SelfGradeVocabulary(grade)) {
              case AppEvent.SelfGradeKept(`grade`, comesBack) => comesBack
            }
            .map(grade -> _)
        ) --> {
          case (grade, Right(comesBack)) =>
            turn.judged(if (grade.right) Judgement.Right else Judgement.Wrong)
            turn.next(back = comingBack(task, comesBack.after))
          case (_, Left(reason)) =>
            open = true
            failure.set(Some(reason))
        },
        child.maybe <-- failure.signal.map(
          _.map(reason => p(cls := "is-failed", reason))
        )
      ),
      Val(
        ExerciseFrame.Actions.Choosing(
          List(
            ExerciseFrame
              .Action(
                Tr("No", "Non"),
                graded(false),
                ExerciseFrame.Emphasis.Plain
              ),
            ExerciseFrame.Action(
              Tr("Yes, the same", "Oui, la même"),
              graded(true),
              ExerciseFrame.Emphasis.Primary
            )
          )
        )
      )
    )
  }

  // another word with its meaning given: a sentence only the word asked fits
  // is written, the word then asked again in it
  private def apartView(
      task: SeriesTask.Ask,
      other: String,
      turn: Turn
  ): ExerciseStep = StepOf(
    div(
      cls := "series-task",
      onMountCallback(_ =>
        bus.send(AppCommand.LoadSentence(task.word.word.id, Some(other)))
      ),
      bus.events.events.collect {
        case AppEvent.SentenceLoaded(word, Some(_), sentence)
            if word == task.word.word.id =>
          sentence
        case AppEvent.RequestFailed(AppCommand.LoadSentence(word, Some(_)), _)
            if word == task.word.word.id =>
          None
      } --> { sentence =>
        sentence.foreach(written =>
          sentences.update(_ + (task.word.word.id -> written))
        )
        turn.again()
      },
      p(
        span(lang := "ja", other),
        Tr(
          " says it too, but it is not the word asked.",
          " le dit aussi, mais ce n'est pas le mot demandé."
        )
      ),
      p(
        cls := "in-english",
        Tr(
          "The tutor writes a sentence only the word asked fits…",
          "Le tuteur écrit une phrase où seul le mot demandé convient…"
        )
      )
    ),
    Val(
      ExerciseFrame.Actions.Waiting(
        Tr("The tutor writes a sentence…", "Le tuteur écrit une phrase…")
      )
    )
  )

  // what was answered, in a few words
  private def yours(answer: VocabularyAnswer): String = {
    val sent =
      if (answer.written.nonEmpty) answer.written.map(_.character).mkString
      else answer.typed.trim
    if (sent.isEmpty) Tr("“I don't know”", "« je ne sais pas »")
    else Tr(s"you answered: $sent", s"tu as répondu : $sent")
  }

  // an answer not right, among those to go over
  private def toGoOver(
      task: SeriesTask.Ask,
      answer: VocabularyAnswer,
      verdict: VocabularyVerdict
  ): HtmlElement = div(
    cls := "summary-row",
    cls := ExerciseFrame.verdictClass(verdict.review.judgement),
    span(cls := "summary-sign", ExerciseFrame.sign(verdict.review.judgement)),
    span(
      cls := "summary-word",
      lang := "ja",
      (written(task.word.word) ++ task.word.word.readings.take(1))
        .mkString(" ")
    ),
    span(task.word.word.firstMeaning),
    span(cls := "summary-yours", yours(answer))
  )

  // a verdict as the series counts it: none, the word not counted yet
  private def counted(verdict: Verdict): Option[Judgement] = verdict match {
    case Verdict.Right => Some(Judgement.Right)
    case Verdict.NearMiss | Verdict.OtherWord(_) | Verdict.KanjiInKana(_) =>
      Some(Judgement.Nearly)
    case Verdict.Wrong  => Some(Judgement.Wrong)
    case Verdict.Unsure => None
  }

  // not graded: asked again, in a sentence telling them apart
  private def otherWord(verdict: VocabularyVerdict): Option[String] =
    verdict.verdict match {
      case Verdict.OtherWord(other) if verdict.grade.isEmpty => Some(other)
      case _                                                 => None
    }

  private def judged(
      task: SeriesTask.Ask,
      answer: VocabularyAnswer,
      verdict: VocabularyVerdict,
      turn: Turn
  ): ExerciseStep =
    otherWord(verdict) match {
      case Some(other) => apartView(task, other, turn)
      case None if verdict.verdict == Verdict.Unsure =>
        selfGrading(task, answer.typed, turn)
      case None =>
        StepOf(
          judgedView(task, answer, verdict),
          Val(
            ExerciseFrame.Actions.Judged(
              verdict.review.judgement,
              () => turn.next(back = comingBack(task, verdict.comesBack)),
              Nil
            )
          )
        )
    }

  private def counting(
      task: SeriesTask.Ask,
      answer: VocabularyAnswer,
      verdict: VocabularyVerdict,
      turn: Turn
  ): Unit =
    otherWord(verdict) match {
      case Some(other) => apart.update(_ + (task.word.word.id -> other))
      case None        =>
        counted(verdict.verdict).foreach(judgement =>
          turn.judged(
            judgement,
            Option.when(verdict.verdict != Verdict.Right)(
              toGoOver(task, answer, verdict)
            )
          )
        )
    }

  // the word under way, as the tutor is told it
  private def about(word: DictionaryWord, task: String): QuestionContext = {
    val sentence = sentences.now().get(word.id)
    QuestionContext(
      AskedFrom.Exercise,
      word = written(word).headOption,
      sentence = sentence.map(_.japanese),
      french = sentence.map(_.french),
      task = Some(task)
    )
  }

  private def taskOf(ask: SeriesTask.Ask): String = ask.direction match {
    case Direction.Production =>
      s"Write in Japanese the word meaning: ${ask.word.word.firstMeaning}${ask.word.clue
          .fold("")(clue => s" ($clue)")} (expected: ${written(ask.word.word).mkString(" or ")})"
    case Direction.Meaning =>
      s"Give the meaning, in French, of: ${written(ask.word.word).mkString(", ")}"
    case Direction.InKanji =>
      s"Write in kanji, from memory, the word read ${ask.word.word.readings.headOption.getOrElse("")}, meaning: ${ask.word.word.firstMeaning} (expected: ${ask.word.inKanji.getOrElse("")})"
  }

  // the answer and its verdict, as the tutor is told them
  private def corrected(
      task: SeriesTask.Ask,
      answer: VocabularyAnswer,
      verdict: VocabularyVerdict
  ): QuestionContext = {
    val asked = about(task.word.word, taskOf(task))
      .copy(from = AskedFrom.Correction)
    otherWord(verdict) match {
      case Some(other) =>
        asked.copy(
          answer = Some(other),
          verdict = Some(
            "another word with this meaning: asked again in a sentence only the expected word fits"
          )
        )
      case None if verdict.verdict == Verdict.Unsure =>
        asked.copy(
          answer = Some(answer.typed),
          verdict = Some("not judged: the learner compares their answer")
        )
      case None =>
        asked.copy(
          answer = Some(
            if (answer.written.nonEmpty)
              answer.written.map(_.character).mkString
            else answer.typed
          ).filter(_.nonEmpty),
          verdict = Some(verdict.verdict.toString)
        )
    }
  }

  // The learner knows this new word: it is asked once each way, not shown,
  // nor asked a second time for itself (the server's `again`).
  private def introduced(word: SeriesWord, turn: Turn): ExerciseStep = StepOf(
    div(
      intro(word),
      TutorContext(
        bus,
        Val(Some(about(word.word, "A new word, shown with its meanings")))
      ).node
    ),
    Val(
      ExerciseFrame.Actions.Choosing(
        List(
          ExerciseFrame.Action(
            Tr("I already know it", "Je le connais déjà"),
            () => {
              known.update(_ + word.word.id)
              turn.next(dropping = {
                case SeriesTask.Ask(asked, _, true, _) => asked == word
                case _                                 => false
              })
            },
            ExerciseFrame.Emphasis.Plain
          ),
          ExerciseFrame.Action(
            Tr("Noted", "C'est noté"),
            () => turn.next(),
            ExerciseFrame.Emphasis.Primary
          )
        )
      )
    )
  )

  private val plan = new ExerciseSeries.Plan[SeriesTask] {

    def load: EventStream[AppResult[List[SeriesTask]]] =
      bus.request(AppCommand.LoadSeries(of)) {
        case AppEvent.SeriesLoaded(`of`, tasks) => tasks
      }

    override def started(tasks: List[SeriesTask]): Unit =
      VocabularySeries.this.started(tasks)

    def exercise(task: SeriesTask, turn: Turn): ExerciseStep = task match {
      case SeriesTask.Intro(word) => introduced(word, turn)
      case ask: SeriesTask.Ask    =>
        ExerciseQuestion[VocabularyAnswer, VocabularyVerdict](
          bus,
          send => asked(ask, send),
          answer =>
            bus.request(AppCommand.AnswerVocabulary(answer)) {
              case AppEvent.VocabularyJudged(`answer`, verdict) => verdict
            },
          (answer, verdict) => judged(ask, answer, verdict, turn),
          {
            case Some((answer, verdict)) =>
              Some(corrected(ask, answer, verdict))
            case None => Some(about(ask.word.word, taskOf(ask)))
          },
          (answer, verdict) => counting(ask, answer, verdict, turn)
        )
    }

    override def counted(task: SeriesTask): Boolean = task match {
      case _: SeriesTask.Ask   => true
      case _: SeriesTask.Intro => false
    }

    def overSaid: String = Tr("Series over", "Série terminée")

    override def missedSaid: String =
      Tr("missed, they come back", "ratés, ils reviennent")

    def after(again: () => Unit): List[ExerciseFrame.Action] = {
      val another = ExerciseFrame.Action(
        Tr("Another series", "Nouvelle série"),
        again,
        ExerciseFrame.Emphasis.Plain
      )
      goOn.fold(
        List(
          ExerciseFrame.Action(
            Tr("Vocabulary", "Vocabulaire"),
            () => bus.send(AppCommand.ShowPage(Page.Vocabulary)),
            ExerciseFrame.Emphasis.Plain
          ),
          another.copy(emphasis = ExerciseFrame.Emphasis.Primary)
        )
      )(next =>
        List(
          another,
          ExerciseFrame.Action(
            Tr("Go on", "Continuer"),
            next,
            ExerciseFrame.Emphasis.Primary
          )
        )
      )
    }

    override def binders: Modifier[HtmlElement] =
      bus.events.events.collect {
        case AppEvent.SentenceLoaded(word, None, sentence) => word -> sentence
        case AppEvent.RequestFailed(AppCommand.LoadSentence(word, None), _) =>
          word -> None
      } --> ((word, sentence) => sentenceLoaded(word, sentence))
  }

  private val series = ExerciseSeries(bus, starts, plan)

  val actions: Signal[ExerciseFrame.Actions] = series.actions

  val progress: Signal[ExerciseFrame.Progress] = series.progress

  val over: Signal[Boolean] = series.over

  /** Each time a series is over. */
  val finished: EventStream[Unit] = series.finished

  override lazy val node: HtmlElement = div(
    cls := "vocabulary-series",
    cls("is-over") <-- over,
    series.node
  )
}
