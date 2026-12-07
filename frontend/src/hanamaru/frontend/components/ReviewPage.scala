package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.kana.Kana
import hanamaru.shared.learner.{ItemStatus, KanaToReview}

import com.raquo.laminar.api.L.*

/** Kana reviewed one after the other: each shown, written guided, then from
  * memory, as long as the learner wishes, who moves on when ready. The kana
  * missed are chosen first.
  */
class ReviewPage(bus: AppBus) extends ReactiveElement {

  private val asked = EventBus[Option[String]]()

  // a kana picked when the page is shown, then at each "next kana"
  private val picked: Signal[Option[AppResult[Option[KanaToReview]]]] =
    EventStream
      .merge(
        bus.events.events.collect { case AppEvent.PageShown(Page.Review) =>
          None
        },
        asked.events
      )
      .flatMapSwitch(after =>
        bus.request(AppCommand.PickKanaToReview(after)) {
          case AppEvent.KanaToReviewPicked(kana) => kana
        }
      )
      .map(Some(_))
      .startWith(None)

  private val current: Signal[Option[KanaToReview]] =
    picked.map(_.flatMap(_.toOption).flatten)

  private val kana: Signal[Option[Kana]] =
    current.map(_.flatMap(review => Kana.find(review.character)))

  private def why(review: KanaToReview): String = review.status match {
    case ItemStatus.Learning  => Tr("Being learned", "En apprentissage")
    case ItemStatus.ToConfirm => Tr("To confirm", "À confirmer")
    case ItemStatus.Known     => Tr("Known", "Acquis")
    case ItemStatus.Unknown   => Tr("New", "Nouveau")
  }

  private def nothingYet: HtmlElement = p(
    Tr(
      "Nothing to review yet: take the placement test, or write kana from memory from the chart.",
      "Rien à réviser pour l'instant : passe le test de placement, ou écris des kana de mémoire depuis le tableau."
    )
  )

  private val practice = KanaPractice(bus, kana)

  // the kana practised, then the next one, in the frame of every exercise
  private val run = RunOf(
    StepOf(
      div(
        child.maybe <-- current.map(
          _.map(review => p(cls := "review-why", why(review)))
        ),
        practice.node
      ),
      practice.actions.combineWith(current).map {
        case (ExerciseFrame.Actions.Choosing(choices), Some(review)) =>
          ExerciseFrame.Actions.Choosing(choices :+ nextKana(review))
        case (ExerciseFrame.Actions.None, Some(review)) =>
          ExerciseFrame.Actions.Choosing(List(nextKana(review)))
        case (other, _) => other
      }
    ),
    Val(ExerciseFrame.Progress.Unknown),
    picked.map {
      case Some(Right(Some(_))) => false
      case _                    => true
    }
  )

  private def nextKana(review: KanaToReview): ExerciseFrame.Action =
    ExerciseFrame.Action(
      Tr("Next kana", "Kana suivant"),
      () => asked.writer.onNext(Some(review.character)),
      ExerciseFrame.Emphasis.Primary
    )

  override lazy val node: HtmlElement = div(
    cls := "review-page",
    child.maybe <-- picked.map {
      case Some(Right(None)) =>
        Some(div(h1(Tr("Review", "Révision")), nothingYet))
      case Some(Left(reason)) => Some(p(cls := "is-failed", reason))
      case _                  => None
    },
    div(
      hidden <-- run.over,
      ExerciseFrame(
        Val(Tr("Review", "Révision")),
        run,
        Some(() => bus.send(AppCommand.ShowPage(Page.Home)))
      ).node
    )
  )
}
