package hanamaru.backend.lessons

import hanamaru.backend.models.*
import hanamaru.backend.reference.{Analyser, Token}

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import com.typesafe.scalalogging.Logger

/** A short reading text for a lesson, written by the tutor on the lesson's
  * point with the points before it and the words the learner knows, checked by
  * the code (`SentenceGrammar`) sentence by sentence, and asked again with the
  * problems named, a few times at most; what is refused is kept.
  */
final class TextWriter(client: LlamaClient, refusals: Refusals) {
  import TextWriter.*

  private val logger = Logger("hanamaru.backend.lessons")

  private val attempts = 3
  private val wordsGiven = 200

  /** The text's sentences, each with its tokens; none when no text the code
    * accepts could be written.
    */
  def written(
      upTo: Int,
      analyser: Analyser,
      known: List[String],
      knownForms: Set[String],
      points: List[CurriculumPoint] = Curriculum.points
  ): Option[List[(Written, List[Token])]] = {
    val point = points(upTo)
    val grammar = grammarUpTo(upTo, points)
    val notYet = notYetAt(upTo, points)
    def attempt(
        left: Int,
        refused: List[String]
    ): Option[List[(Written, List[Token])]] =
      if (left == 0) {
        None
      } else {
        val again = Option
          .when(refused.nonEmpty)(
            s"\nYour last text had these problems; write a new one without them:\n${refused.map("- " + _).mkString("\n")}"
          )
          .getOrElse("")
        client
          .structured[Text](
            system =
              "You write short reading texts for a beginner learning Japanese, in polite Japanese, with their French translation. The learner knows only the grammar and the words they are given: use nothing else, not even common words or particles they are not given. Short, simple, natural, complete sentences (never a list of words) that follow one another, about one person or one scene.",
            user =
              s"""Write a text of 3 to 5 sentences that uses, in at least two sentences, the grammar point "${point.pattern}: ${point.title}".
              |Grammar the learner knows (use no other particle, ending or conjugation):
              |$grammar
              |Particles and forms the learner does not know yet, never to be used: ${notYet
                  .mkString(", ")}.
              |The lesson's own words, to use as many as fit naturally: ${point.wordForms
                  .mkString(", ")}.
              |Words the learner knows (and names of people, numbers): ${known
                  .take(wordsGiven)
                  .mkString(", ")}.$again""".stripMargin,
            schema = schema,
            maxTokens = 1024,
            temperature = 0.7
          )
          .toOption
          .flatMap { text =>
            val analysed = text.sentences
              .map(sentence => sentence -> analyser.tokens(sentence.japanese))
            val demands = analysed.map((_, tokens) =>
              SentenceGrammar.demands(tokens, upTo, knownForms, points)
            )
            val showing = demands.count(_.points.contains(point.id))
            val problems = demands.flatMap(_.problems).distinct ++
              Option.when(showing < 2)(
                s"the point ${point.pattern} is in $showing sentence(s), not two"
              )
            if (problems.isEmpty && analysed.nonEmpty) {
              Some(analysed)
            } else {
              logger.debug(
                s"Text for ${point.id} refused: ${problems.mkString("; ")}"
              )
              refusals.kept(
                WrittenFor.LessonText,
                point.id,
                text.sentences.map(each => each.japanese -> each.french),
                problems
              )
              attempt(left - 1, problems)
            }
          }
      }
    attempt(attempts, Nil)
  }

