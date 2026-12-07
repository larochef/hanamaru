package hanamaru.backend.lessons

import hanamaru.shared.lessons.*
import hanamaru.shared.text.KanjiShown

import java.util.concurrent.{CompletableFuture, Executors}
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import scala.util.{Random, Try}

/** Free practices ([[FreePractice]]), on what the learner chose, going on as
  * long as they wish: each exercise written while the learner answers those
  * before (two ahead), so that they wait for one, not for all; each told what
  * those before held, so that what is held least comes first. An exercise the
  * tutor cannot write on its target is written on another, drawn once the first
  * is counted as failed. Only the latest practice is kept, and written: there
  * is one learner, and the tutor has better to do than a practice left. The
  * latest sentences written are shown to the tutor, from one practice to the
  * next, so that it says something else.
  */
final class FreePractices(
    exercises: Exercises,
    wordsKnown: () => Either[String, List[WordsKnown]],
    kanjiKnown: () => Either[String, List[KanjiKnown]]
) {
  import FreePractices.*

  private val ids = AtomicLong()
  private val latest = AtomicReference[Option[Practice]](None)
  // the latest sentences written, whatever their practice
  private val said = AtomicReference(List.empty[String])

  /** What a practice may be on: the ways of asking (reading once a kanji met is
    * written in a word met), the points learned, the words met a sentence can
    * say, and the kanji met written in them.
    */
  def choices(): Either[String, FreeChoices] =
    for {
      (_, pool) <- exercises.freePool()
      words <- wordsKnown()
      kanji <- kanjiKnown()
    } yield {
      val said = pool.words.map(_.id).toSet
      FreeChoices(
        available(pool),
        pool.points.map(_.summary),
        words
          .map(group =>
            group.copy(words = group.words.filter(each => said(each.word.id)))
          )
          .filter(_.words.nonEmpty),
        kanji
          .map(group =>
            group.copy(kanji =
              group.kanji
                .filter(each => pool.kanji.contains(each.kanji.literal))
            )
          )
          .filter(_.kanji.nonEmpty)
      )
    }

  /** A new practice on what is chosen, its first exercise once written, the
    * next ones being written.
    */
  def started(choice: FreeChoice): Either[String, FreeExercise] =
    exercises.freePool().flatMap { (upTo, pool) =>
      val kinds = choice.kinds.distinct.filter(available(pool).contains)
      if (kinds.isEmpty) Left("Choose at least one way of asking")
      else {
        val id = ids.incrementAndGet()
        latest.set(
          Some(Practice(id, upTo, pool, choice.copy(kinds = kinds)))
        )
        exercise(id, 0)
      }
    }

  /** A practice's exercise, the one at `index`, once written; the next ones
    * then written: at most the one after those asked so far.
    */
  def exercise(practice: Long, index: Int): Either[String, FreeExercise] =
    for {
      found <- latest
        .get()
        .filter(_.id == practice)
        .toRight("This practice is over: start another")
      slot <- found.slot(index, written).toRight("No such exercise")
      done <- Try(slot.get()).toOption.toRight(notWritten)
      exercise <- done.exercise.toRight(notWritten)
    } yield FreeExercise(practice, index, exercise)

  private def available(pool: FreePractice.Pool): List[FreeKind] =
    FreeKind.values.toList.filter(kind =>
      kind != FreeKind.Reading || pool.kanji.nonEmpty
    )

  // the exercise at `index`, on the first target drawn that the tutor writes
  // on, a few drawn at most; none once another practice has started
  private def written(
      practice: Practice,
      before: Written,
      index: Int
  ): Written = {
    val kind = FreePractice.kindAt(practice.choice.kinds, index)
    val passage = FreePractice.passageAt(kind, index)
    def attempt(left: Int, tally: FreePractice.Tally): Written =
      if (left == 0 || !latest.get().exists(_.id == practice.id)) {
        before.copy(exercise = None, tally = tally)
      } else {
        val target = FreePractice.target(
          practice.pool,
          practice.choice,
          tally,
          kind,
          passage,
          Random
        )
        exercises.freeExercise(
          target,
          kind,
          practice.upTo,
          said.get()
        ) match {
          case Some((exercise, tokens)) =>
            said.updateAndGet(_.:+(exercise.japanese).takeRight(sentencesShown))
            Written(
              Some(exercise),
              tally.heldIn(
                FreePractice.held(
                  practice.pool,
                  tokens,
                  exercise.parts
                    .filter(_.shownAs != KanjiShown.Kana)
                    .flatMap(_.written)
                )
              )
            )
          case None => attempt(left - 1, tally.failedOn(target.items))
        }
      }
    attempt(targetsTried, before.tally)
  }
}

object FreePractices {

  // the exercises written ahead of the one asked: a text, refused once or
  // twice, takes longer than a sentence is answered
  private val ahead = 2

  // the targets drawn for one exercise before giving it up
  private val targetsTried = 4

  // the sentences written before shown to the tutor: the latest
  private val sentencesShown = 12

  private val notWritten =
    "The tutor wrote nothing that fits what you have learned: is it running?"

  // a practice, its exercises written one after the other, each once the one
  // before is
  final private case class Practice(
      id: Long,
      upTo: Int,
      pool: FreePractice.Pool,
      choice: FreeChoice
  ) {
    private val slots = AtomicReference(
      Vector.empty[CompletableFuture[Written]]
    )

    // the one at `index`, and those `ahead` of it, set to be written; none
    // past the one after those set
    def slot(
        index: Int,
        write: (Practice, Written, Int) => Written
    ): Option[CompletableFuture[Written]] = synchronized {
      val set = slots.get()
      Option.when(index <= set.size) {
        val more = (set.size to index + ahead).foldLeft(set) { (done, at) =>
          done :+ done.lastOption.fold(
            CompletableFuture.supplyAsync(
              () => write(this, Written.none, at),
              writing
            )
          )(before =>
            before.thenApplyAsync(done => write(this, done, at), writing)
          )
        }
        slots.set(more)
        more(index)
      }
    }
  }

  // each exercise written once the one before is: the tutor is told it
  private val writing = Executors.newVirtualThreadPerTaskExecutor()

  // an exercise written, if any, and what those so far held
  final private case class Written(
      exercise: Option[LessonExercise],
      tally: FreePractice.Tally
  )

  private object Written {
    val none: Written = Written(None, FreePractice.Tally.empty)
  }
}
