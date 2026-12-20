package hanamaru.backend.reference

/** Numbers read with what they count. The analyser reads a number and its
  * counter each on its own (いち ほん, よん じ, なな がつ), figures one by one (10 as
  * いちれい), and takes some for a name (五本, a place): they are read here as they
  * are said (いっぽん, よじ, しちがつ), by the last figure of the number and by the
  * counter.
  */
object CountedNumbers {

  /** The tokens of a sentence, its numbers and their counters read as they are
    * said together, and marked as such (`counted`); what is not known here is
    * left as the analyser reads it.
    */
  def readIn(tokens: List[Token]): List[Token] =
    read(None, joined(tokens.flatMap(unnamed)))

  /** The tokens, each number and its counter that make together one of these
    * words (三つ, 二日) as one token: words to learn, split by the analyser.
    */
  def wholeIn(tokens: List[Token], words: Set[String]): List[Token] =
    tokens match {
      case counted :: counter :: rest
          if counted.counted && counter.counted &&
            words(counted.surface + counter.surface) =>
        val word = counted.surface + counter.surface
        Token(
          word,
          word,
          counted.reading + counter.reading,
          List("名詞", "普通名詞"),
          counted = true
        ) :: wholeIn(rest, words)
      case token :: rest => token :: wholeIn(rest, words)
      case Nil           => Nil
    }

  /** How a number is said with a counter, each its part: いっ and ぽん for 1 and 本;
    * none for a counter not known here.
    */
  def said(number: Int, counter: String): Option[(String, String)] =
    if (number <= 0) None
    else
      counter match {
        case "つ" =>
          things.lift(number - 1).map(_ -> "つ")
        case "日" =>
          days
            .get(number)
            .map(_ -> "か")
            .orElse(Some(lastFigure(number, dayFigures) -> "にち"))
        case _ =>
          lastFigures
            .get(counter)
            .map((figures, reading) => lastFigure(number, figures) -> reading)
            .orElse(sounds.get(counter).map(_.after(plain(number))))
      }

  /** A number said alone: じゅう, さんびゃく, いちまん. */
  def plain(number: Int): String = {
    val (tenThousands, rest) = (number / 10000, number % 10000)
    // 10 000 000 is いっせんまん, 1 000 only せん
    val before =
      if (tenThousands == 0) ""
      else if (tenThousands / 1000 == 1) s"いっ${plain(tenThousands)}まん"
      else s"${plain(tenThousands)}まん"
    before + List(
      thousands(rest / 1000),
      hundreds(rest / 100 % 10),
      rest / 10 % 10 match {
        case 0    => ""
        case 1    => "じゅう"
        case tens => figures(tens) + "じゅう"
      },
      figures(rest % 10)
    ).mkString
  }

  private val figures =
    Vector("", "いち", "に", "さん", "よん", "ご", "ろく", "なな", "はち", "きゅう")

  private def hundreds(figure: Int) = figure match {
    case 0     => ""
    case 1     => "ひゃく"
    case 3     => "さんびゃく"
    case 6     => "ろっぴゃく"
    case 8     => "はっぴゃく"
    case other => figures(other) + "ひゃく"
  }

  private def thousands(figure: Int) = figure match {
    case 0     => ""
    case 1     => "せん"
    case 3     => "さんぜん"
    case 8     => "はっせん"
    case other => figures(other) + "せん"
  }

  private val things =
    Vector("ひと", "ふた", "みっ", "よっ", "いつ", "むっ", "なな", "やっ", "ここの")

  // the days of the month said with か; the first, ついたち, depends on what is
  // before it (its duration is いちにち)
  private val days = Map(
    2 -> "ふつ",
    3 -> "みっ",
    4 -> "よっ",
    5 -> "いつ",
    6 -> "むい",
    7 -> "なの",
    8 -> "よう",
    9 -> "ここの",
    10 -> "とお",
    14 -> "じゅうよっ",
    20 -> "はつ",
    24 -> "にじゅうよっ"
  )

  private val dayFigures = Map(7 -> "しち", 9 -> "く")

  // the counters that keep their sound and change the number's last figure
  private val lastFigures: Map[String, (Map[Int, String], String)] = {
    val hours = Map(4 -> "よ", 7 -> "しち", 9 -> "く")
    Map(
      "人" -> (Map(4 -> "よ", 7 -> "しち"), "にん"),
      "時" -> (hours, "じ"),
      "時間" -> (hours, "じかん"),
      "月" -> (Map(4 -> "し", 7 -> "しち", 9 -> "く"), "がつ"),
      "年" -> (Map(4 -> "よ"), "ねん")
    )
  }