  /** A free exercise's sentences on its target ([[Target]]): one sentence, or a
    * short text of two or three, a little richer than the lessons' (two ideas
    * joined, a time, a place, a reason), that show its points, use enough of
    * its words, are written with one of its kanji, and ask nothing the learner
    * has not learned (`SentenceGrammar`, sentence by sentence); asked again
    * with the problems named, a few times at most. Each with its tokens; none
    * when nothing the code accepts was written. The sentences written before
    * (`before`) are shown to the tutor, so that it does not write them again,
    * with the words many of them said, to leave aside; one that says again most
    * of what one of them said is refused.
    */
  def onTarget(
      target: Target,
      upTo: Int,
      analyser: Analyser,
      known: List[String],
      knownForms: Set[String],
      before: List[String],
      points: List[CurriculumPoint] = Curriculum.points
  ): Option[List[(Written, List[Token])]] = {
    val grammar = grammarUpTo(upTo, points)
    val notYet = notYetAt(upTo, points)
    val text = target.passage == FreePractice.Passage.Text
    val targetForms = target.words.flatMap(_.forms).toSet
    val saidBefore =
      before.flatMap(sentence => sentencesSaid(analyser.tokens(sentence)))
    val wornOut = worn(saidBefore, targetForms, target.kanjiTaken)
    val asked =
      (if (text)
         "Write a short text of 2 or 3 sentences that follow one another and tell something about one person or one scene: each sentence says something new (never the same sentence again with another subject, or with も)."
       else "Write one sentence.") +
        s" Each sentence has at least $shortest words (particles and endings count): besides who and what, a time, a place, a person or a kind." +
        s"""
         |It uses the grammar point(s): ${target.points
            .map(point => s"\"${point.pattern}: ${point.title}\"")
            .mkString(", ")}.
         |It uses at least ${target.wordsNeeded} of these words, those that fit together naturally (leave out the others): ${target.words
            .map(_.forms.head)
            .filterNot(word => target.kanji.exists(word.contains))
            .mkString(", ")}.""".stripMargin + Option
          .when(target.kanji.nonEmpty) {
            val carrying = target.words
              .map(_.forms.head)
              .filter(word => target.kanji.exists(word.contains))
            val others = (target.kanjiTaken -- target.kanji).toList.sorted
            (if (target.kanjiNeeded == 1)
               s"\nWhatever the words left out, it must use, written in kanji, a word written with ${target.kanji
                   .mkString(" or ")}"
             else
               s"\nWhatever the words left out, it must use, written in kanji, words written with at least ${target.kanjiNeeded} different kanji: ${target.kanji
                   .mkString(", ")}") +
              Option
                .when(carrying.nonEmpty)(s" (${carrying.mkString(", ")})")
                .getOrElse("") +
              Option
                .when(others.nonEmpty && others.size <= kanjiNamed)(
                  s", or else with ${others.mkString(", ")}"
                )
                .getOrElse("") + "."
          }
          .getOrElse("")
    def attempt(
        left: Int,
        refused: List[String]
    ): Option[List[(Written, List[Token])]] =
      if (left == 0) None
      else {
        val again = Option
          .when(refused.nonEmpty)(
            s"\nWhat you last wrote had these problems; write it again without them:\n${refused.map("- " + _).mkString("\n")}"
          )
          .getOrElse("")
        client
          .structured[Text](
            system =
              "You write Japanese for a learner to translate or read, in polite Japanese, with its French translation. The learner knows only the grammar and the words they are given: use nothing else, not even common words or particles they are not given. Every sentence says something that makes sense in everyday life: a word that does not fit is left out, never forced in. Sentences a little richer than a textbook's first examples: besides who and what, say when, where, with whom or what kind, with the grammar given. Vary the people, places and situations from one request to the next.",
            // what is the same from one request to the next comes first: the
            // tutor reads it once, kept from the request before
            user = s"""Grammar the learner knows (use no other particle, ending or conjugation):
              |$grammar
              |Particles and forms the learner does not know yet, never to be used: ${notYet
                       .mkString(", ")}.
              |Other words the learner knows, to use as needed (and names of people, numbers): ${known
                       .take(wordsGiven)
                       .mkString(", ")}.""".stripMargin + Option
              .when(before.nonEmpty)(
                s"\nSentences already written, not to be written again (take other people, places and situations): ${before
                    .mkString(" ")}"
              )
              .getOrElse("") + Option
              .when(wornOut.nonEmpty)(
                s"\nWords already in many of those sentences, not to be used this time (take others): ${wornOut
                    .mkString(", ")}."
              )
              .getOrElse("") + "\n" + asked + again,
            schema = if (text) sentences(2, 3) else sentences(1, 1),
            maxTokens = 2048,
            temperature = 0.8
          )
          .toOption
          .flatMap { written =>
            val analysed = written.sentences
              .map(sentence => sentence -> analyser.tokens(sentence.japanese))
            val checked =
              if (analysed.isEmpty) List("nothing written")
              else
                TextWriter.problems(
                  target,
                  analysed.map(_._2),
                  upTo,
                  knownForms,
                  points
                )
            // what the code accepts read again for its sense, which the
            // code cannot tell
            val repeated = written.sentences
              .map(_.japanese)
              .filter(sentence =>
                before.exists(bare(_).contains(bare(sentence)))
              )
              .map(sentence => s"already written before: $sentence") ++
              TextWriter.close(analysed, saidBefore, targetForms)
            val problems =
              if (checked.nonEmpty || repeated.nonEmpty) checked ++ repeated
              else nonsense(written.sentences).toList
            if (problems.isEmpty) Some(analysed)
            else {
              logger.debug(
                s"Free exercise on ${target.said} refused: ${problems.mkString("; ")}"
              )
              refusals.kept(
                WrittenFor.FreeSentence,
                target.said,
                written.sentences.map(each => each.japanese -> each.french),
                problems
              )
              attempt(left - 1, problems)
            }
          }
      }
    attempt(attempts, Nil)
  }

  // what makes no sense in sentences, as the tutor reads them again; nothing
  // when it cannot say
  private def nonsense(sentences: List[Written]): Option[String] =
    client
      .structured[Sense](
        system =
          "You check Japanese sentences written for a learner, with their French translation.",
        user = s"""${sentences
                   .map(each => s"${each.japanese} (${each.french})")
                   .mkString("\n")}
          |Does each sentence say something that makes sense in everyday life, as a Japanese speaker would say it (no one eating a car or a friend, going to a person or a family, a family being a student, a person being a car)? Simple is fine.""".stripMargin,
        schema = senseSchema,
        maxTokens = 256
      )
      .toOption
      .filterNot(_.sensible)
      .map(sense => s"it does not make sense: ${sense.why}")

  // the points learned up to one, for the tutor
  private def grammarUpTo(upTo: Int, points: List[CurriculumPoint]) =
    points
      .take(upTo + 1)
      .map(learned => s"- ${learned.pattern}: ${learned.title}")
      .mkString("\n")

  // the particles a beginner's sentence reaches for that are not learned yet:
  // those of the points to come, and the usual ones no point teaches yet
  private def notYetAt(upTo: Int, points: List[CurriculumPoint]) = {
    val learnedForms =
      points.take(upTo + 1).flatMap(_.signature.flatten).flatMap(_.form).toSet
    (points
      .drop(upTo + 1)
      .flatMap(_.signature.flatten)
      .filter(_.pos.exists(_.startsWith("助詞")))
      .flatMap(_.form) ++ usualParticles).distinct.filterNot(learnedForms)
  }
}

