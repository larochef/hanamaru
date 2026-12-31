package hanamaru.backend.lessons

import hanamaru.backend.answers.{AnswerReviews, SameWords}
import hanamaru.backend.answers.AnswerReviews.Read
import hanamaru.backend.kanji.{KanjiHand, KanjiReadings}
import hanamaru.backend.models.LlamaClient
import hanamaru.backend.reference.*
import hanamaru.shared.answers.*
import hanamaru.shared.kana.Romaji
import hanamaru.shared.lessons.*
import hanamaru.shared.text.SentencePart

import java.text.Normalizer

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker

/** An exercise's answer judged: by the code when it is the one expected; else
  * by the tutor, who says whether it is right all the same, corrects it and
  * explains, in French; its result said as every exercise says it
  * ([[ExerciseJudge.reviewed]]).
  */
final class ExerciseJudge(
    client: LlamaClient,
    analyser: () => Option[Analyser],
    dictionary: () => Option[Dictionary],
    kanji: KanjiHand
) {
  import ExerciseJudge.*

  def judged(answer: ExerciseAnswer): ExerciseVerdict = {
    val read = readBack(answer.answer, answer.exercise)
    val judged = alone(answer, read)
    reviewed(
      answer,
      if (answer.exercise.kind == ExerciseKind.Translation)
        judged.copy(explanation =
          (judged.explanation.toList ++
            kanjiForgotten(read, answer.exercise.parts))
            .reduceOption(_ + " " + _)
        )
      else judged,
      read
    )
  }

  // an answer judged, before its result is said; `read`, the answer read back
  private def alone(answer: ExerciseAnswer, read: List[Read]): Alone = {
    val exercise = answer.exercise
    exercise.kind match {
      case ExerciseKind.Particle => particles(exercise, answer.answer)
      case ExerciseKind.Form if answer.answer == exercise.expected =>
        Alone(right = true, byTutor = false, None, None)
      case ExerciseKind.Form =>
        val filled = exercise.parts
          .map(part => if (part.marked) answer.answer else part.text)
          .mkString
        val what = "form"
        client
          .structured[ParticleJudgement](
            system,
            s"""Sentence: $filled
               |Meaning: ${exercise.french}
               |The blank was filled with 「${answer.answer}」; the expected $what is 「${exercise.expected}」.
               |Is 「${answer.answer}」 also correct here, with this meaning? Explain why or why not.""".stripMargin,
            particleSchema
          )
          .fold(
            _ => Alone(right = false, byTutor = false, None, None),
            judgement =>
              Alone(
                judgement.alsoCorrect,
                byTutor = true,
                None,
                Some(judgement.explanation)
              )
          )
      // one form is right for each blank: no tutor needed, the rules of those
      // wrong said
      case ExerciseKind.TeForm =>
        val expected = exercise.expected.split(" ").toList
        val typed = inBlanks(answer.answer).padTo(expected.size, "")
        val wrong = exercise.madeFrom
          .zip(expected)
          .zip(typed)
          .collect { case ((from, te), each) if each != te => (from, te) }
        Alone(
          typed == expected,
          byTutor = false,
          None,
          Option.when(wrong.nonEmpty)(
            wrong.map((from, te) => TeForms.rule(from, te)).mkString(" ")
          )
        )
      case ExerciseKind.Meaning if answer.answer.isBlank =>
        Alone(right = false, byTutor = false, None, None)
      case ExerciseKind.Meaning
          if inFrench(answer.answer) == inFrench(exercise.expected) =>
        Alone(right = true, byTutor = false, None, None)
      case ExerciseKind.Meaning =>
        client
          .structured[MeaningJudgement](
            system,
            s"""Japanese sentence: ${exercise.japanese}
               |Its meaning: ${exercise.french}
               |The learner translated it into French: ${answer.answer}
               |Does the learner's French say what the Japanese says? Another wording is fine, and so are small French mistakes; a different meaning (tense, negation, who does what) is not. Explain in French.""".stripMargin,
            meaningSchema
          )
          .fold(
            // the tutor away: the learner compares with the meaning shown
            _ =>
              Alone(
                right = false,
                byTutor = false,
                None,
                None,
                toSelfGrade = true
              ),
            judgement =>
              Alone(
                judgement.correct,
                byTutor = true,
                None,
                Some(judgement.explanation)
              )
          )
      // read in kana, either kana: the reading, not the script, is asked
      case ExerciseKind.Reading =>
        val read = normalised(answer.answer)
        val expected = (exercise.expected :: exercise.alsoRight).map(normalised)
        if (read.nonEmpty && expected.contains(read))
          Alone(right = true, byTutor = false, None, None)
        else if (
          read.nonEmpty && expected.map(asSpoken).contains(asSpoken(read))
        )
          Alone(
            right = true,
            byTutor = false,
            None,
            Some(
              "Juste, à l'orthographe des particules près : は, へ et を se lisent « wa », « é » et « o » mais s'écrivent ainsi."
            )
          )
        else Alone(right = false, byTutor = false, None, None)
      // a kanji written is kept as the kanji's review, not judged here
      case ExerciseKind.KanjiWriting =>
        Alone(right = true, byTutor = false, None, None)
      case ExerciseKind.RouteFollowed =>
        Alone(
          answer.answer == exercise.expected,
          byTutor = false,
          None,
          Option.when(answer.answer != exercise.expected)(
            s"Ce chemin mène ${RouteMaps.toWord(exercise.expected)}."
          )
        )
      case ExerciseKind.RouteTold   => routeTold(exercise, answer.answer)
      case ExerciseKind.Translation =>
        val inKana = read.map(_.kana).mkString
        val typed = normalised(inKana)
        val expected = normalised(exercise.expected)
        lazy val otherwiseRight = saidOtherwise(typed, exercise.parts)
        if (written(inKana) == written(exercise.expected)) {
          Alone(right = true, byTutor = false, None, None)
        } else if (typed == expected) {
          // right, but in the other script: said, the words in katakana named
          val inKatakana = exercise.parts.map(_.text).filter(Romaji.isKatakana)
          Alone(
            right = true,
            byTutor = false,
            None,
            Some(
              if (inKatakana.isEmpty)
                "Juste, mais tout s'écrit ici en hiragana."
              else
                s"Juste, mais ${inKatakana.mkString(", ")} s'écri${
                    if (inKatakana.size == 1) "t" else "vent"
                  } en katakana, et le reste en hiragana."
            )
          )
        } else if (
          typed.nonEmpty && uncontracted(typed) == uncontracted(expected)
        ) {
          Alone(
            right = true,
            byTutor = false,
            None,
            Some(
              "Juste : じゃありません est la forme parlée de ではありません, qu'on écrit plutôt."
            )
          )
        } else if (
          typed.nonEmpty && typed != expected && typed == shortened(expected)
        ) {
          Alone(
            right = true,
            byTutor = false,
            None,
            Some(
              "Juste : 〜てます est la forme parlée de 〜ています, qu'on écrit plutôt."
            )
          )
        } else if (typed.nonEmpty && asSpoken(typed) == asSpoken(expected)) {
          Alone(
            right = true,
            byTutor = false,
            None,
            Some(
              "Juste, à l'orthographe des particules près : は, へ et を se prononcent « wa », « é » et « o » mais s'écrivent ainsi (en romaji : ha, he, wo)."
            )
          )
        } else if (typed.isEmpty) {
          Alone(right = false, byTutor = false, None, None)
        } else if (otherwiseRight.nonEmpty) {
          val (said, swapped) = otherwiseRight.get
          Alone(
            right = true,
            byTutor = false,
            None,
            Some(swapped.distinct.map(otherwiseSaid).mkString(" ")),
            asSaid = Some(said)
          )
        } else if (formsSlipped(typed, exercise).nonEmpty) {
          val forms = formsSlipped(typed, exercise)
          Alone(
            right = false,
            byTutor = false,
            None,
            Some(
              s"Faux : une petite faute dans ${forms.mkString(", ")}. Une forme doit être exacte : compare avec la phrase ci-dessous."
            )
          )
        } else if (pointRight(typed, nounsOf(exercise))) {
          val point = exercise.parts.filter(_.marked).map(_.text).distinct
          Alone(
            right = true,
            byTutor = false,
            None,
            Some(
              s"Juste pour la grammaire travaillée (${point.mkString("、")}). Ailleurs, une petite faute : compare avec la phrase ci-dessous."
            )
          )
        } else {
          client
            .structured[TranslationJudgement](
              system,
              s"""French sentence: ${exercise.french}
                 |Expected Japanese: ${exercise.japanese}
                 |The learner wrote: ${answer.answer.trim}${wordByWord(
                  answer.answer
                )}
                 |Read in kana: $inKana
                 |The expected Japanese is the reference: the learner's sentence is correct when it says what the expected Japanese says, in any wording; a missing subject or missing punctuation is fine. Where the French and the expected Japanese differ (a word translated loosely), the expected Japanese is right: never correct the learner towards the French. いい and よい are the same word; この, その and あの (これ, それ, あれ) are all right where the French says « ce » without saying how far.
                 |Is the learner's sentence a correct Japanese translation? If it is not correct, give the learner's sentence corrected as little as possible, and explain the mistakes.""".stripMargin,
              translationSchema,
              maxTokens = 768
            )
            .fold(
              _ => Alone(right = false, byTutor = false, None, None),
              judgement => {
                // "corrected" into what was written: no mistake was found
                val correction = laidOut(judgement.corrected, expected)
                val unchanged = correction.exists(parts =>
                  normalised(parts.map(_.text).mkString) == typed
                )
                val right = judgement.correct || unchanged
                Alone(
                  right,
                  byTutor = true,
                  Option
                    .unless(right || judgement.corrected.isBlank)(correction)
                    .flatten,
                  // its explanation of mistakes it then did not correct
                  // would mislead
                  Option.when(judgement.correct || !unchanged)(
                    judgement.explanation
                  )
                )
              }
            )
        }
    }
  }

  // each part of an exercise's sentence, and whether it is a noun (にほんご,
  // たなか, さん), as the analyser reads the sentence again, part for token;
  // without it, a word as the dictionary has it, in its reading, not
  // conjugated
  private def nounsOf(
      exercise: LessonExercise
  ): List[(SentencePart, Boolean)] = {
    val tokens = analyser()
      .map(_.tokens(exercise.japanese))
      .filter(_.size == exercise.parts.size)
    exercise.parts.zipWithIndex.map((part, index) =>
      part -> tokens.fold(
        part.word.exists(word =>
          Romaji.asHiragana(word.reading) == normalised(part.text)
        )
      )(each => isNoun(each(index).partOfSpeech))
    )
  }

  /** The verbs, adjectives and endings of the expected sentence a slip or two
    * in `typed` touches, each as said there, with the word it is a form of
    * (きています (きる)): `typed` then says a wrong form, never another wording, and
    * the tutor is not asked (it takes きって for きて). Their runs are kept whole
    * (き, て, い, ます), and a letter added just beside them counts. None without
    * the analyser.
    */
  private def formsSlipped(
      typed: String,
      exercise: LessonExercise
  ): List[String] = {
    val expected = normalised(exercise.expected)
    val tokens = analyser()
      .map(_.tokens(exercise.japanese))
      .filter(_.size == exercise.parts.size)
      .getOrElse(Nil)
    val distance = editDistance(expected, typed)
    if (tokens.isEmpty || distance == 0 || distance > slipsAtMost) Nil
    else {
      // each run of forms: where it lies in `expected`, its parts
      val (runs, _) = exercise.parts
        .zip(tokens)
        .foldLeft((List.empty[(Int, Int, List[SentencePart])], 0)) {
          case ((runs, at), (part, token)) =>
            val until = at + normalised(part.text).length
            val follows = runs.headOption.exists(_._2 == at)
            if (!isForm(token.partOfSpeech) || at == until) (runs, until)
            else if (follows)
              ((runs.head._1, until, runs.head._3 :+ part) :: runs.tail, until)
            else ((at, until, List(part)) :: runs, until)
        }
      runs.reverse
        .filterNot((from, until, _) =>
          KanjiReadings.partRight(expected, typed, (from, until), beside = true)
        )
        .map { (_, _, parts) =>
          val said = parts.map(part => normalised(part.text)).mkString
          val of = parts
            .flatMap(_.word)
            .map(word => Romaji.asHiragana(word.reading))
            .filter(_ != said)
            .distinct
          if (of.isEmpty) said else s"$said (${of.mkString(", ")})"
        }
    }
  }

  /** Particles typed, one per blank: right when each is the one expected; else,
    * each said as written (は said わ, wrong, its spelling explained), or judged
    * by the tutor, the sentence filled with them.
    */
  private def particles(
      exercise: LessonExercise,
      answer: String
  ): Alone = {
    val expected = exercise.expected.split(" ", -1).toList
    val typed = answer
      .split(" ", -1)
      .toList
      .map(each => Romaji.asHiragana(Romaji.toKana(each.trim, finished = true)))
      .padTo(expected.size, "")
    val unjudged = Alone(right = false, byTutor = false, None, None)
    if (typed == expected) {
      Alone(right = true, byTutor = false, None, None)
    } else if (typed.exists(_.isEmpty)) {
      unjudged
    } else if (typed.map(asSpoken) == expected.map(asSpoken)) {
      unjudged.copy(explanation =
        Some(
          "Bien entendu, mais mal écrit : は, へ et を se prononcent « wa », « é » et « o » et s'écrivent ainsi (en romaji : ha, he, wo)."
        )
      )
    } else {
      val filled = exercise.parts
        .foldLeft((List.empty[String], typed)) {
          case ((done, next :: rest), part) if part.marked =>
            (done :+ next, rest)
          case ((done, left), part) => (done :+ part.text, left)
        }
        ._1
        .mkString
      client
        .structured[ParticleJudgement](
          system,
          s"""Sentence: $filled
             |Meaning: ${exercise.french}
             |The blanks were filled with ${typed
              .map(each => s"「$each」")
              .mkString(", ")}; the particles expected are ${expected
              .map(each => s"「$each」")
              .mkString(", ")}.
             |Is the sentence, filled so, also correct, with this meaning? Explain why or why not.""".stripMargin,
          particleSchema
        )
        .fold(
          _ => unjudged,
          judgement =>
            Alone(
              judgement.alsoCorrect,
              byTutor = true,
              None,
              Some(judgement.explanation)
            )
        )
    }
  }

  /** An answer read back, piece by piece ([[Read]]): a word of the exercise's
    * sentence written with kanji, all or some of them ([[KanjiHand.ways]]), as
    * the sentence reads it, the longest first; the other kanji word by word, as
    * the analyser splits them ([[readByAnalyser]]); the rest as it is.
    */
  private def readBack(answer: String, exercise: LessonExercise): List[Read] = {
    val text = Romaji.toKana(answer.trim, finished = true)
    val expected = normalised(exercise.expected)
    val ways = writings(exercise.parts)
      .flatMap((writing, kana) =>
        kanji
          .ways(writing, kana)
          .filter(_.exists(SentenceLayout.isKanji))
          .map(_ -> kana)
      )
      .sortBy(-_._1.length)
    val (pieces, unread, _) = text.indices.foldLeft(
      (List.empty[Read], "", 0)
    ) { case ((pieces, unread, from), index) =>
      if (index < from) (pieces, unread, from)
      else
        ways.find((way, _) => text.startsWith(way, index)) match {
          case Some((way, kana)) =>
            (
              pieces ++ readByAnalyser(unread, expected) :+ Read(way, kana),
              "",
              index + way.length
            )
          case None => (pieces, unread + text(index), from)
        }
    }
    pieces ++ readByAnalyser(unread, expected)
  }

  // each word of the exercise's sentence that may be written with kanji, as
  // written there or as the dictionary writes it, with the kana it reads there
  private def writings(parts: List[SentencePart]): List[(String, String)] =
    parts.flatMap(part =>
      part.written
        .orElse(
          part.word
            .filter(word =>
              word.form.exists(SentenceLayout.isKanji) &&
                normalised(word.reading) == normalised(part.text)
            )
            .map(_.form)
        )
        .map(_ -> part.text)
    )

  // text with kanji no word of the sentence is written with: each word with
  // kanji in the reading the sentence expected (in kana) has of those the
  // dictionary gives it, else as the analyser reads it (明日 is あす to it,
  // あした to many sentences); the rest as it is; without the analyser, all
  // as it is
  private def readByAnalyser(text: String, expected: String): List[Read] =
    if (!text.exists(SentenceLayout.isKanji)) Read.each(text)
    else
      analyser()
        .map(_.tokens(text))
        .filter(
          _.map(_.surface).mkString == text
            .filterNot(each => each == ' ' || each == '　')
        )
        .fold(Read.each(text))(
          _.flatMap(token =>
            if (
              token.surface.exists(SentenceLayout.isKanji) &&
              token.reading.nonEmpty &&
              !token.reading.exists(SentenceLayout.isKanji)
            ) List(Read(token.surface, readingOf(token, expected)))
            else Read.each(token.surface)
          )
        )

  // the analyser's reading when the sentence expected has it; else the
  // longest of the dictionary's it has, a short one (か for 日) being found in
  // any sentence
  private def readingOf(token: Token, expected: String): String =
    if (expected.contains(token.reading)) token.reading
    else
      dictionary().toList
        .flatMap(_.withForm(token.surface))
        .filter(_.writings.contains(token.surface))
        .flatMap(_.readings)
        .map(Romaji.asHiragana)
        .sortBy(-_.length)
        .find(expected.contains)
        .getOrElse(token.reading)

  // a way told walked on the exercise's map: right when it leads to the
  // place to go to, whichever way; a step not understood said, the learner
  // left to compare with a way that leads there
  private def routeTold(exercise: LessonExercise, answer: String): Alone = {
    val kana = Romaji.toKana(answer.trim, finished = true)
    val read = analyser().fold(kana)(_.tokens(kana).map(_.reading).mkString)
    val outcome = for {
      map <- exercise.map
      destination <- map.destination
    } yield {
      val places =
        map.places.flatMap(place => RouteMaps.places.find(_.word == place.word))
      val (steps, unread) = RouteMaps.read(read, places)
      val walked = RouteMaps.walked(map, steps)
      val there = RouteMaps.leadsTo(map, walked, destination)
      val notRead = Option.when(unread.nonEmpty)(
        s"Je n'ai pas compris : ${unread.map(each => s"« $each »").mkString(", ")}."
      )
      val model = laidOut(exercise.expected, exercise.expected)
      if (answer.isBlank) Alone(right = false, byTutor = false, model, None)
      else if (there) Alone(right = true, byTutor = false, None, notRead)
      else if (notRead.nonEmpty)
        Alone(
          right = false,
          byTutor = false,
          model,
          notRead.map(_ + " Compare avec le chemin proposé."),
          toSelfGrade = true
        )
      else
        Alone(
          right = false,
          byTutor = false,
          model,
          Some(
            walked.stopped.getOrElse(
              walked.end
                .flatMap(end => map.places.find(_.corner == end.corner))
                .fold("Ce chemin ne mène pas à un endroit de la carte.")(
                  place => s"Ce chemin mène ${RouteMaps.toWord(place.word)}."
                )
            )
          )
        )
    }
    outcome.getOrElse(Alone(right = false, byTutor = false, None, None))
  }

  // the tutor's correction in parts, its kanji read as the answer's are
  // ([[readingOf]]), so that the same word does not read otherwise in each
  private def laidOut(
      corrected: String,
      expected: String
  ): Option[List[SentencePart]] =
    analyser().map(analysis =>
      SentenceLayout.laidOut(
        analysis.tokens(corrected),
        _ => false,
        token =>
          Option.when(token.surface.exists(SentenceLayout.isKanji))(
            readingOf(token, expected)
          )
      )
    )

  // the answer split word by word by the analyser, for the tutor, which reads
  // a sentence without spaces badly (おおきないえ as おおきない え)
  private def wordByWord(answer: String): String =
    analyser().fold("")(analysis =>
      s" (word by word: ${analysis.tokens(answer.trim).map(_.surface).mkString(" / ")})"
    )

  /** The words of the exercise's sentence the learner wrote in kana though they
    * write some of their kanji: each said with them, as they would write it.
    * The answer is split into words by the analyser, a word found only whole in
    * it, one word or several in a row (いま is not in い / ます); none said without
    * the analyser.
    */
  private def kanjiForgotten(
      read: List[Read],
      parts: List[SentencePart]
  ): Option[String] = analyser().flatMap { analysis =>
    val written = kanji.writes()
    // the answer's runs of words in kana, each word in hiragana
    val inKana = analysis
      .tokens(read.map(_.written).mkString)
      .foldLeft(List(List.empty[String])) { (runs, token) =>
        if (token.surface.exists(SentenceLayout.isKanji)) Nil :: runs
        else (runs.head :+ normalised(token.surface)) :: runs.tail
      }
    // whether `kana` is one word of a run, or several in a row
    def found(kana: String) = inKana.exists(run =>
      run.indices.exists(from =>
        run.drop(from).scanLeft("")(_ + _).contains(kana)
      )
    )
    val forgotten = writings(parts).distinct.flatMap((writing, kana) =>
      kanji
        .asWritten(writing, kana, written)
        // a word of one kana (て, き) would be found in any other
        .filter(_ => normalised(kana).length > 1 && found(normalised(kana)))
        .map(form => s"${normalised(kana)} → $form")
    )
    Option.when(forgotten.nonEmpty)(
      s"Avec les kanji que tu sais écrire : ${forgotten.mkString("、")}."
    )
  }
}

