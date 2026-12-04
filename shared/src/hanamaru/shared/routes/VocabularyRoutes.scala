package hanamaru.shared.routes

import hanamaru.shared.lessons.WordsKnown
import hanamaru.shared.vocabulary.*

import sttp.tapir.*
import sttp.tapir.json.jsoniter.*

object VocabularyRoutes {

  // which words, in the address: `?free=true`, `?unit=<point>`,
  // `?word=<id>&word=<id>…`, or none
  private val seriesOf: EndpointInput[SeriesOf] =
    query[Boolean]("free")
      .default(false)
      .and(query[Option[String]]("unit"))
      .and(query[List[Long]]("word"))
      .map((free, unit, words) =>
        if (words.nonEmpty) SeriesOf.Chosen(words)
        else
          unit.fold(if (free) SeriesOf.Free else SeriesOf.MyLesson)(
            SeriesOf.OfUnit(_)
          )
      ) {
        case SeriesOf.MyLesson      => (false, None, Nil)
        case SeriesOf.Free          => (true, None, Nil)
        case SeriesOf.OfUnit(point) => (false, Some(point), Nil)
        case SeriesOf.Chosen(words) => (false, None, words)
      }

  /** The words the learner has met, by unit ([[WordsKnown]]). */
  val known: PublicEndpoint[Unit, String, List[WordsKnown], Any] =
    Routes.baseRoute.get
      .in("vocabulary" / "known")
      .errorOut(Routes.refused)
      .out(jsonBody[List[WordsKnown]])

  /** A rapid series, planned: its words ([[SeriesOf]]) shown and asked in
    * order.
    */
  val series: PublicEndpoint[SeriesOf, String, List[SeriesTask], Any] =
    Routes.baseRoute.get
      .in("vocabulary" / "series")
      .in(seriesOf)
      .errorOut(Routes.refused)
      .out(jsonBody[List[SeriesTask]])

  /** Judges an answer and keeps it as a review. */
  val answer: PublicEndpoint[VocabularyAnswer, String, VocabularyVerdict, Any] =
    Routes.baseRoute.post
      .in("vocabulary" / "answers")
      .in(jsonBody[VocabularyAnswer])
      .errorOut(Routes.refused)
      .out(jsonBody[VocabularyVerdict])

  /** Keeps the learner's own word on an answer the code could not judge; and
    * says when a word missed comes back.
    */
  val selfGrade: PublicEndpoint[SelfGrade, String, ComesBack, Any] =
    Routes.baseRoute.post
      .in("vocabulary" / "self-grades")
      .in(jsonBody[SelfGrade])
      .errorOut(Routes.refused)
      .out(jsonBody[ComesBack])

  /** A sentence for a word, written by the tutor with the words the learner
    * knows and checked; none when none could be written. With `apartFrom`,
    * another word the learner gave for it (よる for ばん), one where only the word
    * fits.
    */
  val sentence: PublicEndpoint[(Long, Option[String]), String, Option[
    WordSentence
  ], Any] =
    Routes.baseRoute.get
      .in("vocabulary" / "sentence")
      .in(query[Long]("word"))
      .in(query[Option[String]]("apartFrom"))
      .errorOut(Routes.refused)
      .out(jsonBody[Option[WordSentence]])
}
