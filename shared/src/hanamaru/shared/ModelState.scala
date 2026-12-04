package hanamaru.shared

import sttp.tapir.Schema

/** Where the tutor's model stands: its model file not found, being loaded (its
  * server fetched first, when needed), ready, or failed and why.
  */
enum ModelState {
  case ModelMissing(model: String)
  case Starting
  case Ready
  case Failed(reason: String)
}

object ModelState {
  given Schema[ModelState] = Schema.derived
}