object ExerciseJudge {

  /** An answer judged, as [[ExerciseVerdict]] says it, before its result is
    * said.
    */
  final case class Alone(
      right: Boolean,
      byTutor: Boolean,
      correction: Option[List[SentencePart]],
      explanation: Option[String],
      toSelfGrade: Boolean = false,
      asSaid: Option[String] = None
  )

  /** An answer judged, its result said: what was sent against what was expected
    * (the tutor's correction, when it gave one), each difference; right but for
    * differences, nearly; wrong but for details of kana (a tenten, a kana's
    * size, its script), nearly too, counted as right; judged right by the tutor
    * in another wording, nothing compared.
    */
  def reviewed(
      answer: ExerciseAnswer,
      judged: Alone,
      read: List[Read]
  ): ExerciseVerdict = {
    val exercise = answer.exercise
    val (sent, expected) = compared(exercise, answer.answer, judged, read)
    val comparison = (sent, expected) match {
      case (Some(left), Some(right)) =>
        Some(
          if (exercise.kind == ExerciseKind.Meaning)
            Comparison(
              List(Compared(left.map(_.written).mkString, Mark.Same)),
              List(Compared(right, Mark.Same))
            )
          else AnswerReviews.read(left, right)
        )
      case _ => None
    }
    val differences = comparison.toList.flatMap(AnswerReviews.faults)
    val details = differences.nonEmpty &&
      differences.forall(_.judgement == Judgement.Nearly)
    // wrong for details alone: nearly, counted as right; not in a て form,
    // where they are what is asked (のんで, not のんて; まって, not まつて)
    val right = judged.right || (details && !judged.byTutor &&
      !judged.toSelfGrade &&
      !Set(ExerciseKind.Meaning, ExerciseKind.TeForm)(exercise.kind))
    val judgement =
      if (!right) Judgement.Wrong
      else if (differences.nonEmpty) Judgement.Nearly
      else Judgement.Right
    val empty = answer.answer.forall(each => each.isWhitespace)
    ExerciseVerdict(
      right,
      judged.byTutor,
      judged.correction,
      judged.explanation,
      judged.toSelfGrade,
      AnswerReview(
        judgement,
        Option.when(empty && !right)(AnswerReviews.noAnswer),
        judged.byTutor,
        comparison,
        Option.unless(empty)(differences).toList.flatten,
        judged.explanation
      )
    )
  }

