package hanamaru.backend.reference

import scala.util.Using

import com.github.plokhotnyuk.jsoniter_scala.core.*
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker

/** What each kanji the units teach shows and how its drawing gives its meaning,
  * in French, written by hand in `kanji/stories.json`: its true origin when it
  * is known, an image to remember it by said as one otherwise.
  */
object KanjiStories {

  given JsonValueCodec[Map[String, String]] = JsonCodecMaker.make

  lazy val all: Map[String, String] =
    Using.resource(getClass.getResourceAsStream("/kanji/stories.json"))(
      readFromStream[Map[String, String]](_)
    )

  /** The story written for a kanji, if it has one. */
  def of(literal: String): Option[String] = all.get(literal)
}
