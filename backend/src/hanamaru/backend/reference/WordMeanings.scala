package hanamaru.backend.reference

import scala.util.Using

import com.github.plokhotnyuk.jsoniter_scala.core.*
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker

/** The French meaning of words whose JMdict French glosses come lumped in one
  * sense, sorted alphabetically, the usual one not first (出口: « fuite, orifice,
  * passerelle, sortie »), written by hand in `vocabulary/meanings.json`, each
  * with the word's JMdict number and one of its forms, to be read, in the order
  * of its English senses: the word's first French sense, before JMdict's.
  */
object WordMeanings {

  /** A meaning as written: the word, one of its forms, its meaning's glosses.
    */
  final case class Written(word: Long, form: String, meanings: List[String])

  given JsonValueCodec[List[Written]] = JsonCodecMaker.make

  lazy val all: List[Written] =
    Using.resource(getClass.getResourceAsStream("/vocabulary/meanings.json"))(
      readFromStream[List[Written]](_)
    )

  private lazy val byWord = all.map(each => each.word -> each.meanings).toMap

  /** The meaning written for a word, if it has one. */
  def of(word: Long): Option[List[String]] = byWord.get(word)
}