object TextWriter {

  /** What a free exercise is to be on: points, words (those written with its
    * kanji among them, their kanji writing first) and kanji, any of the kanji
    * it was drawn among (`kanjiTaken`) taken as well, so many different ones
    * written at least (`kanjiNeeded`), and how much it holds.
    */
  final case class Target(
      points: List[CurriculumPoint],
      words: List[FreePractice.Word],
      kanji: List[String],
      kanjiTaken: Set[String],
      kanjiNeeded: Int,
      passage: FreePractice.Passage
  ) {

    /** The words its sentences must use at least: half of those not drawn for
      * its kanji, which the kanji asked already demand.
      */
    def wordsNeeded: Int =
      (words.count(word => !kanji.exists(word.forms.head.contains)) + 1) / 2

    def items: Set[FreePractice.Item] =
      (points.map(point => FreePractice.Item.Point(point.id)) ++
        words.map(word => FreePractice.Item.Word(word.id)) ++
        kanji.map(FreePractice.Item.Kanji(_))).toSet

    /** As kept with what is refused. */
    def said: String =
      (points.map(_.id) ++ words.map(_.forms.head)).mkString(", ")
  }

  /** What is wrong with a free exercise's sentences (each by its tokens) for
    * its target: a point shown in none, too few of its words used, none of the
    * kanji it was drawn among written, or something not learned yet.
    */
  def problems(
      target: Target,
      sentences: List[List[Token]],
      upTo: Int,
      knownForms: Set[String],
      points: List[CurriculumPoint] = Curriculum.points
  ): List[String] = {
    val tokens = sentences.flatten
    val used =
      target.words.count(word => FreePractice.uses(tokens, word.forms.toSet))
    target.points
      .filter(_.shownIn(tokens).isEmpty)
      .map(point => s"the grammar point ${point.pattern} is not used") ++
      Option
        .when(used < target.wordsNeeded)(
          s"only $used of the words ${target.words.map(_.forms.head).mkString(", ")} used, not ${target.wordsNeeded}"
        )
        .toList ++
      kanjiProblem(target, tokens).toList ++
      Option
        .when(
          target.passage == FreePractice.Passage.Sentence &&
            sentences.exists(sentence =>
              sentence.dropRight(1).exists(token => ends(token.surface))
            )
        )("two sentences written where one is asked: write a single sentence")
        .toList ++
      Option
        .when(
          sentences.exists(
            _.count(!_.partOfSpeech.headOption.contains("補助記号")) < shortest
          )
        )(
          "a sentence is too short: say also when, where, with whom or what kind"
        )
        .toList ++
      sentences
        .flatMap(SentenceGrammar.demands(_, upTo, knownForms, points).problems)
        .distinct
  }

  // the words of a free sentence at least, punctuation left out: more than
  // who does what
  private val shortest = 6

  /** The words tokens say, grammar left out, by their dictionary form. */
  def wordsSaid(tokens: List[Token]): Set[String] =
    tokens.filterNot(_.isGrammar).map(_.dictionaryForm).toSet

