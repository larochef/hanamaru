package hanamaru.backend.lessons

import hanamaru.backend.reference.{Analyser, SentenceLayout, Token}
import hanamaru.backend.storage.Places

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

import utest.*

object CurriculumTests extends TestSuite {
  private val points = Curriculum.points

  // the analyser's dictionary where the application keeps it, once it has been
  // started: without it, the examples cannot be analysed here
  private lazy val analyser: Option[Analyser] = {
    val places = Places.fromEnvironment(
      System.getenv().asScala.toMap,
      Path.of(System.getProperty("user.home"))
    )
    Some(Analyser.dictionaryIn(places.reference))
      .filter(Files.exists(_))
      .map(Analyser(_))
  }

  private def token(form: String, pos: String*) =
    Token(form, form, form, pos.toList)

  val tests: Tests = Tests {
    test("the points are named once, and rely only on points before them") {
      assert(points.map(_.id).distinct.size == points.size)
      points.zipWithIndex.foreach { (point, index) =>
        val before = points.take(index).map(_.id).toSet
        assert(point.requires.forall(before))
        assert(
          point.examples.nonEmpty,
          point.explanation.trim.nonEmpty,
          point.signature.nonEmpty
        )
      }
    }
    test("a signature marks the tokens of the sequence it finds") {
      val negative = points.find(_.id == "masen-mashita").get
      val tokens = List(
        token("食べる", "動詞", "一般", "*", "*", "下一段-バ行", "未然形-一般"),
        token("ます", "助動詞", "*", "*", "*", "助動詞-マス", "未然形-一般"),
        token("ぬ", "助動詞", "*", "*", "*", "助動詞-ヌ", "終止形-撥音便")
      )
      assert(negative.shownIn(tokens) == Set(1, 2))
      assert(negative.shownIn(tokens.take(2)).isEmpty)
      val masu = points.find(_.id == "masu").get
      // the present's signature asks for ます as it ends a sentence
      assert(masu.shownIn(tokens).isEmpty)
    }
    test("each example shows its point, and none that comes after it") {
      analyser match {
        case None =>
          println(
            "Examples not analysed: the analyser's dictionary is not in the cache"
          )
        case Some(analysis) =>
          // each example wrong, with what is wrong with it
          val wrong = points.zipWithIndex.flatMap { (point, index) =>
            point.examples.flatMap { example =>
              val tokens = analysis.tokens(example.japanese)
              val later = points
                .drop(index + 1)
                .filter(_.shownIn(tokens).nonEmpty)
                .map(_.id)
              Option.when(point.shownIn(tokens).isEmpty)(
                s"${example.japanese} does not show ${point.id}"
              ) ++
                Option.when(later.nonEmpty)(
                  s"${example.japanese} shows ${later.mkString(", ")}, after ${point.id}"
                )
            }
          }
          assert(wrong.isEmpty)
      }
    }
    test("the た of a past is told from the な and なら of だ") {
      analyser.foreach { analysis =>
        def shows(id: String, sentence: String) =
          points
            .find(_.id == id)
            .get
            .shownIn(analysis.tokens(sentence))
            .nonEmpty
        assert(
          shows("tara", "雨が降ったら、行きません。"),
          !shows("tara", "静かなら、いいです。")
        )
      }
    }
    test("numbers read as the lessons teach them, in a sentence") {
      analyser.foreach { analysis =>
        def read(sentence: String) = SentenceLayout
          .laidOut(analysis.tokens(sentence), _ => false)
          .map(_.text)
          .mkString
        assert(
          read("毎朝七時に起きます。") == "まいあさしちじにおきます。",
          read("10時20分に寝ます。") == "じゅうじにじゅっぷんにねます。",
          read("家族は四人です。") == "かぞくはよにんです。",
          read("鉛筆を三本買いました。") == "えんぴつをさんぼんかいました。",
          read("何本ありますか。") == "なんぼんありますか。",
          read("何冊読みましたか。") == "なんさつよみましたか。",
          read("四月一日から八月二十日まで") == "しがつついたちからはちがつはつかまで",
          read("会議は一日から三日までです。") == "かいぎはついたちからみっかまでです。",
          read("一日勉強しました。") == "いちにちべんきょうしました。",
          read("一昨日買いました。") == "おとといかいました。",
          read("三百円です。もう十分です。") == "さんびゃくえんです。もうじゅうぶんです。"
        )
      }
    }
    test("ところ of a moment is told from ところ of a place") {
      analyser.foreach { analysis =>
        val tokoro = points.find(_.id == "tokoro").get
        def shown(sentence: String) =
          tokoro.shownIn(analysis.tokens(sentence)).nonEmpty
        assert(
          shown("今、本を読んでいるところです。"),
          shown("さっき読んだところです。"),
          !shown("静かなところです。"),
          !shown("いいところだ。"),
          !shown("私のところです。"),
          !shown("きれいなところだ。")
        )
      }
    }
  }
}