  // what is compared of an answer: the sentence as filled against the
  // sentence expected, for particles, forms and て forms; the reading, or the sentence
  // written (`read`, as written, with its kanji read back in kana), against
  // the expected one, or the tutor's correction of it; a meaning against the
  // sentence's, as they are; judged right by the tutor in another wording,
  // nothing
  private def compared(
      exercise: LessonExercise,
      answer: String,
      judged: Alone,
      read: List[Read]
  ): (Option[List[Read]], Option[String]) = {
    def asIs(text: String): Option[List[Read]] = Some(Read.each(text))
    def filled(blanks: List[String]): String =
      exercise.parts
        .foldLeft((List.empty[String], blanks)) {
          case ((done, next :: rest), part) if part.marked =>
            (done :+ next, rest)
          case ((done, left), part) => (done :+ part.text, left)
        }
        ._1
        .mkString
    val inKana =
      Romaji.asHiragana(Romaji.toKana(answer.trim, finished = true))
    val corrected =
      judged.correction.map(parts => written(parts.map(_.text).mkString))
    val tutorElsewhere = judged.byTutor && judged.right
    exercise.kind match {
      case ExerciseKind.KanjiWriting => (None, None)
      case _ if tutorElsewhere       => (None, None)
      case ExerciseKind.Particle     =>
        val typed = answer
          .split(" ", -1)
          .toList
          .map(each =>
            Romaji.asHiragana(Romaji.toKana(each.trim, finished = true))
          )
        (
          asIs(filled(typed.map(each => if (each.isEmpty) "＿" else each))),
          Some(filled(exercise.expected.split(" ", -1).toList))
        )
      case ExerciseKind.Form =>
        (asIs(filled(List(answer))), Some(filled(List(exercise.expected))))
      case ExerciseKind.TeForm =>
        (
          asIs(
            filled(
              inBlanks(answer).map(each => if (each.isEmpty) "＿" else each)
            )
          ),
          Some(filled(exercise.expected.split(" ").toList))
        )
      case ExerciseKind.Meaning =>
        (
          Some(answer.trim)
            .filter(_.nonEmpty)
            .map(meant => List(Read(meant, meant))),
          Some(exercise.french)
        )
      case ExerciseKind.Reading =>
        (
          asIs(written(Romaji.asHiragana(inKana))),
          // compared with the reading given, when it is also right
          Some(
            written(
              Romaji.asHiragana(
                exercise.alsoRight
                  .find(normalised(_) == normalised(inKana))
                  .getOrElse(exercise.expected)
              )
            )
          )
        )
      case ExerciseKind.RouteFollowed =>
        (asIs(answer), Some(exercise.expected))
      // another way may lead there: only the place reached is said
      case ExerciseKind.RouteTold   => (None, None)
      case ExerciseKind.Translation =>
        (
          // spaces and punctuation left out, as `written` leaves them
          Some(read.filter(piece => written(piece.kana).nonEmpty)),
          corrected
            .orElse(judged.asSaid)
            .orElse(Some(written(exercise.expected)))
        )
    }
  }

