package hanamaru.backend.lessons

import java.util.{List as JavaList, Set as JavaSet}
import scala.util.Using

import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser
import org.commonmark.renderer.NodeRenderer
import org.commonmark.renderer.html.{HtmlNodeRendererContext, HtmlRenderer}

/** The lessons' explanations, written in Markdown in
  * `curriculum/explanations/<point>.md`, one file per point: paragraphs, lists
  * and tables (GitHub's), shown as HTML, the Japanese in them set apart
  * (`in-japanese`, `lang="ja"`) to be shown larger and read as Japanese.
  */
object Explanations {

  /** A point's explanation as written. */
  def of(point: String): String =
    Option(getClass.getResourceAsStream(s"/curriculum/explanations/$point.md"))
      .map(stream => Using.resource(stream)(_.readAllBytes()))
      .map(String(_, "UTF-8"))
      .getOrElse("")

  /** An explanation as HTML. */
  def html(markdown: String): String = renderer.render(parser.parse(markdown))

  /** Its first paragraph as HTML: what a unit's recap says of its point. */
  def introduction(markdown: String): String =
    Option(parser.parse(markdown).getFirstChild)
      .collect { case paragraph: Paragraph => renderer.render(paragraph) }
      .getOrElse("")

  private val extensions = JavaList.of(TablesExtension.create())

  private val parser = Parser.builder().extensions(extensions).build()

  private val renderer = HtmlRenderer
    .builder()
    .extensions(extensions)
    .nodeRendererFactory(JapaneseSetApart(_))
    .build()

  // Japanese in the French, set apart: a run of kana, kanji and their marks,
  // the spaces between the words of one sentence included
  private val japanese = "[぀-ヿ一-鿿〜・ー]+(?: [぀-ヿ一-鿿〜・ー]+)*".r

  final private class JapaneseSetApart(context: HtmlNodeRendererContext)
      extends NodeRenderer {
    private val html = context.getWriter

    override def getNodeTypes: JavaSet[Class[? <: Node]] =
      JavaSet.of(classOf[Text])

    override def render(node: Node): Unit = node match {
      case text: Text =>
        val literal = text.getLiteral
        val end = japanese.findAllMatchIn(literal).foldLeft(0) { (from, run) =>
          html.text(literal.substring(from, run.start))
          html.raw(s"""<span class="in-japanese" lang="ja">""")
          html.text(run.matched)
          html.raw("</span>")
          run.end
        }
        html.text(literal.substring(end))
      case _ => ()
    }
  }
}
