package hanamaru.frontend.components

import hanamaru.shared.lessons.*

import com.raquo.laminar.api.L.*

/** How a word or a kanji the learner knows shows in their lists: a word by its
  * writing (unless usually in kana) and its reading, its meaning on hover; a
  * kanji with its mark, its first meaning, its meanings on hover.
  */
object KnownFaces {

  def word(known: KnownWord): Seq[Modifier[HtmlElement]] = {
    val word = known.word
    Seq(
      title := word.firstMeaning,
      Option
        .unless(word.usuallyKana)(
          word.writings.headOption.map(span(lang := "ja", _))
        )
        .flatten,
      span(
        cls := "known-reading",
        lang := "ja",
        word.readings.headOption.getOrElse("")
      )
    )
  }

  def kanji(known: KnownKanji): Seq[Modifier[HtmlElement]] = Seq(
    title := known.kanji.meanings.take(3).mkString(", "),
    Option.when(known.stage != KanjiStage.NotMet)(KanjiMark(known.stage).node),
    span(cls := "known-kanji", lang := "ja", known.kanji.literal),
    span(
      cls := "known-reading",
      known.kanji.meanings.headOption.getOrElse("")
    )
  )
}