  final case class ParticleJudgement(alsoCorrect: Boolean, explanation: String)

  final case class TranslationJudgement(
      correct: Boolean,
      corrected: String,
      explanation: String
  )

  final case class MeaningJudgement(correct: Boolean, explanation: String)

  given JsonValueCodec[ParticleJudgement] = JsonCodecMaker.make
  given JsonValueCodec[MeaningJudgement] = JsonCodecMaker.make
  given JsonValueCodec[TranslationJudgement] = JsonCodecMaker.make

  private val system =
    "You are a Japanese teacher correcting a beginner's exercise. Be fair: accept what a Japanese teacher would accept. Explanations are in French, short (one to three sentences), for a beginner who reads only kana: write any Japanese in them in kana, never in kanji."

  private val particleSchema =
    """{"type":"object","properties":{"alsoCorrect":{"type":"boolean"},"explanation":{"type":"string"}},"required":["alsoCorrect","explanation"]}"""

  private val meaningSchema =
    """{"type":"object","properties":{"correct":{"type":"boolean"},"explanation":{"type":"string"}},"required":["correct","explanation"]}"""

  private val translationSchema =
    """{"type":"object","properties":{"correct":{"type":"boolean"},"corrected":{"type":"string"},"explanation":{"type":"string"}},"required":["correct","corrected","explanation"]}"""