  private def lastFigure(number: Int, changed: Map[Int, String]): String =
    changed
      .get(number % 10)
      .fold(plain(number))(figure =>
        (if (number < 10) "" else plain(number - number % 10)) + figure
      )

  // A counter whose sound meets the number's: the ends of a number cut short
  // before it (いち as いっ), its reading after one cut short, after ん (さん, せん,
  // まん, なん; よん aside, unless `afterFour`), and otherwise.
  final private case class Sound(
      cut: Set[String],
      afterCut: String,
      afterN: String,
      otherwise: String,
      afterFour: Boolean = false
  ) {
    def after(number: String): (String, String) =
      cut.find(number.endsWith) match {
        case Some(_)                       => cutShort(number) -> afterCut
        case None if number.endsWith("よん") =>
          number -> (if (afterFour) afterN else otherwise)
        case None if number.endsWith("ん") => number -> afterN
        case None                         => number -> otherwise
      }

    private def cutShort(number: String): String = number.dropRight(1) + "っ"
  }

  private val sounds: Map[String, Sound] = {
    val beforeH = Set("いち", "ろく", "はち", "じゅう", "ひゃく", "びゃく", "ぴゃく")
    val beforeS = Set("いち", "はち", "じゅう")
    def unchanged(reading: String) =
      Sound(Set.empty, reading, reading, reading)
    def beforeK(reading: String) = Sound(beforeH, reading, reading, reading)
    def s(reading: String) = Sound(beforeS, reading, reading, reading)
    Map(
      "本" -> Sound(beforeH, "ぽん", "ぼん", "ほん"),
      "匹" -> Sound(beforeH, "ぴき", "びき", "ひき"),
      "杯" -> Sound(beforeH, "ぱい", "ばい", "はい"),
      "分" -> Sound(beforeH, "ぷん", "ぷん", "ふん", afterFour = true),
      "個" -> beforeK("こ"),
      "回" -> beforeK("かい"),
      "階" -> Sound(beforeH, "かい", "がい", "かい"),
      "か月" -> beforeK("かげつ"),
      "ヶ月" -> beforeK("かげつ"),
      "冊" -> s("さつ"),
      "歳" -> s("さい"),
      "週間" -> s("しゅうかん"),
      "枚" -> unchanged("まい"),
      "台" -> unchanged("だい"),
      "番" -> unchanged("ばん"),
      "度" -> unchanged("ど"),
      "円" -> unchanged("えん")
    )
  }

  private val number = List("名詞", "数詞")

  private val counters =
    (sounds.keySet ++ lastFigures.keySet ++ Set("つ", "日")).toList
      .sortBy(-_.length)

  private def isNumber(token: Token) = token.partOfSpeech.take(2) == number

  // 三百, 五本, 何本 taken for names, as a number and its counter
  private def unnamed(token: Token): List[Token] =
    if (!token.partOfSpeech.lift(1).contains("固有名詞")) List(token)
    else if (token.surface.length > 1 && value(token.surface).nonEmpty)
      List(numbered(token.surface))
    else split(token).getOrElse(List(token))

  // a number (or 何) and its counter, when one word is made of them
  private def split(token: Token): Option[List[Token]] =
    counters
      .find(token.surface.endsWith)
      .map(counter => token.surface.dropRight(counter.length) -> counter)
      .filter((counted, _) => counted == "何" || value(counted).nonEmpty)
      .map((counted, counter) =>
        List(
          numbered(counted),
          Token(counter, counter, counter, List("接尾辞", "名詞的", "助数詞"))
        )
      )

  // 二 and 十, left apart by a name split or 十分 (enough) after 二, as one number
  private def joined(tokens: List[Token]): List[Token] = tokens match {
    case tens :: enough :: rest
        if isNumber(tens) && enough.surface == "十分" &&
          value(tens.surface + "十").nonEmpty =>
      joined(
        numbered(tens.surface + "十") :: minutes :: rest
      )
    case first :: second :: rest
        if isNumber(first) && isNumber(second) &&
          value(first.surface + second.surface).nonEmpty =>
      joined(numbered(first.surface + second.surface) :: rest)
    // 十 and 一回, for 十一回
    case first :: second :: rest
        if isNumber(first) && !isNumber(second) &&
          second.surface.length > 1 && split(second).nonEmpty =>
      joined(first :: split(second).toList.flatten ++ rest)
    case hour :: enough :: rest
        if hour.surface == "時" && enough.surface == "十分" =>
      hour :: numbered("十") :: minutes :: joined(rest)
    // 一昨日 and 一昨年, split by the analyser
    case before :: last :: rest
        if before.surface == "一昨" && Set("日", "年")(last.surface) =>
      val word = before.surface + last.surface
      Token(
        word,
        word,
        if (last.surface == "日") "おととい" else "おととし",
        List("名詞", "普通名詞", "副詞可能")
      ) :: joined(rest)
    case token :: rest => token :: joined(rest)
    case Nil           => Nil
  }

