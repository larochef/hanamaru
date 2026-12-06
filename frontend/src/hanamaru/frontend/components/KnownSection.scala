package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.lessons.*

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec

/** What the learner knows of words or kanji (`A`), by unit, as the server lists
  * it (`load`, each time `shown` fires and once a series is closed): each
  * acquired or still learning, those learning shown so, and the acquired alone
  * on demand; a unit's kanji not met yet shown among them, dashed, neither gone
  * over nor chosen. A unit's are gone over in one touch; any of them, chosen
  * with a touch each, across units, together. A series (`practice`, on the
  * items, and how to close it) opens in a pop-in, kept as reviews.
  */
class KnownSection[A](
    bus: AppBus,
    shown: EventStream[Unit],
    load: () => EventStream[AppResult[List[(Option[KnownUnit], List[A])]]],
    key: A => String,
    knowing: A => Knowing,
    face: A => Seq[Modifier[HtmlElement]],
    counted: Int => String,
    practice: (List[A], () => Unit) => HtmlElement
) extends ReactiveElement {

  private val reloads = EventBus[Unit]()
  private val chosen = Var(Set.empty[String])
  private val acquiredOnly = Var(false)
  // the series open: its heading and its items
  private val opened = Var(Option.empty[(String, List[A])])

  private val groups
      : Signal[Option[AppResult[List[(Option[KnownUnit], List[A])]]]] =
    EventStream
      .merge(shown, reloads.events)
      .flatMapSwitch(_ => load())
      .map(Some(_))
      .startWith(None)

  private def close(): Unit = {
    opened.set(None)
    reloads.writer.onNext(())
  }

  private def titleOf(unit: Option[KnownUnit]): String = unit.fold(
    Tr("Outside the units", "Hors des unités")
  )(each =>
    Tr(
      s"Unit ${each.number} · ${each.point.title}",
      s"Unité ${each.number} · ${each.point.title}"
    )
  )

  // where a unit stands, said beside its title when it is not left
  private def placeOf(unit: Option[KnownUnit]): Option[String] =
    unit.map(_.place).collect {
      case UnitPlace.UnderWay => Tr("under way", "en cours")
      case UnitPlace.Ahead    => Tr("to come", "à venir")
    }

  private def met(item: A): Boolean = knowing(item) != Knowing.NotMet

  private def itemView(item: A): HtmlElement = {
    val id = key(item)
    button(
      typ := "button",
      cls := "known-item",
      cls("is-learning") := knowing(item) == Knowing.Learning,
      cls("is-not-met") := !met(item),
      disabled := !met(item),
      cls("is-chosen") <-- chosen.signal.map(_.contains(id)),
      aria.pressed <-- chosen.signal.map(_.contains(id).toString),
      face(item),
      onClick --> (_ =>
        chosen.update(now => if (now(id)) now - id else now + id)
      )
    )
  }

  private def groupView(
      unit: Option[KnownUnit],
      items: List[A],
      underWay: Boolean
  ): HtmlElement = {
    val title = titleOf(unit)
    val gone = items.filter(met)
    htmlTag("details")(
      cls := "known-unit",
      // the unit under way open, the others folded
      Option.when(underWay)(
        htmlAttr("open", BooleanAsAttrPresenceCodec) := true
      ),
      htmlTag("summary")(
        span(cls := "known-unit-title", title),
        placeOf(unit).map(place => span(cls := "known-unit-place", place)),
        span(
          cls := "known-unit-count",
          if (gone.size == items.size) counted(items.size)
          else
            Tr(
              s"${gone.size} of ${items.size}",
              s"${gone.size} sur ${items.size}"
            )
        )
      ),
      Option.when(gone.nonEmpty)(
        div(
          cls := "known-unit-actions",
          button(
            cls := "primary",
            Tr("Go over this unit", "Réviser cette unité"),
            onClick --> (_ => opened.set(Some(title -> gone)))
          ),
          button(
            Tr("Choose them all", "Tout choisir"),
            onClick --> (_ => chosen.update(_ ++ gone.map(key)))
          )
        )
      ),
      div(cls := "known-items", items.map(itemView))
    )
  }

  private def listed(all: List[(Option[KnownUnit], List[A])]): HtmlElement =
    div(
      children <-- acquiredOnly.signal.map { only =>
        val kept = all
          .map((unit, items) =>
            unit -> items
              .filter(item => !only || knowing(item) == Knowing.Acquired)
          )
          .filter(_._2.nonEmpty)
        if (kept.isEmpty)
          List(p(cls := "in-english", Tr("Nothing yet.", "Rien encore.")))
        else
          kept.map { (unit, items) =>
            groupView(
              unit,
              items,
              unit.exists(_.place == UnitPlace.UnderWay)
            )
          }
      }
    )

  private def chosenBar(all: List[A]): HtmlElement = div(
    cls := "known-chosen",
    child <-- chosen.signal.map { now =>
      val items = all.filter(item => now(key(item)))
      if (items.isEmpty)
        span(
          cls := "in-english",
          Tr(
            "Touch some to choose them, then go over them together.",
            "Touche-en pour les choisir, puis révise-les ensemble."
          )
        )
      else
        div(
          cls := "known-chosen-actions",
          button(
            cls := "primary",
            Tr(
              s"Go over the ${items.size} chosen",
              s"Réviser les ${items.size} choisis"
            ),
            onClick --> (_ =>
              opened.set(Some(Tr("Chosen", "Sélection") -> items))
            )
          ),
          button(
            Tr("Choose none", "Tout désélectionner"),
            onClick --> (_ => chosen.set(Set.empty))
          )
        )
    }
  )

  override lazy val node: HtmlElement = sectionTag(
    cls := "known-section",
    div(
      cls := "known-head",
      h2(Tr("Those I know", "Ceux que je connais")),
      label(
        cls := "known-filter",
        input(
          typ := "checkbox",
          checked <-- acquiredOnly.signal,
          onInput.mapToChecked --> acquiredOnly.writer
        ),
        Tr("Acquired only", "Seulement les acquis")
      )
    ),
    child <-- groups.map {
      case None               => p(cls := "in-english", "…")
      case Some(Left(reason)) => p(cls := "is-failed", reason)
      case Some(Right(all))   =>
        val items = all.flatMap(_._2).filter(met)
        val acquired = items.count(knowing(_) == Knowing.Acquired)
        val notMet = all.exists(_._2.exists(!met(_)))
        div(
          p(
            cls := "known-count",
            Tr(
              s"${counted(items.size)} met, $acquired acquired; those still learning are dotted",
              s"${counted(items.size)} vus, dont $acquired acquis ; ceux en cours d'apprentissage sont en pointillés"
            ),
            Option.when(notMet)(
              Tr(
                ", those of the units not met yet dashed.",
                ", ceux des unités pas encore vus en tirets."
              )
            ),
            Option.when(!notMet)(".")
          ),
          chosenBar(items),
          listed(all)
        )
    },
    child.maybe <-- opened.signal.map(
      _.map((heading, items) =>
        Modal(heading, practice(items, () => close()), () => close()).node
      )
    )
  )
}
