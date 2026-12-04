package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr
import hanamaru.frontend.model.*
import hanamaru.shared.ModelState
import hanamaru.shared.settings.*

import com.raquo.laminar.api.L.*

/** The settings: the tutor's model, and the llama.cpp build serving it, where
  * it comes from, the newest one published on GitHub and fetching it. Asked
  * again each time the page is shown, as the tutor starts, and once a build is
  * fetched.
  */
class SettingsPage(bus: AppBus) extends ReactiveElement {

  private val checks = EventBus[Unit]()
  private val updates = EventBus[Unit]()

  private val settings: Signal[Option[AppResult[Settings]]] =
    bus.events.events
      .collect {
        case AppEvent.PageShown(Page.Settings) => ()
        case AppEvent.ServerChecked(_)         => ()
        case AppEvent.LlamaCppUpdated(_)       => ()
      }
      .flatMapSwitch(_ =>
        bus.request(AppCommand.LoadSettings) {
          case AppEvent.SettingsLoaded(settings) => settings
        }
      )
      .map(Some(_))
      .startWith(None)

  private val latest: Signal[Option[AppResult[LlamaRelease]]] = checks.events
    .flatMapSwitch(_ =>
      bus.request(AppCommand.CheckLlamaCpp) {
        case AppEvent.LlamaCppChecked(release) => release
      }
    )
    .map(Some(_))
    .startWith(None)

  // none asked yet, being fetched, or what it did
  private val updated: Signal[Option[Option[AppResult[LlamaUpdate]]]] =
    updates.events
      .flatMapSwitch(_ =>
        bus
          .request(AppCommand.UpdateLlamaCpp) {
            case AppEvent.LlamaCppUpdated(update) => update
          }
          .map(Some(_))
          .startWith(None)
      )
      .map(Some(_))
      .startWith(None)

  private def stateOf(state: ModelState): String = state match {
    case ModelState.Ready    => Tr("ready", "prêt")
    case ModelState.Starting => Tr("starting…", "en cours de démarrage…")
    case ModelState.ModelMissing(name) =>
      Tr(
        s"its model is not in the Hugging Face cache ($name)",
        s"son modèle n'est pas dans le cache Hugging Face ($name)"
      )
    case ModelState.Failed(reason) =>
      Tr(s"could not start: $reason", s"n'a pas pu démarrer : $reason")
  }

  private def modelView(model: TutorModel): HtmlElement = sectionTag(
    cls := "settings-section",
    h2(Tr("The tutor's model", "Le modèle du tuteur")),
    dl(
      dt(Tr("Model", "Modèle")),
      dd(code(model.file)),
      dt(Tr("Repository", "Dépôt")),
      dd(code(model.repository)),
      dt(Tr("Multi-token prediction", "Prédiction multi-tokens (MTP)")),
      dd(
        model.mtp.fold[Modifier[HtmlElement]](
          Tr("none", "aucune")
        )(file => code(file))
      ),
      dt(Tr("State", "État")),
      dd(stateOf(model.state))
    )
  )

  private def sourceOf(source: LlamaSource): HtmlElement = source match {
    case LlamaSource.Kept =>
      p(
        Tr(
          "Kept up to date by Hanamaru: the newest build is looked for at each start.",
          "Tenu à jour par Hanamaru : la dernière build est cherchée à chaque démarrage."
        )
      )
    case LlamaSource.Pinned(path, file) =>
      p(
        Tr("Pinned to ", "Épinglé sur "),
        code(path),
        Tr(" by the key ", " par la clé "),
        code("llama.server"),
        Tr(" in ", " dans "),
        code(file),
        Tr(
          ": take that key away for Hanamaru to keep it up to date.",
          " : retire cette clé pour qu'Hanamaru le tienne à jour."
        )
      )
  }

  // built once, outside what is shown again as the settings come: each
  // request is sent once, when asked
  private lazy val latestView: HtmlElement = div(
    cls := "settings-actions",
    button(
      Tr("Look for the newest build", "Chercher la dernière build"),
      onClick.mapToUnit --> checks.writer
    ),
    child.maybe <-- latest.map(_.map {
      case Left(reason)                     => span(cls := "is-failed", reason)
      case Right(release) if !release.newer =>
        span(
          Tr(
            s"The newest published, b${release.build}, is the one serving.",
            s"La dernière publiée, b${release.build}, est celle en service."
          )
        )
      case Right(release) =>
        span(
          Tr(
            s"b${release.build} is published. ",
            s"La b${release.build} est publiée. "
          ),
          child.maybe <-- kept.map(
            Option.when(_)(
              button(
                cls := "primary",
                Tr(
                  s"Update to b${release.build}",
                  s"Mettre à jour vers b${release.build}"
                ),
                disabled <-- updated.map(_.contains(None)),
                onClick.mapToUnit --> updates.writer
              )
            )
          )
        )
    }),
    child.maybe <-- updated.map(_.map {
      case None =>
        span(Tr("Fetching it…", "Téléchargement…"))
      case Some(Left(reason)) => span(cls := "is-failed", reason)
      case Some(Right(LlamaUpdate.Updated(build))) =>
        span(
          Tr(
            s"b$build fetched: the tutor starts again on it.",
            s"b$build téléchargée : le tuteur redémarre dessus."
          )
        )
      case Some(Right(LlamaUpdate.UpToDate(build))) =>
        span(Tr(s"b$build is already here.", s"La b$build est déjà là."))
      case Some(Right(LlamaUpdate.Pinned(_, _))) =>
        span(
          Tr(
            "The server is pinned: nothing fetched.",
            "Le serveur est épinglé : rien n'est téléchargé."
          )
        )
    })
  )

  // whether Hanamaru keeps the build up to date: only then is one fetched
  private val kept: Signal[Boolean] =
    settings.map(_.exists(_.exists(_.llamaCpp.source == LlamaSource.Kept)))

  private def llamaCppView(llamaCpp: LlamaCpp): HtmlElement = div(
    p(
      Tr("Build serving the tutor: ", "Build qui sert le tuteur : "),
      llamaCpp.build.fold[Modifier[HtmlElement]](
        Tr("none yet", "aucune pour l'instant")
      )(build => code(s"b$build"))
    ),
    sourceOf(llamaCpp.source)
  )

  override lazy val node: HtmlElement = div(
    cls := "settings-page",
    h1(Tr("Settings", "Réglages")),
    child <-- settings.map {
      case None               => p(cls := "in-english", "…")
      case Some(Left(reason)) => p(cls := "is-failed", reason)
      case Some(Right(now))   => modelView(now.model)
    },
    sectionTag(
      cls := "settings-section",
      h2("llama.cpp"),
      child.maybe <-- settings.map(
        _.flatMap(_.toOption).map(now => llamaCppView(now.llamaCpp))
      ),
      latestView
    )
  )
}