  /** The words of each sentence tokens say, split where a sentence ends: the
    * tutor writes two at times where one is asked.
    */
  def sentencesSaid(tokens: List[Token]): List[Set[String]] =
    tokens
      .foldLeft(List(List.empty[Token])) { (done, token) =>
        if (ends(token.surface)) Nil :: done
        else (token :: done.head) :: done.tail
      }
      .map(wordsSaid)
      .filter(_.nonEmpty)
      .reverse

  /** The words said in several of the sentences before (each by its words),
    * besides those a target asks for (`asked`) and those written with its kanji
    * (`kanji`), which it needs: those the tutor reaches for again and again.
    */
  def worn(
      before: List[Set[String]],
      asked: Set[String],
      kanji: Set[String]
  ): List[String] =
    before.flatten
      .groupBy(identity)
      .collect {
        case (word, times)
            if times.size >= wornAfter && !asked(word) &&
              !kanji.exists(word.contains) =>
          word
      }
      .toList
      .sorted

  private def ends(surface: String) = "。？！?!".exists(surface.contains(_))

  /** The sentences (each with its tokens) that say again most of what one
    * before it in the same exercise said, all its words counted, or all of it
    * but one word (the same sentence with another subject, 田中さんの車は大きい
    * です。山田さんの車も…), or most of what one written before said, the words a target
    * asks for (`asked`) left out: those come back by design, all the more when
    * few are chosen.
    */
  def close(
      sentences: List[(Written, List[Token])],
      before: List[Set[String]],
      asked: Set[String]
  ): List[String] = {
    val pieces = sentences.flatMap((sentence, tokens) =>
      sentencesSaid(tokens).map(sentence -> _)
    )
    def most(shared: Int, of: Int) = shared * 4 >= of * 3
    pieces.zipWithIndex.collect {
      case ((sentence, words), at)
          if (words.size >= 3 && pieces
            .take(at)
            .exists { (_, earlier) =>
              val shared = (words & earlier).size
              most(shared, words.size) || shared >= words.size - 1
            })
            || {
              val own = words -- asked
              before.exists { said =>
                val shared = (own & said).size
                shared >= 2 && most(shared, own.size)
              }
            } =>
        s"too close to a sentence written before, say something else: ${sentence.japanese}"
    }.distinct
  }

  /** A sentence as compared with those before: without spaces nor punctuation,
    * which the tutor puts in or leaves out.
    */
  def bare(sentence: String): String =
    sentence.filterNot(character =>
      character.isWhitespace || "。、？?！!.,「」".contains(character)
    )

  // the kanji besides those drawn a free sentence may be written with, named
  // to the tutor when they are no more: when all are taken, too many
  private val kanjiNamed = 10

  // fewer different kanji written than the target needs
  private def kanjiProblem(
      target: Target,
      tokens: List[Token]
  ): Option[String] = {
    val written = target.kanjiTaken.count(literal =>
      tokens.exists(_.surface.contains(literal))
    )
    Option.when(target.kanjiTaken.nonEmpty && written < target.kanjiNeeded)(
      if (target.kanjiNeeded == 1)
        s"no word written with ${target.kanji.mkString(" or ")} in kanji"
      else
        s"only $written different kanji written, not ${target.kanjiNeeded}: write words with ${target.kanji.mkString(", ")} in kanji"
    )
  }

  // the sentences before a word is said in, for it to be worn
  private val wornAfter = 3

  private def sentences(least: Int, most: Int) =
    s"""{"type":"object","properties":{"sentences":{"type":"array","minItems":$least,"maxItems":$most,"items":{"type":"object","properties":{"japanese":{"type":"string"},"french":{"type":"string"}},"required":["japanese","french"]}}},"required":["sentences"]}"""

  /** A sentence as the tutor writes it: in Japanese, and in French. */
  final case class Written(japanese: String, french: String)

  final case class Text(sentences: List[Written])

  given JsonValueCodec[Text] = JsonCodecMaker.make

  /** Whether sentences make sense, as the tutor reads them, and why not. */
  final case class Sense(sensible: Boolean, why: String)

  given JsonValueCodec[Sense] = JsonCodecMaker.make

  private val senseSchema =
    """{"type":"object","properties":{"sensible":{"type":"boolean"},"why":{"type":"string"}},"required":["sensible","why"]}"""

  private val usualParticles =
    List(
      "が",
      "と",
      "や",
      "て",
      "から",
      "まで",
      "ね",
      "よ",
      "ため",
      "ように",
      "のに",
      "けど"
    )

  private val schema =
    """{"type":"object","properties":{"sentences":{"type":"array","minItems":3,"maxItems":5,"items":{"type":"object","properties":{"japanese":{"type":"string"},"french":{"type":"string"}},"required":["japanese","french"]}}},"required":["sentences"]}"""
}
