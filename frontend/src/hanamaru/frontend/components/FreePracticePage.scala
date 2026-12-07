package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.lessons.*

import com.raquo.laminar.api.L.*

/** Free practice, apart from the lessons: the learner chooses how sentences are
  * asked (from French, into French, read in kana) and, if they wish, the
  * grammar points, words and kanji to work on, among those the server says they
  * have learned; then sentences and short texts the tutor writes on them, as
  * long as they go on; recorded as nothing.
  */
class FreePracticePage(bus: AppBus) extends ReactiveElement {

  private val shownNow: EventStream[Unit] =
    bus.events.events.collect { case AppEvent.PageShown(Page.FreePractice) =>
      ()
    }

  private val choices: Signal[Option[AppResult[FreeChoices]]] = shownNow
    .flatMapSwitch(_ =>
      bus.request(AppCommand.LoadFreeChoices) {
        case AppEvent.FreeChoicesLoaded(loaded) => loaded
      }
    )
    .map(Some(_))
    .startWith(None)

  // every way of asking, unless left out
  private val kindsLeftOut = Var(Set.empty[FreeKind])
  private val points = Var(Set.empty[String])
  private val words = Var(Set.empty[String])
  private val kanji = Var(Set.empty[String])
  private val started = Var(Option.empty[FreeChoice])

  private def kindSaid(kind: FreeKind): String = kind match {
    case FreeKind.FromFrench =>
      Tr("Translate from French", "Traduire du français")
    case FreeKind.ToFrench =>
      Tr("Translate into French", "Traduire en français")
    case FreeKind.Reading => Tr("Read in kana", "Lire en kana")
  }

  private def kindsView(available: List[FreeKind]): HtmlElement = div(
    cls := "free-kinds",
    available.map(kind =>
      button(
        typ := "button",
        cls := "known-item",
        cls("is-chosen") <-- kindsLeftOut.signal.map(!_.contains(kind)),
        aria.pressed <-- kindsLeftOut.signal
          .map(!_.contains(kind))
          .map(
            _.toString
          ),
        kindSaid(kind),
        onClick --> (_ =>
          kindsLeftOut.update(now => if (now(kind)) now - kind else now + kind)
        )
      )
    )
  )

  // a kind of item to choose, its groups, how many are chosen, and a touch to
  // choose none
  private def chooser(
      heading: String,
      chosen: Var[Set[String]],
      groups: List[HtmlElement]
  ): HtmlElement = sectionTag(
    cls := "free-chooser",
    div(
      cls := "known-head",
      h2(heading),
      child <-- chosen.signal.map(now =>
        if (now.isEmpty)
          span(cls := "in-english", Tr("all, evenly", "tout, également"))
        else
          span(
            cls := "known-chosen-actions",
            Tr(s"${now.size} chosen", s"${now.size} choisis"),
            button(
              typ := "button",
              Tr("Choose none", "Tout désélectionner"),
              onClick --> (_ => chosen.set(Set.empty))
            )
          )
      )
    ),
    groups
  )

  private def unitTitle(unit: Option[KnownUnit]): String = unit.fold(
    Tr("Outside the units", "Hors des unités")
  )(each =>
    Tr(
      s"Unit ${each.number} · ${each.point.title}",
      s"Unité ${each.number} · ${each.point.title}"
    )
  )

  private def choosing(all: FreeChoices): HtmlElement = {
    val available = all.kinds
    div(
      cls := "free-choosing",
      p(
        Tr(
          "Sentences, a little richer than the lessons', and now and then a short text, on what you have learned, as long as you wish. Choose how they are asked and, if you wish, what they are on: each sentence holds some of what you choose, what is not in one yet first, and may hold other things you know. Nothing is recorded: it does not change your reviews.",
          "Des phrases, un peu plus riches que celles des leçons, et de temps en temps un petit texte, sur ce que tu as appris, aussi longtemps que tu veux. Choisis comment elles sont demandées et, si tu veux, sur quoi elles portent : chaque phrase contient une partie de ce que tu choisis, ce qui n'est encore passé dans aucune d'abord, et peut contenir d'autres choses que tu connais. Rien n'est enregistré : tes révisions ne changent pas."
        )
      ),
      h2(Tr("Asked", "Demandées")),
      kindsView(available),
      chooser(
        Tr("Grammar", "Grammaire"),
        points,
        all.points
          .groupBy(_.level)
          .toList
          .sortBy(-_._1)
          .map((level, its) =>
            ChoosableGroup[GrammarPoint](
              s"N$level",
              its,
              _.id,
              point =>
                Seq(title := point.title, span(lang := "ja", point.pattern)),
              points,
              ChoosableGroup.Folding.Open
            ).node
          )
      ),
      chooser(
        Tr("Words", "Mots"),
        words,
        all.words.map(group =>
          ChoosableGroup[KnownWord](
            unitTitle(group.unit),
            group.words,
            _.word.id.toString,
            KnownFaces.word,
            words,
            ChoosableGroup.Folding.Folded
          ).node
        )
      ),
      Option.when(all.kanji.nonEmpty)(
        chooser(
          Tr("Kanji", "Kanji"),
          kanji,
          all.kanji.map(group =>
            ChoosableGroup[KnownKanji](
              unitTitle(group.unit),
              group.kanji,
              _.kanji.literal,
              KnownFaces.kanji,
              kanji,
              ChoosableGroup.Folding.Folded
            ).node
          )
        )
      ),
      div(
        cls := "continue-actions",
        button(
          typ := "button",
          cls := "primary answer-submit",
          Tr("Start", "Commencer"),
          disabled <-- kindsLeftOut.signal.map(left =>
            available.forall(left.contains)
          ),
          onClick --> (_ =>
            started.set(
              Some(
                FreeChoice(
                  available.filterNot(kindsLeftOut.now().contains),
                  points.now().toList,
                  words.now().toList.flatMap(_.toLongOption),
                  kanji.now().toList
                )
              )
            )
          )
        )
      )
    )
  }

  override lazy val node: HtmlElement = div(
    cls := "free-practice-page",
    // the practice kept as the choices are loaded again; left, the choices
    // shown again
    child <-- started.signal.map {
      case Some(choice) =>
        ExerciseFrame(
          Val(Tr("Free practice", "Entraînement libre")),
          LessonExercises(bus, ExercisesOf.Free(choice)),
          Some(() => started.set(None))
        ).node
      case None =>
        div(
          div(
            cls := "review-bar",
            h1(Tr("Free practice", "Entraînement libre"))
          ),
          child <-- choices.map {
            case None               => p(cls := "in-english", "…")
            case Some(Left(reason)) => p(cls := "is-failed", reason)
            case Some(Right(all))   => choosing(all)
          }
        )
    }
  )
}
