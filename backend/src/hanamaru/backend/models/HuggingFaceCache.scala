package hanamaru.backend.models

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.util.Using

/** The Hugging Face cache of this machine, shared by its applications, where
  * models are kept once for all of them: `HF_HUB_CACHE`, else `HF_HOME/hub`,
  * else `~/.cache/huggingface/hub`.
  */
final class HuggingFaceCache(root: Path) {

  /** A file of a repository, from the snapshot its `main` reference names, or
    * else from any snapshot that has it.
    */
  def file(repository: String, name: String): Option[Path] = {
    val folder = folderOf(repository)
    val snapshots = folder.resolve("snapshots")
    val main = Option(folder.resolve("refs/main"))
      .filter(Files.isRegularFile(_))
      .map(Files.readString(_).trim)
      .map(snapshots.resolve)
    val others =
      if (Files.isDirectory(snapshots)) {
        Using.resource(Files.list(snapshots))(
          _.iterator().asScala.toList.sorted
        )
      } else {
        Nil
      }
    (main.toList ++ others).map(_.resolve(name)).find(Files.exists(_))
  }

  /** Where a file's content is kept, named by its SHA-256; while it is being
    * fetched, as Hugging Face's own tools name it, beside.
    */
  def content(repository: String, sha256: String): Path =
    folderOf(repository).resolve("blobs").resolve(sha256)

  def incomplete(repository: String, sha256: String): Path =
    folderOf(repository).resolve("blobs").resolve(s"$sha256.incomplete")

  /** A file of a repository's commit, its content here, put where the tools
    * that share the cache look for it: a link to its content. The commit is
    * `main`'s when none is named yet; one named is left, its files being those
    * the others know.
    */
  def placed(
      repository: String,
      commit: String,
      name: String,
      sha256: String
  ): Path = {
    val folder = folderOf(repository)
    val file = folder.resolve("snapshots").resolve(commit).resolve(name)
    Files.createDirectories(file.getParent)
    // a link whose content is gone is replaced
    Files.deleteIfExists(file)
    Files.createSymbolicLink(
      file,
      file.getParent.relativize(content(repository, sha256))
    )
    val main = folder.resolve("refs/main")
    if (!Files.exists(main)) {
      Files.createDirectories(main.getParent)
      Files.writeString(main, commit)
    }
    file
  }

  private def folderOf(repository: String): Path =
    root.resolve("models--" + repository.replace("/", "--"))
}

object HuggingFaceCache {

  def rootOf(environment: Map[String, String], home: Path): Path =
    environment
      .get("HF_HUB_CACHE")
      .map(Path.of(_))
      .orElse(environment.get("HF_HOME").map(Path.of(_).resolve("hub")))
      .getOrElse(home.resolve(".cache/huggingface/hub"))
}
