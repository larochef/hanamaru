package hanamaru.shared

import sttp.tapir.Schema

/** Where the tutor's model stands: its model being fetched (how much of it is
  * here, in percent), being loaded (its server fetched first, when needed),
  * ready, or failed and why.
  */
enum ModelState {
  case Downloading(model: String, percent: Int)
  case Starting
  case Ready
  case Failed(reason: String)
}

object ModelState {
  given Schema[ModelState] = Schema.derived
}
