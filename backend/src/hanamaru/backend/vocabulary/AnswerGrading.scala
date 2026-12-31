package hanamaru.backend.vocabulary

import hanamaru.backend.answers.{AnswerReviews, SameWords}
import hanamaru.shared.dictionary.DictionaryWord
import hanamaru.shared.kana.*
import hanamaru.shared.vocabulary.Verdict
import hanamaru.shared.writing.*

import java.text.Normalizer

/** Judges typed answers by code alone: a word typed in Japanese against its
  * forms, a meaning typed in French (or English) against its glosses.
  */
object AnswerGrading {

  /** A word typed for its meaning: right when it is one of the word's forms (in
    * either kana script, or one of the `ways` it is written by hand, kanji and
    * kana mixed), nearly right when only a long vowel, a small つ, a voiced つ/ち
    * or details of kana (a tenten, a maru, a kana's size) tell it apart, right
    * too when it is the same word said another way ([[sameWord]]), another word
    * when it is one sharing a meaning with it.
    */
  def production(
      typed: String,
      word: DictionaryWord,
      withForm: String => List[DictionaryWord],
      ways: Set[String]
  ): Verdict = {
    val answer = Romaji
      .asHiragana(Romaji.toKana(typed.trim, finished = true))
      .filterNot(_.isWhitespace)
    val readings = word.readings.map(Romaji.asHiragana)
    if (answer.isEmpty) {
      Verdict.Wrong
    } else if (
      readings.contains(answer) || word.writings.contains(answer) ||
      ways(answer) || sameWord(answer, word, withForm)
    ) {
      Verdict.Right
    } else if (
      readings.exists(reading =>
        loose(reading) == loose(answer) ||
          AnswerReviews.onlyDetails(answer, reading)
      )
    ) {
      Verdict.NearMiss
    } else {
      otherWord(answer, word, withForm).fold(Verdict.Wrong)(
        Verdict.OtherWord(_)
      )
    }
  }

  /** Whether `answer` is not one of `word`'s forms but the same word said
    * another way ([[SameWords]]): よい, or 良い, for いい; a word sharing a meaning
    * with it (酔い, read よい, is no いい).
    */
  def sameWord(
      answer: String,
      word: DictionaryWord,
      withForm: String => List[DictionaryWord]
  ): Boolean = {
    val readings = word.readings.map(Romaji.asHiragana)
    val others = readings.flatMap(SameWords.of).filterNot(readings.contains)
    val meanings = glosses(word).toSet
    // in kana, one of the ways said; with kanji, as the other is written
    val inKanji = answer.exists(character =>
      Character.UnicodeScript.of(character) == Character.UnicodeScript.HAN
    )
    (inKanji || others.contains(Romaji.asHiragana(answer))) &&
    withForm(answer).exists(other =>
      other.id != word.id &&
        other.readings.map(Romaji.asHiragana).exists(others.contains) &&
        glosses(other).exists(meanings)
    )
  }

  /** A word written with the stylus box by box, each box judged against the
    * kana of the word asked: when the boxes where it differs from the same word
    * said another way ([[SameWords]]) were recognised as that word's kana (a
    * size aside), the boxes judged again against them by `model`; none else.
    */
  def writtenAsSameWord(
      written: List[WritingAttempt],
      model: String => Option[List[List[Point]]]
  ): Option[List[WritingAttempt]] = {
    val asked = written.map(_.character)
    def like(attempt: WritingAttempt, kana: String) =
      attempt.looksLike.exists(candidate =>
        candidate == kana || Kana.smallOrLarge(candidate) == kana
      )
    SameWords
      .of(asked.mkString)
      .map(characters)
      .filter(_.size == written.size)
      .find(other =>
        written.zip(other).forall { (attempt, kana) =>
          attempt.character == kana || (!attempt.forgotten && like(
            attempt,
            kana
          ))
        }
      )
      .flatMap(other =>
        written.zip(other).foldRight(Option(List.empty[WritingAttempt])) {
          case ((attempt, kana), rest) if attempt.character == kana =>
            rest.map(attempt :: _)
          case ((attempt, kana), rest) =>
            for {
              strokes <- model(kana)
              others <- rest
            } yield WritingCorrection
              .attempt(kana, attempt.strokes.map(_.points), strokes)
              .copy(step = attempt.step) :: others
        }
      )
  }

