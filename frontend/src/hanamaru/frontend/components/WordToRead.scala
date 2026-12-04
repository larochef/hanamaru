package hanamaru.frontend.components

import hanamaru.shared.kanji.ShownCharacter

import com.raquo.laminar.api.L.*

/** A word a kanji (`literal`) is read in, as the server shows it: the kanji
  * marked, the reading of each other kanji the learner does not read yet above
  * it, so that only the kanji is to be read.
  */
class WordToRead(
    literal: String,
    shown: String,
    characters: List[ShownCharacter]
) extends ReactiveElement {

  private val rubyTag = htmlTag("ruby")
  private val rtTag = htmlTag("rt")

  override lazy val node: HtmlElement = span(
    cls := "word-to-read",
    lang := "ja",
    if (characters.isEmpty) List(span(shown))
    else
      characters.map(each =>
        each.reading.fold(
          span(cls("is-asked") := each.character == literal, each.character)
        )(reading => span(rubyTag(each.character, rtTag(reading))))
      )
  )
}
