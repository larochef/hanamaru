package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.ReferenceDataState
import hanamaru.shared.characters.CharactersOf
import hanamaru.shared.kanji.Kanji
import hanamaru.shared.lessons.{KanjiStage, KnownKanji}

import com.raquo.laminar.api.L.*

/** The kanji the learner knows, by unit, to go over ([[KnownSection]]); then
  * the kanji of the school grades, one grade at a time, the most frequent
  * first, those met marked as far as they are ([[KanjiMark]]); each a link to
  * its page.
  */
class KanjiChart(bus: AppBus) extends ReactiveElement {
  private val grades = 1 to 6
  private val grade = Var(1)

  private val ready: Signal[Boolean] = bus.events.events
    .collect { case AppEvent.ServerChecked(status) =>
      status.kanji == ReferenceDataState.Ready
    }
    .startWith(false)

  private val shown: Signal[Boolean] = bus.events.events
    .collect { case AppEvent.PageShown(page) => page == Page.KanjiChart }
    .startWith(false)

  private val kanji: Signal[List[Kanji]] = shown
    .combineWith(ready, grade.signal)
    .changes
    .distinct
    .flatMapSwitch {
      case (true, true, wanted) =>
        bus
          .request(AppCommand.LoadKanjiGrade(wanted)) {
            case AppEvent.KanjiGradeLoaded(`wanted`, kanji) => kanji
          }
          .collect { case Right(kanji) => kanji }
      case _ => EventStream.empty
    }
    .startWith(Nil)

  // how far each kanji met is, as the list of those met says
  private val stages: Signal[Map[String, KanjiStage]] = bus.events.events
    .collect { case AppEvent.KnownKanjiLoaded(known) =>
      known
        .flatMap(_.kanji)
        .filter(_.stage != KanjiStage.NotMet)
        .map(each => each.kanji.literal -> each.stage)
        .toMap
    }
    .startWith(Map.empty)

  private def cell(each: Kanji): HtmlElement =
    PageLink(
      bus,
      Page.KanjiCharacter(each.literal),
      cls := "kanji-cell",
      child.maybe <-- stages.map(
        _.get(each.literal).map(KanjiMark(_).node)
      ),
      span(cls := "kanji", lang := "ja", each.literal),
      span(cls := "kanji-meaning", each.meanings.headOption.getOrElse(""))
    ).node

  override lazy val node: HtmlElement = div(
    cls := "kanji-chart",
    // kept up to date while the page is there, the cells shown after
    stages --> Observer.empty,
    h1(Tr("Kanji", "Kanji")),
    KnownSection[KnownKanji](
      bus,
      shown.changes.filter(identity).mapToUnit,
      () =>
        bus
          .request(AppCommand.LoadKnownKanji) {
            case AppEvent.KnownKanjiLoaded(known) =>
              known.map(group => group.unit -> group.kanji)
          },
      _.kanji.literal,
      _.stage.knowing,
      known =>
        Seq(
          title := known.kanji.meanings.take(3).mkString(", "),
          Option.when(known.stage != KanjiStage.NotMet)(
            KanjiMark(known.stage).node
          ),
          span(cls := "known-kanji", lang := "ja", known.kanji.literal),
          span(
            cls := "known-reading",
            known.kanji.meanings.headOption.getOrElse("")
          )
        ),
      count => Tr(s"$count kanji", s"$count kanji"),
      (known, close) =>
        CharacterPractice(
          bus,
          close,
          CharactersOf.Chosen(known.map(_.kanji.literal))
        ).node
    ).node,
    h2(Tr("The school kanji", "Les kanji de l'école")),
    p(
      cls := "in-english",
      Tr(
        "The kanji taught in Japanese schools, year by year, the most frequent first. Those of the first two years are learned in My lesson, with the words of each unit; these pages are to discover them and write them freely.",
        "Les kanji appris à l'école au Japon, année par année, les plus fréquents d'abord. Ceux des deux premières années s'apprennent dans Ma leçon, avec les mots de chaque unité ; ces pages servent à les découvrir et à les écrire librement."
      )
    ),
    div(
      cls := "step-tabs",
      grades.map(each =>
        button(
          cls("is-selected") <-- grade.signal.map(_ == each),
          Tr(s"Year $each", s"Année $each"),
          onClick.mapTo(each) --> grade.writer
        )
      )
    ),
    p(
      cls := "in-english",
      child.text <-- kanji.map(all =>
        Tr(s"${all.size} kanji", s"${all.size} kanji")
      )
    ),
    div(
      cls := "kanji-marks",
      KanjiStage.values.toList
        .filter(_ != KanjiStage.NotMet)
        .map(stage => span(KanjiMark(stage).node, KanjiMark.said(stage)))
    ),
    div(cls := "kanji-grid", children <-- kanji.map(_.map(cell)))
  )
}