  // the slips a sentence may have in its words, a letter missed or changed
  // here and there, for its point to be right in it
  private val slipsAtMost = 2

  /** A sentence (`typed`, [[normalised]]) right but for a slip or two within
    * its nouns, each part said one or not (にほん for にほんご, たなかさ for たなかさん): its
    * point, the parts marked, untouched, and so its particles, endings and
    * conjugated words, where a slip is a mistake of grammar (が for は, ません for
    * ます). The lesson is on its point, not on the words around it.
    */
  def pointRight(
      typed: String,
      parts: List[(SentencePart, Boolean)]
  ): Boolean = {
    // the spans of the expected sentence no slip may touch
    val (expected, kept, open) =
      parts.foldLeft(("", List.empty[(Int, Int)], Option.empty[Int])) {
        case ((before, kept, open), (part, noun)) =>
          val text = normalised(part.text)
          val after = before + text
          if (text.isEmpty) (after, kept, open)
          else if (noun && !part.marked)
            (after, kept ++ open.map(_ -> before.length), None)
          else (after, kept, open.orElse(Some(before.length)))
      }
    val spans = kept ++ open.map(_ -> expected.length)
    parts.exists(_._1.marked) &&
    editDistance(expected, typed) <= slipsAtMost &&
    spans.forall(KanjiReadings.partRight(expected, typed, _))
  }

