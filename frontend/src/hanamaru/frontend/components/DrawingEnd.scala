package hanamaru.frontend.components

import hanamaru.frontend.i18n.Tr

/** What follows a character drawn, shown stroke by stroke or written, in its
  * actions ([[ExerciseFrame.Actions]]): nothing; starting it again; or starting
  * it again beside the way on (`go`), the way on there from the first, or only
  * once it is written whole.
  */
enum DrawingEnd {
  case Done
  case StartAgain
  case GoOnAnyTime(go: () => Unit)
  case GoOnOnceWritten(go: () => Unit)
}

object DrawingEnd {

  /** The actions of a character drawn, `ended` or not, started again by
    * `again`.
    */
  def actions(
      end: DrawingEnd,
      again: () => Unit,
      ended: Boolean
  ): ExerciseFrame.Actions = {
    val startAgain = ExerciseFrame.Action(
      Tr("Start again", "Recommencer"),
      again,
      ExerciseFrame.Emphasis.Plain
    )
    def goOn(go: () => Unit) = ExerciseFrame.Action(
      Tr("Continue", "Continuer"),
      go,
      ExerciseFrame.Emphasis.Primary
    )
    (end, ended) match {
      case (DrawingEnd.Done, _)          => ExerciseFrame.Actions.None
      case (DrawingEnd.StartAgain, true) =>
        ExerciseFrame.Actions.Choosing(List(startAgain))
      case (DrawingEnd.StartAgain, false)     => ExerciseFrame.Actions.None
      case (DrawingEnd.GoOnAnyTime(go), true) =>
        ExerciseFrame.Actions.Choosing(List(startAgain, goOn(go)))
      case (DrawingEnd.GoOnAnyTime(go), false) =>
        ExerciseFrame.Actions.Choosing(List(goOn(go)))
      case (DrawingEnd.GoOnOnceWritten(go), true) =>
        ExerciseFrame.Actions.Choosing(List(startAgain, goOn(go)))
      case (DrawingEnd.GoOnOnceWritten(_), false) => ExerciseFrame.Actions.None
    }
  }
}
