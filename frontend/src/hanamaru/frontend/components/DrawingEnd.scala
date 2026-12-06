package hanamaru.frontend.components

/** What follows a character drawn, shown stroke by stroke or written, on one
  * line under it ([[ContinueButton]]): nothing; starting it again; or starting
  * it again beside the way on (`go`), the way on there from the first, or only
  * once it is written whole.
  */
enum DrawingEnd {
  case Done
  case StartAgain
  case GoOnAnyTime(go: () => Unit)
  case GoOnOnceWritten(go: () => Unit)
}