  /** A word whose form a slip changes: a verb, an adjective in い, an ending
    * (ます, た, です), a particle joining forms (て, ば).
    */
  def isForm(partOfSpeech: List[String]): Boolean = partOfSpeech match {
    case ("動詞" | "形容詞" | "助動詞") :: _ => true
    case "助詞" :: "接続助詞" :: _         => true
    case _                           => false
  }

  /** A noun as the analyser says (UniDic): a common or proper one, a pronoun, a
    * suffix making one (さん).
    */
  def isNoun(partOfSpeech: List[String]): Boolean = partOfSpeech match {
    case ("名詞" | "代名詞") :: _ => true
    case "接尾辞" :: "名詞的" :: _ => true
    case _                   => false
  }

  private def editDistance(a: String, b: String): Int =
    a.foldLeft((0 to b.length).toList) { (previous, character) =>
      b.zip(previous.zip(previous.tail))
        .scanLeft(previous.head + 1) { case (left, (other, (diagonal, up))) =>
          List(
            left + 1,
            up + 1,
            diagonal + (if (character == other) 0 else 1)
          ).min
        }
        .toList
    }.last

  /** A sentence in kana, as compared: in hiragana, without spaces nor
    * punctuation.
    */
  def normalised(text: String): String = Romaji.asHiragana(written(text))

