package hanamaru.backend.lessons

import hanamaru.backend.reference.{SentenceLayout, Token}
import hanamaru.shared.lessons.*
import hanamaru.shared.text.SentencePart

/** The て forms, written in a sentence: each word given in the form the lessons
  * make it from (かきます, あかるい, しずか, こない), its て form expected (かいて, あかるくて, しずかで,
  * こなくて), judged by the code, its rule said.
  */
object TeForms {

  /** Whether a point is taught by a て form (〜てください, 〜くて), as its signature
    * says: a connective て, not the で of a place.
    */
  def teaches(point: CurriculumPoint): Boolean =
    point.signature.flatten.exists(pattern =>
      pattern.pos.contains("助詞,接続助詞") &&
        (pattern.form.contains("て") || pattern.forms.contains("て"))
    )

  /** A て form in a sentence: its tokens, next to each other, and the form it is
    * made from, in kana.
    */
  final case class Found(tokens: Range, from: String)

  /** The て forms showing a point (`shown`, its tokens), but those whose origin
    * is not known surely.
    */
  def in(tokens: List[Token], shown: Set[Int]): List[Found] =
    shown.toList.sorted
      .filter(index => isTe(tokens(index)))
      .flatMap { te =>
        // back to the word, over what is added to it (the ない of こなくて)
        val start = tokens
          .take(te)
          .lastIndexWhere(
            !_.partOfSpeech.headOption.contains("助動詞")
          )
        for {
          word <- tokens.lift(start)
          if word.partOfSpeech.headOption.exists(
            if (isDe(tokens(te))) Set("形状詞", "名詞") else Set("動詞", "形容詞")
          )
          from <-
            if (isDe(tokens(te)))
              // the word itself: しずか, みどり
              Option.when(start == te - 1)(
                SentenceLayout.everydayReading(word).getOrElse(word.reading)
              )
            else madeFrom(tokens(te - 1))
        } yield Found(
          start to te,
          tokens.slice(start, te - 1).map(_.reading).mkString + from
        )
      }

  private def isTe(token: Token): Boolean = isDe(token) ||
    token.partOfSpeech.take(2) == List("助詞", "接続助詞") &&
    Set("て", "で")(token.dictionaryForm)

  // the で of しずかで, a form of だ: not the て of a verb, nor the で of a place
  private def isDe(token: Token): Boolean =
    token.surface == "で" && token.dictionaryForm == "だ"

  // the last syllable of a verb's stem before ます, by its row
  private val beforeMasu = Map(
    "カ行" -> "き",
    "ガ行" -> "ぎ",
    "サ行" -> "し",
    "タ行" -> "ち",
    "ナ行" -> "に",
    "バ行" -> "び",
    "マ行" -> "み",
    "ラ行" -> "り",
    "ワア行" -> "い"
  )

  // verbs of the ラ行 in います: いらっしゃいます
  private val honorific = Set("いらっしゃる", "おっしゃる", "くださる", "なさる")

  // What the token before て is made from: in ます for a verb (the dictionary
  // form is learned after the て form), in い for an adjective or ない.
  private def madeFrom(token: Token): Option[String] = {
    val kind = token.partOfSpeech.lift(4).getOrElse("")
    // the で of のまないで is another form
    val linked = token.partOfSpeech.lift(5).exists(_.startsWith("連用形"))
    if (!linked || token.reading.isEmpty) None
    else if (Set("よい", "いい", "良い")(token.dictionaryForm)) Some("いい")
    else if (token.reading.endsWith("く") && token.dictionaryForm.endsWith("い"))
      Some(token.reading.init + "い")
    else if (honorific(token.dictionaryForm))
      Some(token.reading.init + "います")
    else if (kind.startsWith("五段-"))
      beforeMasu
        .get(kind.stripPrefix("五段-"))
        .map(token.reading.init + _ + "ます")
    else if (token.partOfSpeech.headOption.contains("動詞") || kind == "助動詞-レル")
      Some(token.reading + "ます")
    else None
  }

  /** The sentence (`parts`, each て form marked as one) with its て forms to
    * write.
    */
  def exercise(
      point: String,
      parts: List[SentencePart],
      japanese: String,
      french: String,
      from: List[String]
  ): LessonExercise = LessonExercise(
    point,
    ExerciseKind.TeForm,
    parts,
    japanese,
    french,
    Nil,
    parts.filter(_.marked).map(_.text).mkString(" "),
    madeFrom = from
  )

  /** `exercises` in an order whose first ones are varied: in turn, one with
    * several て forms, one with で (しずかで), one with another.
    */
  def varied(exercises: List[LessonExercise]): List[LessonExercise] = {
    val (several, one) = exercises.partition(_.madeFrom.size > 1)
    val (withDe, others) = one.partition(exercise =>
      exercise.madeFrom.exists(from => addsDe(from, exercise.expected))
    )
    val kinds = List(several, withDe, others)
    kinds
      .flatMap(_.zipWithIndex)
      .sortBy(_._2)
      .map(_._1)
  }

  // the kana in « i » a polite stem may end with (み of みます, り of かります)
  private val iSounds =
    "いきぎしじちぢにひびぴみり".map(_.toString).toList

  // しずか → しずかで, きれい → きれいで
  private def addsDe(from: String, te: String): Boolean = te == from + "で"

  /** How a word makes its て form, as the lesson says it. */
  def rule(from: String, te: String): String = {
    val change =
      if (addsDe(from, te)) {
        if (from.endsWith("い"))
          "malgré son い final, il ne se conjugue pas comme あかるい : on ajoute で"
        else "un adjectif en な, ou un nom, prend で"
      } else if (from == "いい") "いい est irrégulier"
      else if (from.endsWith("ない")) "ない devient なくて"
      else if (!from.endsWith("ます")) "le い final devient くて"
      else {
        val stem = from.stripSuffix("ます")
        // します → して too, but はなします → はなして as its group does
        if (te == stem + "て" && (stem == "し" || !stem.endsWith("し")))
          // a sound in « i » before ます, yet of the group of たべます
          if (iSounds.exists(stem.endsWith) && stem != "し" && stem != "き")
            "ます est simplement remplacé par て : malgré son son en « i », il est du groupe de たべます, une exception à retenir"
          else "ます est simplement remplacé par て"
        else if (stem.endsWith("き") && te.endsWith("って"))
          "c'est l'exception des verbes en きます"
        else {
          val ending = te.takeRight(2)
          s"${stem.takeRight(1)} devient $ending"
        }
      }
    s"$from → $te : $change."
  }
}
