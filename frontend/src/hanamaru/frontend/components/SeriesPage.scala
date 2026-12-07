package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.vocabulary.SeriesOf

import com.raquo.laminar.api.L.*

/** A rapid series of words, asked each time the page is shown, and once it is
  * over, the unit they come from.
  */
class SeriesPage(bus: AppBus) extends ReactiveElement {

  private val pageShown: EventStream[Unit] =
    bus.events.events.collect { case AppEvent.PageShown(Page.Series) => () }

  private val series = VocabularySeries(bus, pageShown, SeriesOf.Free)

  override lazy val node: HtmlElement = div(
    cls := "series-page",
    ExerciseFrame(
      Val(Tr("Rapid series", "Série rapide")),
      series,
      Some(() => bus.send(AppCommand.ShowPage(Page.Home)))
    ).node,
    // where the unit stands, once a series is over
    UnitBanner(bus, EventStream.merge(pageShown, series.finished))
  )
}
