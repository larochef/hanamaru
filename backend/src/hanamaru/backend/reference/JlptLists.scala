package hanamaru.backend.reference

import java.net.URI
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The JLPT vocabulary lists, N5 (the first words) to N1: Jonathan Waller's
  * lists (tanos.co.uk, CC BY), each word tied to its JMdict entry by
  * yomitan-jlpt-vocab (github.com/stephenmk/yomitan-jlpt-vocab, CC BY-SA 4.0).
  * There are no official lists since 2010; these are the learners' reference.
  * Pinned to one commit, each file checked by its SHA-256.
  */
object JlptLists {
  val commit = "b062d4e38c4bdd0950ae1d4ec55f04b176182e03"

  /** Each level, from N5 to N1, with its file's SHA-256. */
  val levels: List[(Int, String)] = List(
    5 -> "07dc6f197b51cc076c65c3c9f23218d10c2b67f76545f5c1c4d9e3750495533a",
    4 -> "a14dcc7fdc02259b22331a486c6ff66df74c16472c8aeb5a0ebe7e5fa8ee8eb4",
    3 -> "bd4d68c59cfee861351e1bdf9d99818e434392201eabbed4d3657225fe53a3ac",
    2 -> "42a4413326e857d701dc9659b2711637ab612304a339fe0d09f4f0f042d3a214",
    1 -> "7a58f0584e9ec2b0299ccb9b109f3bd03e08b90d129a714307c0a1cb72f07b32"
  )

  def uri(level: Int): URI = URI.create(
    s"https://raw.githubusercontent.com/stephenmk/yomitan-jlpt-vocab/$commit/original_data/n$level.csv"
  )

  def fileIn(directory: Path, level: Int): Path =
    directory.resolve(s"jlpt-n$level.csv")

  /** A word of a list: the JMdict entry it is tied to, its kana, how it is
    * written (empty in kana), and its definition in English.
    */
  final case class Listed(
      entry: Long,
      kana: String,
      written: String,
      definition: String
  )

  /** The words of a list, in its order; a word with no entry is left out. */
  def entries(file: Path): List[Listed] =
    Files
      .readAllLines(file)
      .asScala
      .toList
      .drop(1)
      .map(fields)
      .flatMap {
        case entry :: kana :: written :: definition :: _ =>
          entry.trim.toLongOption.map(
            Listed(_, kana.trim, written.trim, definition.trim)
          )
        case _ => None
      }

  /** What choosing a listed word's entry looks at: its English glosses, whether
    * it is first an interjection or a particle, whether it is usually written
    * in kana.
    */
  final case class Seen(
      glosses: List[String],
      exclamation: Boolean,
      usuallyKana: Boolean
  )

  /** The entry a word of a list is: the one it is tied to, unless none of its
    * English glosses is the list's definition while one other entry written the
    * same (`others`, common ones) has it, and either the one tied to is an
    * interjection or a particle, or the word is listed in kana and the other is
    * usually written so. Some kana words are tied to an interjection: これ to «
    * hey », もし to « excuse me! »; and ボタン to the tree peony. The list's
    * definition is not always right either: どうか is « copper coin », kept «
    * please ».
    */
  def chosen(
      listed: Listed,
      seen: Long => Option[Seen],
      others: List[Long]
  ): Long = {
    def said(text: String) =
      text.toLowerCase
        .replaceAll("\\([^)]*\\)", "")
        .replace("…", "")
        .replace("...", "")
        .trim
        .stripSuffix(".")
        .stripSuffix("!")
        .stripSuffix("?")
        .trim
    val meant =
      listed.definition.split("[,;/]").map(said).filter(_.nonEmpty).toSet
    def fits(entry: Long) =
      seen(entry).exists(_.glosses.map(said).exists(meant))
    val tied = seen(listed.entry)
    def better(other: Long) =
      fits(other) && (tied.exists(_.exclamation) ||
        (listed.written.isEmpty && seen(other).exists(_.usuallyKana)))
    if (fits(listed.entry)) listed.entry
    else
      others.filter(_ != listed.entry).filter(better) match {
        case List(only) => only
        case _          => listed.entry
      }
  }

  // a line of comma-separated fields, a field possibly in double quotes
  private def fields(line: String): List[String] = {
    val found = List.newBuilder[String]
    val field = StringBuilder()
    var quoted = false
    var index = 0
    while (index < line.length) {
      val character = line(index)
      if (quoted && character == '"' && line.lift(index + 1).contains('"')) {
        field += '"'
        index += 1
      } else if (character == '"') {
        quoted = !quoted
      } else if (character == ',' && !quoted) {
        found += field.result()
        field.clear()
      } else {
        field += character
      }
      index += 1
    }
    found += field.result()
    found.result()
  }
}
