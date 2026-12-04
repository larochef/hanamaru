package hanamaru.backend.characters

import hanamaru.shared.routes.CharacterRoutes

import java.time.Instant

import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint

class CharacterApi(practice: CharacterPractice) {

  val endpoints: List[ServerEndpoint[Any, Identity]] = List(
    CharacterRoutes.practice.handleSuccess(_ =>
      practice.exercises(Instant.now())
    ),
    CharacterRoutes.ofUnit.handle(practice.ofUnit(_, Instant.now())),
    CharacterRoutes.chosen.handle(practice.chosen),
    CharacterRoutes.kanaReading.handle(practice.readKana(_, Instant.now())),
    CharacterRoutes.focusNext.handle(practice.focusNext),
    CharacterRoutes.focusDone.handle(practice.focusDone(_, Instant.now()))
  )
}
