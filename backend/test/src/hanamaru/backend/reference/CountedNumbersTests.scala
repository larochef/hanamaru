package hanamaru.backend.reference

import utest.*

object CountedNumbersTests extends TestSuite {
  private def number(surface: String) =
    Token(surface, surface, "?", List("名詞", "数詞"))

  private def counter(surface: String) =
    Token(surface, surface, "?", List("接尾辞", "名詞的", "助数詞"))

  private def read(tokens: Token*) =
    CountedNumbers.readIn(tokens.toList).map(_.reading).mkString(" ")

  private def said(counter: String, numbers: Int*) =
    numbers.toList
      .flatMap(CountedNumbers.said(_, counter))
      .map(_ + _)
      .mkString(" ")

  val tests: Tests = Tests {
    test("a number alone") {
      assert(
        CountedNumbers.plain(10) == "じゅう",
        CountedNumbers.plain(300) == "さんびゃく",
        CountedNumbers.plain(3800) == "さんぜんはっぴゃく",
        CountedNumbers.plain(12000) == "いちまんにせん",
        CountedNumbers.plain(10000000) == "いっせんまん",
        CountedNumbers.plain(2026) == "にせんにじゅうろく"
      )
    }
    test("the counters that change their sound, from 1 to 10") {
      val toTen = 1 to 10
      assert(
        said("本", toTen*) ==
          "いっぽん にほん さんぼん よんほん ごほん ろっぽん ななほん はっぽん きゅうほん じゅっぽん",
        said("匹", toTen*) ==
          "いっぴき にひき さんびき よんひき ごひき ろっぴき ななひき はっぴき きゅうひき じゅっぴき",
        said("杯", toTen*) ==
          "いっぱい にはい さんばい よんはい ごはい ろっぱい ななはい はっぱい きゅうはい じゅっぱい",
        said("冊", toTen*) ==
          "いっさつ にさつ さんさつ よんさつ ごさつ ろくさつ ななさつ はっさつ きゅうさつ じゅっさつ",
        said("個", 1, 3, 6, 8, 10, 100) == "いっこ さんこ ろっこ はっこ じゅっこ ひゃっこ",
        said("階", 1, 3, 4) == "いっかい さんがい よんかい",
        said("分", 3, 4, 5) == "さんぷん よんぷん ごふん"
      )
    }
    test("the numbers said apart with some counters") {
      assert(
        said("人", 4, 7, 14) == "よにん しちにん じゅうよにん",
        said("時", 4, 7, 9, 24) == "よじ しちじ くじ にじゅうよじ",
        said("月", 4, 7, 9) == "しがつ しちがつ くがつ",
        said("つ", 1, 4, 8, 9) == "ひとつ よっつ やっつ ここのつ",
        said("日", 2, 4, 8, 10, 11, 14, 17, 20, 24, 29) ==
          "ふつか よっか ようか とおか じゅういちにち じゅうよっか じゅうしちにち はつか にじゅうよっか にじゅうくにち"
      )
    }
    test("a sentence's numbers read again, in kanji or in figures") {
      val month = counter("月")
      val day = counter("日")
      assert(
        read(number("三"), counter("本")) == "さん ぼん",
        read(number("10"), counter("時")) == "じゅう じ",
        read(number("１０"), counter("人")) == "じゅう にん",
        read(number("何"), counter("匹")) == "なん びき",
        // the first of a month, or a day's length
        read(number("四"), month, number("一"), day) == "し がつ ついたち",
        read(number("一"), day) == "いちにち",
        // not a number written so: left as it is
        read(number("二〇"), counter("本")) == "? ?"
      )
    }
    test("a number and its counter taken for a name, or apart from it") {
      val place = Token("五本", "五本", "ごほん", List("名詞", "固有名詞", "地名"))
      val ten = Token("十人", "十人", "じゅうにん", List("名詞", "固有名詞", "地名"))
      val enough = Token("十分", "十分", "じゅうぶん", List("副詞"))
      val chiba = Token("千葉", "千葉", "ちば", List("名詞", "固有名詞", "地名"))
      assert(
        read(place) == "ご ほん",
        read(number("二"), ten) == "にじゅう にん",
        read(number("二"), enough) == "にじゅっ ぷん",
        read(number("三"), counter("時"), enough) == "さん じ じゅっ ぷん",
        read(enough) == "じゅうぶん",
        read(chiba) == "ちば"
      )
    }
    test("a word to learn made of both, whole only when it is asked") {
      val three =
        CountedNumbers.readIn(List(number("三"), counter("つ")))
      assert(
        CountedNumbers.wholeIn(three, Set("三つ")).map(_.reading) ==
          List("みっつ"),
        CountedNumbers.wholeIn(three, Set("二つ")) == three
      )
    }
  }
}