  /** `answer` when it is another word sharing a meaning with `word` (よる for ばん,
    * both "soir"), as written.
    */
  def otherWord(
      answer: String,
      word: DictionaryWord,
      withForm: String => List[DictionaryWord]
  ): Option[String] = {
    val meanings = glosses(word).toSet
    withForm(answer)
      .find(other => other.id != word.id && glosses(other).exists(meanings))
      .map(_ => answer)
  }

  /** A word written with the stylus, character by character, one of the `ways`
    * it is written (in kana, or with kanji): right when every character was
    * written to its end with every stroke accepted; nearly, when only a
    * stroke's order or direction was wrong; missed when a character was not
    * written, or a stroke was not the one expected.
    */
  def handwritten(
      written: List[WritingAttempt],
      ways: Set[String]
  ): Verdict = {
    val outcomes = written.map(WritingCorrection.outcome)
    if (
      !ways(written.map(_.character).mkString) ||
      outcomes.contains(WritingOutcome.Wrong)
    ) {
      Verdict.Wrong
    } else if (outcomes.forall(_ == WritingOutcome.Right)) {
      Verdict.Right
    } else {
      Verdict.NearMiss
    }
  }

  /** A text's characters, each a whole code point. */
  def characters(text: String): List[String] =
    text.codePoints().toArray.toList.map(Character.toString)

  /** A meaning typed for a word: right when it is one of its glosses, French or
    * English, whatever the accents, articles and words in brackets.
    */
  def meaning(typed: String, word: DictionaryWord): Boolean = {
    val answer = french(typed)
    answer.nonEmpty && glosses(word).contains(answer)
  }

  /** A word's glosses, each part between commas apart, made comparable. */
  def glosses(word: DictionaryWord): List[String] =
    word.meanings
      .flatMap(_.glosses)
      .flatMap(_.split("[,;/]"))
      .map(french)
      .filter(_.nonEmpty)

  private val articles =
    """^(?:(?:le|la|les|un|une|des|du|de la|de|se|to|be|a|an|the|etre|être) +|l'|d'|s')+""".r

  /** A meaning made comparable: lower case, without accents, without what is in
    * brackets, without a leading article or "to".
    */
  def french(text: String): String = {
    val bare = Normalizer
      .normalize(text.toLowerCase.trim, Normalizer.Form.NFD)
      .replaceAll("\\p{M}", "")
      .replaceAll("\\([^)]*\\)", " ")
      .replaceAll("[^\\p{L}\\p{N}' -]", " ")
      .replaceAll("\\s+", " ")
      .trim
    articles.replaceFirstIn(bare, "").trim
  }

  // the vowel each hiragana ends in
  private val vowelOf: Map[Char, Char] =
    Kana.all
      .filter(kana =>
        kana.script == Script.Hiragana && kana.character.length == 1
      )
      .map(kana => kana.character.head -> kana.romaji.last)
      .toMap ++ Map('ぁ' -> 'a', 'ぃ' -> 'i', 'ぅ' -> 'u', 'ぇ' -> 'e', 'ぉ' -> 'o')

  private val vowels =
    Map('あ' -> 'a', 'い' -> 'i', 'う' -> 'u', 'え' -> 'e', 'お' -> 'o')

  // a word without what a near miss gets wrong: small つ, long vowels, ー,
  // づ and ぢ for ず and じ
  private def loose(text: String): String = {
    val out = StringBuilder()
    var previous = Option.empty[Char]
    for (character <- text) {
      val kept = character match {
        case 'っ' | 'ー'                       => None
        case 'づ'                             => Some('ず')
        case 'ぢ'                             => Some('じ')
        case 'を'                             => Some('お')
        case vowel if vowels.contains(vowel) =>
          val sound = vowels(vowel)
          val lengthens = previous.contains(sound) ||
            (previous.contains('o') && sound == 'u') ||
            (previous.contains('e') && sound == 'i')
          Option.unless(lengthens)(vowel)
        case other => Some(other)
      }
      kept.foreach { kana =>
        out += kana
        previous = vowelOf.get(kana)
      }
    }
    out.result()
  }
}