  // words typed in romaji or kana, one per blank, spaced, in hiragana
  private def inBlanks(answer: String): List[String] =
    answer
      .split(" ", -1)
      .toList
      .map(each => normalised(Romaji.toKana(each, finished = true)))

  // a sentence as written, without spaces nor punctuation
  private def written(text: String): String =
    text.filterNot(character =>
      character.isWhitespace || "。、？?！!.,　".contains(character)
    )

  /** A French sentence as compared: in small letters, without accents, spaces
    * nor punctuation.
    */
  def inFrench(text: String): String =
    Normalizer
      .normalize(text.toLowerCase, Normalizer.Form.NFD)
      .filter(_.isLetterOrDigit)

  // じゃ, spoken, as the では it stands for
  private def uncontracted(text: String): String = text.replace("じゃあり", "ではあり")

  // ている and its forms as said: きています as きてます, よんでいた as よんでた
  private def shortened(text: String): String =
    text.replaceAll("([てで])い(?=[まるたなて])", "$1")

  // words said otherwise as rightly, each with those it may be said as: one
  // word said two ways ([[SameWords]]); a demonstrative of any distance, the French « ce »
  // saying none (places left out: « ici » and « là-bas » say it)
  private val otherwise: Map[String, List[String]] = {
    val distances = List(
      List("この", "その", "あの"),
      List("これ", "それ", "あれ"),
      List("こんな", "そんな", "あんな")
    )
    (SameWords.all ++ distances)
      .flatMap(words => words.map(_ -> words))
      .toMap
  }