  private def numbered(surface: String) =
    Token(surface, surface, surface, number)

  private val minutes =
    Token("分", "分", "ふん", List("名詞", "普通名詞", "助数詞可能"))

  private def read(before: Option[Token], tokens: List[Token]): List[Token] =
    tokens match {
      // the first of a month, else a day's length: one word either way
      // (a day's length has no beginning: 一日から is from the first)
      case one :: day :: rest
          if isNumber(one) && day.surface == "日" &&
            value(one.surface).contains(1) =>
        val first = Token(
          one.surface + day.surface,
          "一日",
          if (
            before.exists(_.surface == "月") ||
            rest.headOption.exists(after => Set("から", "まで")(after.surface))
          ) "ついたち"
          else "いちにち",
          List("名詞", "普通名詞", "副詞可能"),
          counted = true
        )
        first :: read(Some(first), rest)
      case what :: counter :: rest
          if what.surface == "何" && sounds.contains(counter.surface) =>
        val (asked, counting) = sounds(counter.surface).after("なん")
        what.copy(reading = asked, partOfSpeech = number, counted = true) ::
          counter.copy(reading = counting, counted = true) ::
          read(Some(counter), rest)
      case token :: rest if isNumber(token) =>
        val withCounter = for {
          number <- value(token.surface)
          counter <- rest.headOption
          (counted, counting) <- said(number, counter.surface)
        } yield token.copy(reading = counted, counted = true) ::
          counter.copy(reading = counting, counted = true) ::
          read(Some(counter), rest.tail)
        withCounter.getOrElse(alone(token) :: read(Some(token), rest))
      case token :: rest => whole(token) :: read(Some(token), rest)
      case Nil           => Nil
    }

  // a number with nothing counted known here: one figure in kanji is left as
  // the analyser reads it
  private def alone(token: Token): Token =
    value(token.surface)
      .filter(number => number > 10 || token.surface.forall(_.isDigit))
      .filter(_ > 0)
      .fold(token)(number =>
        token.copy(reading = plain(number), counted = true)
      )

  // one word to the analyser, which reads them いちかい and なにぶん
  private def whole(token: Token): Token =
    Map("一回" -> "いっかい", "何分" -> "なんぷん")
      .get(token.surface)
      .fold(token)(reading => token.copy(reading = reading, counted = true))

  // the number written, in figures or in kanji (below 100 000 000); none when
  // it is not one (〇, 数, ひと)
  private def value(written: String): Option[Int] =
    if (written.isEmpty) None
    else if (written.forall(_.isDigit))
      Option.when(written.length <= 8)(
        written.foldLeft(0)((sum, digit) => sum * 10 + digit.asDigit)
      )
    else
      written.split("万", -1).toList match {
        case List(small)        => belowTenThousand(small)
        case List(large, small) =>
          for {
            tenThousands <- belowTenThousand(large).filter(_ > 0)
            rest <- if (small.isEmpty) Some(0) else belowTenThousand(small)
          } yield tenThousands * 10000 + rest
        case _ => None
      }

  private def belowTenThousand(written: String): Option[Int] =
    if (written.isEmpty) None
    else {
      val units = Map('千' -> 1000, '百' -> 100, '十' -> 10)
      // what is summed, the figure waiting for its unit, the last unit seen
      written
        .foldLeft(Option((0, 0, 10000))) {
          case (Some((sum, 0, last)), character)
              if "一二三四五六七八九".contains(character) =>
            Some((sum, "一二三四五六七八九".indexOf(character) + 1, last))
          case (Some((sum, figure, last)), character)
              if units.get(character).exists(_ < last) =>
            Some((sum + figure.max(1) * units(character), 0, units(character)))
          case _ => None
        }
        .map((sum, figure, _) => sum + figure)
    }
}
