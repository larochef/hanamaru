package hanamaru.frontend.components

import hanamaru.frontend.i18n.{Language, Tr}
import hanamaru.frontend.model.*
import hanamaru.shared.dictionary.{DictionaryWord, Meaning}
import hanamaru.shared.kana.Romaji
import hanamaru.shared.questions.{AskedFrom, QuestionContext}
import hanamaru.shared.vocabulary.*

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

  private enum Phase {
    case Asking
    case Judging
    case Judged(
        task: SeriesTask.Ask,
        answer: VocabularyAnswer,
        verdict: VocabularyVerdict
    )
    case SelfGrading(task: SeriesTask.Ask, typed: String)
    // another word with its meaning given: a sentence only the word asked
    // fits is being written, to ask it again in
    case Apart(task: SeriesTask.Ask, other: String)
    case Done
  }

  /** How the answers went: right, nearly, missed. */
  final private case class Tally(right: Int, near: Int, missed: Int)

  private val queue = Var(List.empty[SeriesTask])
  private val phase = Var[Phase](Phase.Asking)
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
  private val tally = Var(Tally(0, 0, 0))
  // the answers not right, for the series' summary
  private val missed =
    Var(List.empty[(SeriesTask.Ask, VocabularyAnswer, VocabularyVerdict)])
  // the actions of the question under way, as its answer is written
  private val answering =
    Var[ExerciseFrame.Actions](ExerciseFrame.Actions.None)
  private val startedAgain = EventBus[Unit]()
  private val submitted = EventBus[VocabularyAnswer]()
  private val selfGraded = EventBus[SelfGrade]()

  private val loaded: EventStream[AppResult[List[SeriesTask]]] = EventStream
    .merge(starts, startedAgain.events)
    .flatMapSwitch(_ =>
      bus.request(AppCommand.LoadSeries(of)) {
        case AppEvent.SeriesLoaded(`of`, tasks) => tasks
      }
    )

  private val failure: Signal[Option[String]] = bus.events.events
    .collect {
      case AppEvent.RequestFailed(
            AppCommand.LoadSeries(`of`) | _: AppCommand.AnswerVocabulary |
            _: AppCommand.SelfGradeVocabulary,
            reason
          ) =>
        Some(reason)
      case AppEvent.SeriesLoaded(`of`, _) | AppEvent.VocabularyJudged(_, _) =>
        None
    }
    .startWith(None)

  private def started(tasks: List[SeriesTask]): Unit = {
    val wanted = tasks.collect {
      case SeriesTask.Ask(word, _, _, _) if word.inSentence => word.word.id
    }.distinct
    sentences.set(Map.empty)
    apart.set(Map.empty)
    sentencesWanted.set(wanted.drop(1))
    awaited.set(wanted.headOption)
    wanted.headOption.foreach(word => bus.send(AppCommand.LoadSentence(word)))
    queue.set(tasks)
    known.set(Set.empty)
    tally.set(Tally(0, 0, 0))
    missed.set(Nil)
    answering.set(ExerciseFrame.Actions.None)
    phase.set(if (tasks.isEmpty) Phase.Done else Phase.Asking)
  }

  // The next question; a missed one comes back as many questions later as
  // the server says. A Var set while an event is handled takes its value once
  // the event is through: the queue is worked out here, from `tasks`, before
  // it is set.
  private def movedOn(
      comesBack: Option[Int],
      tasks: List[SeriesTask] = queue.now()
  ): Unit = {
    val remaining = (tasks, comesBack) match {
      case ((ask: SeriesTask.Ask) :: rest, Some(after)) =>
        rest.patch(
          after.min(rest.size),
          List(ask.copy(attempt = ask.attempt + 1)),
          0
        )
      case (_ :: rest, _) => rest
      case (Nil, _)       => Nil
    }
    queue.set(remaining)
    answering.set(ExerciseFrame.Actions.None)
    phase.set(if (remaining.isEmpty) Phase.Done else Phase.Asking)
  }

  private def judged(
      answer: VocabularyAnswer,
      verdict: VocabularyVerdict
  ): Unit =
    queue.now().headOption.collect { case ask: SeriesTask.Ask => ask }.foreach {
      ask =>
        verdict.verdict match {
          // not graded: asked again, in a sentence telling them apart
          case Verdict.OtherWord(other) if verdict.grade.isEmpty =>
            apart.update(_ + (ask.word.word.id -> other))
            phase.set(Phase.Apart(ask, other))
            bus.send(AppCommand.LoadSentence(ask.word.word.id, Some(other)))
          case _ => counted(ask, answer, verdict)
        }
    }

  private def counted(
      ask: SeriesTask.Ask,
      answer: VocabularyAnswer,
      verdict: VocabularyVerdict
  ): Unit = {
    tally.update(counted =>
      verdict.verdict match {
        case Verdict.Right => counted.copy(right = counted.right + 1)
        case Verdict.NearMiss | Verdict.OtherWord(_) | Verdict.KanjiInKana(_) =>
          counted.copy(near = counted.near + 1)
        case Verdict.Wrong  => counted.copy(missed = counted.missed + 1)
        case Verdict.Unsure => counted
      }
    )
    if (verdict.verdict != Verdict.Right && verdict.verdict != Verdict.Unsure) {
      missed.update(_ :+ (ask, answer, verdict))
    }
    phase.set(
      if (verdict.verdict == Verdict.Unsure)
        Phase.SelfGrading(ask, answer.typed)
      else Phase.Judged(ask, answer, verdict)
    )
  }

  // the sentence telling the words apart written, or none: the word asked again
  private def apartWritten(word: Long, sentence: Option[WordSentence]): Unit =
    phase.now() match {
      case Phase.Apart(task, _) if task.word.word.id == word =>
        sentence.foreach(written =>
          sentences.set(sentences.now() + (word -> written))
        )
        phase.set(Phase.Asking)
      case _ => ()
    }

  private def apartView(other: String): HtmlElement = div(
    cls := "series-task",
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
  )

  // The learner knows this new word: it is asked once each way, not shown,
  // nor asked a second time for itself (the server's `again`).
  private def alreadyKnown(word: SeriesWord): Unit = {
    known.update(_ + word.word.id)
    movedOn(
      None,
      queue.now().filter {
        case SeriesTask.Ask(asked, _, true, _) => asked != word
        case _                                 => true
      }
    )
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
      sentence: Option[String],
      shownAt: Double,
      submit: String => Unit
  ): HtmlElement = {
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
            submitted.writer.onNext(
              VocabularyAnswer(
                word.id,
                Direction.Production,
                form,
                js.Date.now() - shownAt,
                alreadyKnown = known.now().contains(word.id),
                written = characters,
                sentence = sentence,
                attempt = task.attempt,
                apartFrom = apartFrom(task)
              )
            )
          case AnswerPanel.Drawn.Forgotten(_, _) => submit("")
        }
      )
    )
    panel.node.amend(panel.actions --> answering.writer)
  }

  // the word asked for itself, typed, its script said
  private def typedIn(
      task: SeriesTask.Ask,
      submit: String => Unit
  ): HtmlElement = {
    val katakana =
      task.word.word.readings.headOption.exists(Romaji.isKatakana)
    val mode = Var(
      if (katakana) KanaInput.Mode.Katakana else KanaInput.Mode.Hiragana
    )
    val field = KanaInput(mode)
    div(
      p(
        cls := "expected-script",
        Tr("Written in ", "S'écrit en "),
        span(cls := "script-name", if (katakana) "katakana" else "hiragana")
      ),
      form(
        cls := "written-answer",
        onSubmit.preventDefault --> (_ => submit(field.value)),
        onMountCallback(_ =>
          answering.set(
            ExerciseFrame.Actions.Answering(
              AnswerActions.GiveUp.Offered(() => submit("")),
              () => submit(field.value),
              Val(true)
            )
          )
        ),
        AnswerPanel(
          bus,
          stylus,
          mode,
          Set(KanaInput.Mode.Hiragana, KanaInput.Mode.Katakana),
          AnswerPanel.Entry.Typed(() => field, field.node)
        ).node
      )
    )
  }

  private def asked(task: SeriesTask.Ask): HtmlElement = {
    val shownAt = js.Date.now()
    val word = task.word.word
    val sentence = sentences.now().get(word.id).map(_.japanese)
    def submit(typed: String): Unit =
      submitted.writer.onNext(
        VocabularyAnswer(
          word.id,
          task.direction,
          typed,
          js.Date.now() - shownAt,
          alreadyKnown = known.now().contains(word.id),
          sentence =
            sentence.filter(_ => task.direction == Direction.Production),
          attempt = task.attempt,
          apartFrom = apartFrom(task)
        )
      )
    task.direction match {
      // a known word, written in kanji from memory, always by hand
      case Direction.InKanji =>
        val (meanings, _) = frenchFirst(word)
        val form = task.word.inKanji.getOrElse(written(word).mkString)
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
          ), {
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
                    submitted.writer.onNext(
                      VocabularyAnswer(
                        word.id,
                        Direction.InKanji,
                        characters.map(_.character).mkString,
                        js.Date.now() - shownAt,
                        alreadyKnown = false,
                        written = characters,
                        attempt = task.attempt
                      )
                    )
                  case AnswerPanel.Drawn.Forgotten(_, _) => submit("")
                },
                task.word.pieces
              )
            )
            panel.node.amend(panel.actions --> answering.writer)
          }
        )
      case Direction.Production =>
        val (meanings, inEnglish) = frenchFirst(word)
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
                div(cls := "in-english", english.glosses.take(2).mkString(", "))
              )
          ),
          child <-- stylus.signal.map(on =>
            if (on) writtenByHand(task, sentence, shownAt, submit)
            else typedIn(task, submit)
          )
        )
      case Direction.Meaning =>
        val field = input(
          cls := "meaning-input",
          placeholder := Tr("its meaning", "son sens"),
          autoComplete := "off",
          onMountFocus
        )
        div(
          cls := "series-task",
          p(
            cls := "placement-prompt",
            Tr("What does it mean?", "Que veut dire :")
          ),
          wordShown(word),
          form(
            onSubmit.preventDefault --> (_ => submit(field.ref.value)),
            onMountCallback(_ =>
              answering.set(
                ExerciseFrame.Actions.Answering(
                  AnswerActions.GiveUp.Offered(() => submit("")),
                  () => submit(field.ref.value),
                  Val(true)
                )
              )
            ),
            field
          )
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
    toldOf(queue.now(), Phase.Judged(task, answer, verdict), sentences.now())
      .getOrElse(QuestionContext(AskedFrom.Correction)),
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

  private def selfGrading(task: SeriesTask.Ask, typed: String): HtmlElement =
    div(
      cls := "series-task",
      p(
        Tr(
          s"« $typed » is not among its meanings. Did you mean the same?",
          s"« $typed » n'est pas parmi ses sens. Voulais-tu dire la même chose ?"
        )
      ),
      wordShown(task.word.word),
      meaningsShown(task.word)
    )

  private def selfGradingActions(
      task: SeriesTask.Ask,
      typed: String
  ): ExerciseFrame.Actions = {
    def graded(right: Boolean)(): Unit = selfGraded.writer.onNext(
      SelfGrade(task.word.word.id, task.direction, typed, right, task.attempt)
    )
    ExerciseFrame.Actions.Choosing(
      List(
        ExerciseFrame
          .Action(Tr("No", "Non"), graded(false), ExerciseFrame.Emphasis.Plain),
        ExerciseFrame.Action(
          Tr("Yes, the same", "Oui, la même"),
          graded(true),
          ExerciseFrame.Emphasis.Primary
        )
      )
    )
  }

  // what was answered, in a few words
  private def yours(answer: VocabularyAnswer): String = {
    val sent =
      if (answer.written.nonEmpty) answer.written.map(_.character).mkString
      else answer.typed.trim
    if (sent.isEmpty) Tr("“I don't know”", "« je ne sais pas »")
    else Tr(s"you answered: $sent", s"tu as répondu : $sent")
  }

  private def done: HtmlElement = div(
    cls := "run-summary",
    h2(cls := "summary-title", Tr("Series over", "Série terminée")),
    child <-- tally.signal.map(counted =>
      div(
        cls := "summary-score",
        div(
          cls := "is-right",
          span(cls := "summary-count", counted.right.toString),
          Tr("right", "justes")
        ),
        div(
          cls := "is-near",
          span(cls := "summary-count", counted.near.toString),
          Tr("nearly", "presque")
        ),
        div(
          cls := "is-wrong",
          span(cls := "summary-count", counted.missed.toString),
          Tr("missed, they come back", "ratés, ils reviennent")
        )
      )
    ),
    child.maybe <-- missed.signal.map(answers =>
      Option.when(answers.nonEmpty)(
        div(
          p(cls := "frame-label", Tr("To go over", "À revoir")),
          div(
            cls := "summary-rows",
            answers.map((task, answer, verdict) =>
              div(
                cls := "summary-row",
                cls := ExerciseFrame.verdictClass(verdict.review.judgement),
                span(
                  cls := "summary-sign",
                  ExerciseFrame.sign(verdict.review.judgement)
                ),
                span(
                  cls := "summary-word",
                  lang := "ja",
                  (written(task.word.word) ++ task.word.word.readings.take(1))
                    .mkString(" ")
                ),
                span(task.word.word.firstMeaning),
                span(cls := "summary-yours", yours(answer))
              )
            )
          )
        )
      )
    )
  )

  private val doneActions: ExerciseFrame.Actions = {
    val again = ExerciseFrame.Action(
      Tr("Another series", "Nouvelle série"),
      () => startedAgain.writer.onNext(()),
      ExerciseFrame.Emphasis.Plain
    )
    ExerciseFrame.Actions.Choosing(
      goOn.fold(
        List(
          ExerciseFrame.Action(
            Tr("Vocabulary", "Vocabulaire"),
            () => bus.send(AppCommand.ShowPage(Page.Vocabulary)),
            ExerciseFrame.Emphasis.Plain
          ),
          again.copy(emphasis = ExerciseFrame.Emphasis.Primary)
        )
      )(next =>
        List(
          again,
          ExerciseFrame
            .Action(
              Tr("Go on", "Continuer"),
              next,
              ExerciseFrame.Emphasis.Primary
            )
        )
      )
    )
  }

  // what the frame's bottom bar holds, as the series goes
  val actions: Signal[ExerciseFrame.Actions] = queue.signal
    .combineWith(phase.signal, answering.signal)
    .map { (tasks, now, asked) =>
      now match {
        case Phase.Asking =>
          tasks.headOption match {
            case Some(SeriesTask.Intro(word)) =>
              ExerciseFrame.Actions.Choosing(
                List(
                  ExerciseFrame.Action(
                    Tr("I already know it", "Je le connais déjà"),
                    () => alreadyKnown(word),
                    ExerciseFrame.Emphasis.Plain
                  ),
                  ExerciseFrame.Action(
                    Tr("Noted", "C'est noté"),
                    () => movedOn(None),
                    ExerciseFrame.Emphasis.Primary
                  )
                )
              )
            case Some(_: SeriesTask.Ask) => asked
            case None                    => doneActions
          }
        case Phase.Judging =>
          ExerciseFrame.Actions.Waiting(Tr("Checking…", "Vérification…"))
        case Phase.Judged(_, _, verdict) =>
          ExerciseFrame.Actions.Judged(
            verdict.review.judgement,
            () => movedOn(verdict.comesBack),
            Nil
          )
        case Phase.SelfGrading(task, typed) => selfGradingActions(task, typed)
        case Phase.Apart(_, _)              =>
          ExerciseFrame.Actions.Waiting(
            Tr("The tutor writes a sentence…", "Le tuteur écrit une phrase…")
          )
        case Phase.Done => doneActions
      }
    }

  // how far the series is: the answers given, of those and the questions left
  val over: Signal[Boolean] = phase.signal.map(_ == Phase.Done)

  val progress: Signal[ExerciseFrame.Progress] = tally.signal
    .combineWith(queue.signal, phase.signal)
    .map { (counted, tasks, now) =>
      val answered = counted.right + counted.near + counted.missed
      val left = tasks.count {
        case _: SeriesTask.Ask => true
        case _                 => false
      } - (now match {
        case Phase.Judged(_, _, _) => 1
        case _                     => 0
      })
      ExerciseFrame.Progress.Counted(answered, answered + left.max(0))
    }

  /** Each time a series is over. */
  val finished: EventStream[Unit] =
    phase.signal.changes.collect { case Phase.Done => () }

  private def shown(tasks: List[SeriesTask], now: Phase): HtmlElement =
    now match {
      case Phase.Done                          => done
      case Phase.Judging                       => div()
      case Phase.Judged(task, answer, verdict) =>
        judgedView(task, answer, verdict)
      case Phase.SelfGrading(task, typed) => selfGrading(task, typed)
      case Phase.Apart(_, other)          => apartView(other)
      case Phase.Asking                   =>
        tasks.headOption match {
          case Some(SeriesTask.Intro(word)) => intro(word)
          case Some(ask: SeriesTask.Ask)    => asked(ask)
          case None                         => done
        }
    }

  // the word under way, as the tutor is told it: shown, asked one way (in
  // its sentence, if any), then answered and judged
  private def toldOf(
      tasks: List[SeriesTask],
      now: Phase,
      written: Map[Long, WordSentence]
  ): Option[QuestionContext] = {
    def about(word: DictionaryWord, task: String) = {
      val sentence = written.get(word.id)
      QuestionContext(
        AskedFrom.Exercise,
        word = this.written(word).headOption,
        sentence = sentence.map(_.japanese),
        french = sentence.map(_.french),
        task = Some(task)
      )
    }
    def taskOf(ask: SeriesTask.Ask) = ask.direction match {
      case Direction.Production =>
        s"Write in Japanese the word meaning: ${ask.word.word.firstMeaning}${ask.word.clue
            .fold("")(clue => s" ($clue)")} (expected: ${this.written(ask.word.word).mkString(" or ")})"
      case Direction.Meaning =>
        s"Give the meaning, in French, of: ${this.written(ask.word.word).mkString(", ")}"
      case Direction.InKanji =>
        s"Write in kanji, from memory, the word read ${ask.word.word.readings.headOption.getOrElse("")}, meaning: ${ask.word.word.firstMeaning} (expected: ${ask.word.inKanji.getOrElse("")})"
    }
    (tasks, now) match {
      case (SeriesTask.Intro(word) :: _, Phase.Asking) =>
        Some(about(word.word, "A new word, shown with its meanings"))
      case ((ask: SeriesTask.Ask) :: _, Phase.Asking) =>
        Some(about(ask.word.word, taskOf(ask)))
      case (Nil, Phase.Asking)                      => None
      case (_, Phase.Judged(task, answer, verdict)) =>
        Some(
          about(task.word.word, taskOf(task)).copy(
            from = AskedFrom.Correction,
            answer = Some(
              if (answer.written.nonEmpty)
                answer.written.map(_.character).mkString
              else answer.typed
            ).filter(_.nonEmpty),
            verdict = Some(verdict.verdict.toString)
          )
        )
      case (_, Phase.SelfGrading(task, typed)) =>
        Some(
          about(task.word.word, taskOf(task)).copy(
            from = AskedFrom.Correction,
            answer = Some(typed),
            verdict = Some("not judged: the learner compares their answer")
          )
        )
      case (_, Phase.Apart(task, other)) =>
        Some(
          about(task.word.word, taskOf(task)).copy(
            from = AskedFrom.Correction,
            answer = Some(other),
            verdict = Some(
              "another word with this meaning: asked again in a sentence only the expected word fits"
            )
          )
        )
      case (_, Phase.Done | Phase.Judging) => None
    }
  }

  private val told: Signal[Option[QuestionContext]] = queue.signal
    .combineWith(phase.signal, sentences.signal)
    .map(toldOf)

  override lazy val node: HtmlElement = div(
    cls := "vocabulary-series",
    cls("is-over") <-- phase.signal.map(_ == Phase.Done),
    TutorContext(bus, told).node,
    loaded.collect { case Right(words) => words } --> (started(_)),
    bus.events.events.collect {
      case AppEvent.SentenceLoaded(word, None, sentence) => word -> sentence
      case AppEvent.RequestFailed(AppCommand.LoadSentence(word, None), _) =>
        word -> None
    } --> ((word, sentence) => sentenceLoaded(word, sentence)),
    bus.events.events.collect {
      case AppEvent.SentenceLoaded(word, Some(_), sentence) => word -> sentence
      case AppEvent.RequestFailed(AppCommand.LoadSentence(word, Some(_)), _) =>
        word -> None
    } --> ((word, sentence) => apartWritten(word, sentence)),
    submitted.events.flatMapSwitch(answer =>
      bus
        .request(AppCommand.AnswerVocabulary(answer)) {
          case AppEvent.VocabularyJudged(`answer`, verdict) => verdict
        }
        .collect { case Right(verdict) => answer -> verdict }
    ) --> ((answer, verdict) => judged(answer, verdict)),
    submitted.events.mapTo(Phase.Judging) --> phase.writer,
    selfGraded.events.flatMapSwitch(grade =>
      bus
        .request(AppCommand.SelfGradeVocabulary(grade)) {
          case AppEvent.SelfGradeKept(`grade`, comesBack) => grade -> comesBack
        }
        .collect { case Right(kept) => kept }
    ) --> { (kept, comesBack) =>
      if (kept.right)
        tally.update(counted => counted.copy(right = counted.right + 1))
      else tally.update(counted => counted.copy(missed = counted.missed + 1))
      movedOn(comesBack.after)
    },
    child.maybe <-- failure.map(_.map(reason => p(cls := "is-failed", reason))),
    child <-- queue.signal.combineWith(phase.signal).map(shown)
  )
}
