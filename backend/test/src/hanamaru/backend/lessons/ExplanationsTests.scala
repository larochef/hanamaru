package hanamaru.backend.lessons

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

import utest.*

object ExplanationsTests extends TestSuite {
  val tests: Tests = Tests {
    test("lists and tables are shown, the Japanese in them set apart") {
      val html = Explanations.html(
        """Le groupe de たべます :
          |
          |- **たべます** → たべて
          |
          || Avant ます | Devient |
          ||---|---|
          || き | いて |
          |""".stripMargin
      )
      assert(
        html.contains("<li><strong>"),
        html.contains("<th>Avant <span class=\"in-japanese\" lang=\"ja\">"),
        html.contains("<td><span class=\"in-japanese\" lang=\"ja\">き</span>"),
        html.contains("""<span class="in-japanese" lang="ja">たべます</span> :""")
      )
    }
    test("a unit's recap says the first paragraph alone") {
      assert(
        Explanations.introduction(
          "Un, deux.\n\n- trois"
        ) == "<p>Un, deux.</p>\n"
      )
    }
    test("each point has its explanation, and each explanation its point") {
      val written = Files
        .list(Path.of(getClass.getResource("/curriculum/explanations").toURI))
        .iterator()
        .asScala
        .map(_.getFileName.toString.stripSuffix(".md"))
        .toSet
      assert(written == Curriculum.points.map(_.id).toSet)
    }
  }
}
