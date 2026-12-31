package hanamaru.backend.writing

import hanamaru.shared.writing.*

import utest.*

/** What is drawn by hand, read without KanjiVG: a stroke the pen broke goes on,
  * strokes told apart by how long each is, a kanji taken only once it looks
  * written to its end.
  */
object HandwritingTests extends TestSuite {

  private def line(from: Point, to: Point, steps: Int = 10) =
    (0 to steps).toList.map(step =>
      Point(
        from.x + (to.x - from.x) * step / steps,
        from.y + (to.y - from.y) * step / steps
      )
    )

  val tests: Tests = Tests {
    test("a stroke the pen broke goes on; another one does not") {
      val down = line(Point(50, 20), Point(50, 60))
      assert(
        // back an instant later, a little further down
        StrokeBreaks.goesOn(down, Point(50, 68), 40),
        // back at once, right where it left, whatever the way
        StrokeBreaks.goesOn(down, Point(48, 61), 30),
        // too long off the screen: a stroke of its own
        !StrokeBreaks.goesOn(down, Point(50, 68), 200),
        // beside the stroke's end, not ahead: a dakuten's second tick
        !StrokeBreaks.goesOn(down, Point(58, 56), 40),
        // ahead, but too far
        !StrokeBreaks.goesOn(down, Point(50, 90), 40)
      )
    }
    test("two strokes told apart by which is the longer") {
      // the left long and the right short, or the other way, as い and り
      val models = List(
        "long-left" -> List(
          line(Point(30, 20), Point(30, 90)),
          line(Point(75, 30), Point(75, 70))
        ),
        "long-right" -> List(
          line(Point(30, 30), Point(30, 70)),
          line(Point(75, 20), Point(75, 90))
        )
      )
      val drawn = List(
        line(Point(40, 25), Point(40, 85)),
        line(Point(70, 30), Point(70, 70))
      )
      def gap(recogniser: CharacterRecognizer) = {
        val List(first, second) = recogniser.ranked(drawn): @unchecked
        assert(first.character == "long-left")
        second.distance - first.distance
      }
      // the lengths set the two further apart
      assert(
        gap(CharacterRecognizer(models)) > gap(
          CharacterRecognizer(models, CharacterRecognizer.Weights(shares = 0))
        )
      )
    }
    test("a kanji taken once whole, as many strokes and where it stands") {
      // 二 and 三, as lines across the box
      val two = List(
        line(Point(30, 35), Point(80, 35)),
        line(Point(20, 75), Point(90, 75))
      )
      val three = List(
        line(Point(30, 25), Point(80, 25)),
        line(Point(35, 55), Point(75, 55)),
        line(Point(20, 85), Point(90, 85))
      )
      val recogniser = CharacterRecognizer(List("二" -> two, "三" -> three))
      assert(
        recogniser.finished(three).map(_.character).contains("三"),
        // one stroke of three: nothing yet
        recogniser.finished(three.take(1)).isEmpty,
        // 二 drawn small in the box's left half: a part, not the kanji
        recogniser
          .finished(
            two.map(_.map(point => Point(point.x * 0.4 + 5, point.y)))
          )
          .isEmpty,
        recogniser.mostStrokes == 3
      )
    }
    test("a kanji's first part, where it stands in a longer one, is left") {
      def across(y: Double) = line(Point(20, y), Point(90, y))
      // 二 alone, and a kanji of 二 above another 二
      val two = List(across(35), across(75))
      val stacked = List(across(20), across(45), across(65), across(90))
      val recogniser = CharacterRecognizer(List("二" -> two, "≡" -> stacked))
      assert(
        recogniser.finished(two).map(_.character).contains("二"),
        // high in the box, as the longer one begins: written on
        recogniser.finished(List(across(26), across(50))).isEmpty,
        // without the longer one, 二 all the same
        CharacterRecognizer(List("二" -> two))
          .finished(List(across(26), across(50)))
          .nonEmpty
      )
    }
  }
}
