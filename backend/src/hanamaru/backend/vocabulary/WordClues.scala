package hanamaru.backend.vocabulary

import scala.util.Using

import com.github.plokhotnyuk.jsoniter_scala.core.*
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker

/** What tells apart words the dictionary gives nearly the same meanings (これ, それ
  * and あれ all « ceci, cela »; 晩 and 夜 both « nuit, soir »), written by hand in
  * `vocabulary/clues.json`, each with the word's JMdict number and one of its
  * forms, to be read: shown with the word's meanings, so that the word asked is
  * the one the learner can tell.
  */
object WordClues {

  /** A clue as written: the word, one of its forms, the clue in French. */
  final case class Written(word: Long, form: String, clue: String)

  given JsonValueCodec[List[Written]] = JsonCodecMaker.make

  lazy val all: List[Written] =
    Using.resource(getClass.getResourceAsStream("/vocabulary/clues.json"))(
      readFromStream[List[Written]](_)
    )

  private lazy val byWord = all.map(each => each.word -> each.clue).toMap

  /** The clue of a word, if it has one. */
  def of(word: Long): Option[String] = byWord.get(word)
}
