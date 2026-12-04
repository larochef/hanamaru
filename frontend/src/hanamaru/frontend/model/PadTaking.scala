package hanamaru.frontend.model

import scala.util.Try

import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** When the writing box takes what is drawn as a character: by itself, once the
  * pen rests, or only when the learner says so (its Next button).
  */
enum PadTaking(val code: String) {
  case WhenPenRests extends PadTaking("when-pen-rests")
  case WhenAsked extends PadTaking("when-asked")
}

object PadTaking {
  private val key = "pad-taking"

  /** The learner's choice, kept in this browser: by itself, unless they chose
    * otherwise.
    */
  val chosen: Var[PadTaking] = Var(
    Try(Option(dom.window.localStorage.getItem(key))).toOption.flatten
      .flatMap(code => PadTaking.values.find(_.code == code))
      .getOrElse(WhenPenRests)
  )

  def choose(taking: PadTaking): Unit = {
    chosen.set(taking)
    Try(dom.window.localStorage.setItem(key, taking.code))
  }
}