  private def otherwiseSaid(expected: String): String =
    if (SameWords.of(expected).nonEmpty) SameWords.said.french
    else
      s"La phrase prévue dit $expected, mais le français « ce » ne dit pas la distance : こ (près de soi), そ (près de l'autre, ou ce dont on vient de parler) et あ (loin des deux) sont justes ici."

  /** `typed` (in hiragana) as the sentence's parts said, some words said
    * otherwise as rightly: the sentence as the learner said it, written as
    * expected but for those words, and the words expected said otherwise.
    */
  def saidOtherwise(
      typed: String,
      parts: List[SentencePart]
  ): Option[(String, List[String])] = {
    def from(
        at: Int,
        left: List[String]
    ): Option[(String, List[String])] = left match {
      case Nil          => Option.when(at == typed.length)(("", Nil))
      case part :: rest =>
        val read = normalised(part)
        otherwise
          .getOrElse(read, List(read))
          .iterator
          .filter(typed.startsWith(_, at))
          .flatMap(said =>
            from(at + said.length, rest).map((after, swapped) =>
              if (said == read) (part + after, swapped)
              else (said + after, read :: swapped)
            )
          )
          .nextOption()
    }
    from(0, parts.map(part => written(part.text)).filter(_.nonEmpty))
      .filter(_._2.nonEmpty)
  }

  // the particles written as they sound: は as わ, へ as え, を as お
  private def asSpoken(text: String): String =
    text.map {
      case 'は'   => 'わ'
      case 'へ'   => 'え'
      case 'を'   => 'お'
      case other => other
    }
}
