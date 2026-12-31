package hanamaru.backend.lessons

import hanamaru.backend.reference.Analyser
import hanamaru.backend.storage.Places

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

import utest.*

/** The て forms found in sentences, and what they are made from. Needs the
  * analyser's data in the cache.
  */
object TeFormsTests extends TestSuite {

  private val places = Places.fromEnvironment(
    System.getenv().asScala.toMap,
    Path.of(System.getProperty("user.home"))
  )

  private lazy val analyser: Option[Analyser] =
    Some(Analyser.dictionaryIn(places.reference))
      .filter(Files.exists(_))
      .map(Analyser(_))

  // the first て form of a sentence: what it is made from, and itself
  private def found(
      analysis: Analyser,
      sentence: String
  ): Option[(String, String)] = {
    val tokens = analysis.tokens(sentence)
    TeForms
      .in(tokens, tokens.indices.toSet)
      .headOption
      .map(each => each.from -> each.tokens.map(tokens(_).reading).mkString)
  }

  val tests: Tests = Tests {
    test("each kind of verb and adjective, from the form the lessons use") {
      analyser.foreach { analysis =>
        List(
          "名前を書いてください。" -> ("かきます", "かいて"),
          "泳いでください。" -> ("およぎます", "およいで"),
          "話してください。" -> ("はなします", "はなして"),
          "待ってください。" -> ("まちます", "まって"),
          "死んでしまいました。" -> ("しにます", "しんで"),
          "遊んでいます。" -> ("あそびます", "あそんで"),
          "飲んでください。" -> ("のみます", "のんで"),
          "部屋に入ってください。" -> ("はいります", "はいって"),
          "本を買ってください。" -> ("かいます", "かって"),
          "窓を開けてください。" -> ("あけます", "あけて"),
          "着物を着てください。" -> ("きます", "きて"),
          "一緒に行ってください。" -> ("いきます", "いって"),
          "早く来てください。" -> ("きます", "きて"),
          "勉強してください。" -> ("します", "して"),
          "先生がいらっしゃっています。" -> ("いらっしゃいます", "いらっしゃって"),
          "食べられてしまいました。" -> ("たべられます", "たべられて"),
          "この部屋は明るくて、広いです。" -> ("あかるい", "あかるくて"),
          "ここは静かで、広いです。" -> ("しずか", "しずかで"),
          "この花は綺麗で、白いです。" -> ("きれい", "きれいで"),
          "姉は元気で、明るいです。" -> ("げんき", "げんきで"),
          "この傘は緑で、軽いです。" -> ("みどり", "みどりで"),
          "天気がよくて、うれしいです。" -> ("いい", "よくて"),
          "明日は来なくてもいいです。" -> ("こない", "こなくて")
        ).foreach { (sentence, expected) =>
          val made = found(analysis, sentence)
          assert(made.contains(expected))
        }
        val negative = found(analysis, "飲まないでください。")
        val place = found(analysis, "図書館で勉強します。")
        assert(negative.isEmpty, place.isEmpty)
      }
    }
    test("the rule said as the lesson says it") {
      def said(from: String, te: String) =
        TeForms.rule(from, te).split(" : ").last
      assert(
        said("たべます", "たべて") == "ます est simplement remplacé par て.",
        said("します", "して") == "ます est simplement remplacé par て.",
        said("みます", "みて").contains("une exception à retenir"),
        said("おきます", "おきて").contains("une exception à retenir"),
        said("かきます", "かいて") == "き devient いて.",
        said("はなします", "はなして") == "し devient して.",
        said("かいます", "かって") == "い devient って.",
        said("いきます", "いって") == "c'est l'exception des verbes en きます.",
        said("あかるい", "あかるくて") == "le い final devient くて.",
        said("こない", "こなくて") == "ない devient なくて."
      )
    }
  }
}
