package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec

/** A group of items (`A`), under its title, folded or not (`folding`), each
  * chosen or not with a touch, those that can be (`choosable`) all chosen in
  * one; `chosen` holds the keys of those chosen, across groups. Beside the
  * title, `aside`; before the touch that chooses them all, `actions`; on each
  * item, its `look`.
  */
class ChoosableGroup[A](
    title: String,
    items: List[A],
    key: A => String,
    face: A => Seq[Modifier[HtmlElement]],
    chosen: Var[Set[String]],
    folding: ChoosableGroup.Folding,
    aside: Seq[Modifier[HtmlElement]] = Nil,
    actions: Seq[Modifier[HtmlElement]] = Nil,
    look: A => Modifier[HtmlElement] = (_: A) => emptyMod,
    choosable: A => Boolean = (_: A) => true
) extends ReactiveElement {

  private def itemView(item: A): HtmlElement = {
    val id = key(item)
    button(
      typ := "button",
      cls := "known-item",
      look(item),
      disabled := !choosable(item),
      cls("is-chosen") <-- chosen.signal.map(_.contains(id)),
      aria.pressed <-- chosen.signal.map(_.contains(id).toString),
      face(item),
      onClick --> (_ =>
        chosen.update(now => if (now(id)) now - id else now + id)
      )
    )
  }

  override lazy val node: HtmlElement = {
    val all = items.filter(choosable).map(key)
    htmlTag("details")(
      cls := "known-unit",
      Option.when(folding == ChoosableGroup.Folding.Open)(
        htmlAttr("open", BooleanAsAttrPresenceCodec) := true
      ),
      htmlTag("summary")(span(cls := "known-unit-title", title), aside),
      Option.when(all.nonEmpty)(
        div(
          cls := "known-unit-actions",
          actions,
          button(
            typ := "button",
            Tr("Choose them all", "Tout choisir"),
            onClick --> (_ => chosen.update(_ ++ all))
          )
        )
      ),
      div(cls := "known-items", items.map(itemView))
    )
  }
}

object ChoosableGroup {

  /** Whether a group shows its items at first, or only its title. */
  enum Folding {
    case Open, Folded
  }
}
