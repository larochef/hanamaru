package hanamaru.backend.lessons

import utest.*

import scala.util.Random

object ClockTimesTests extends TestSuite {
  import ClockTimes.Time

  val tests: Tests = Tests {
    test("the hours said apart: よじ, しちじ, くじ") {
      assert(
        (1 to 12).map(ClockTimes.hourRead).toList == List(
          "いちじ",
          "にじ",
          "さんじ",
          "よじ",
          "ごじ",
          "ろくじ",
          "しちじ",
          "はちじ",
          "くじ",
          "じゅうじ",
          "じゅういちじ",
          "じゅうにじ"
        )
      )
    }
    test(
      "the minutes take ぷん after 1, 3, 4, 6, 8 and 10, the last figure deciding"
    ) {
      assert(
        ClockTimes.minutesRead(1) == List("いっぷん"),
        ClockTimes.minutesRead(5) == List("ごふん"),
        ClockTimes.minutesRead(10) == List("じゅっぷん", "じっぷん"),
        ClockTimes.minutesRead(15) == List("じゅうごふん"),
        ClockTimes.minutesRead(20) == List("にじゅっぷん", "にじっぷん"),
        ClockTimes.minutesRead(36) == List("さんじゅうろっぷん"),
        ClockTimes.minutesRead(48) == List("よんじゅうはっぷん", "よんじゅうはちふん")
      )
    }
    test("a time written in figures, read in kana") {
      val exercise = ClockTimes.exercise(Time(7, 10, half = false))
      assert(
        exercise.japanese == "7時10分",
        exercise.french == "7 h 10",
        exercise.expected == "しちじじゅっぷん",
        exercise.alsoRight == List("しちじじっぷん")
      )
    }
    test("half past said with 半, on the hour without minutes") {
      val half = ClockTimes.exercise(Time(3, 30, half = true))
      val onTheHour = ClockTimes.exercise(Time(9, 0, half = false))
      assert(
        half.japanese == "3時半",
        half.expected == "さんじはん",
        onTheHour.japanese == "9時",
        onTheHour.expected == "くじ"
      )
    }
    test("times drawn all different") {
      val times = ClockTimes.drawn(5, Random(1))
      assert(
        times.distinct.size == 5,
        times.forall(time => time.hour >= 1 && time.hour <= 12)
      )
    }
  }
}
