package hanamaru.backend.models

import hanamaru.shared.ModelState

import hanamaru.backend.reference.Download

import java.net.URI
import java.net.http.HttpClient
import java.nio.file.{Files, Path}

import utest.*

object LlamaServerTests extends TestSuite {

  // a Hugging Face cache holding one file of one repository
  private def cacheWith(repository: String, name: String): Path = {
    val root = Files.createTempDirectory("hanamaru-hf")
    val folder = root.resolve("models--" + repository.replace("/", "--"))
    Files.createDirectories(folder.resolve("refs"))
    Files.writeString(folder.resolve("refs/main"), "abc123\n")
    val snapshot = Files.createDirectories(folder.resolve("snapshots/abc123"))
    Files.writeString(snapshot.resolve(name), "weights")
    root
  }

  // llama.cpp's builds listed nowhere reachable: none is ever fetched
  private def server(
      settings: Map[String, String],
      cache: Path,
      runtimes: Path = Files.createTempDirectory("hanamaru-runtimes")
  ) = {
    val http = HttpClient.newHttpClient()
    LlamaServer(
      LocalSettings(settings),
      Path.of("/settings/hanamaru.properties"),
      HuggingFaceCache(cache),
      LlamaBuilds(
        runtimes,
        http,
        Download(http),
        URI.create("http://127.0.0.1:1/releases")
      ),
      Files.createTempDirectory("hanamaru-logs"),
      http
    )
  }

  val tests: Tests = Tests {
    test("the cache: a repository's file, from the snapshot `main` names") {
      val root = cacheWith("someone/model-GGUF", "model.gguf")
      val cache = HuggingFaceCache(root)
      assert(
        cache.file("someone/model-GGUF", "model.gguf").exists(Files.exists(_))
      )
      assert(cache.file("someone/model-GGUF", "other.gguf").isEmpty)
      assert(cache.file("nobody/model", "model.gguf").isEmpty)
    }
    test("the cache's place, from the environment") {
      val home = Path.of("/home/learner")
      assert(
        HuggingFaceCache.rootOf(Map.empty, home) == home.resolve(
          ".cache/huggingface/hub"
        )
      )
      assert(
        HuggingFaceCache.rootOf(Map("HF_HOME" -> "/hf"), home) == Path.of(
          "/hf/hub"
        )
      )
      assert(
        HuggingFaceCache.rootOf(
          Map("HF_HOME" -> "/hf", "HF_HUB_CACHE" -> "/hub"),
          home
        ) ==
          Path.of("/hub")
      )
    }
    test("local settings: a properties file, none when it is missing") {
      val file = Files.createTempFile("hanamaru", ".properties")
      Files.writeString(
        file,
        "# this machine\nllama.server = /opt/llama/llama-server\nmodel.context=\n"
      )
      val settings = LocalSettings.read(file)
      assert(
        settings
          .get(LocalSettings.llamaServer)
          .contains("/opt/llama/llama-server")
      )
      assert(settings.get(LocalSettings.modelContext).isEmpty)
      assert(
        LocalSettings
          .read(file.resolveSibling("missing.properties"))
          .values
          .isEmpty
      )
    }
    test("no server set, and no build can be fetched: why the tutor is off") {
      val tutor = server(
        Map("model.repository" -> "a/b", "model.file" -> "c.gguf"),
        cacheWith("a/b", "c.gguf")
      )
      tutor.run()
      assert(tutor.state.isInstanceOf[ModelState.Failed])
    }
    test("without the model, no build is fetched") {
      val runtimes = Files.createTempDirectory("hanamaru-runtimes")
      val tutor = server(
        Map("model.repository" -> "a/b", "model.file" -> "missing.gguf"),
        cacheWith("a/b", "c.gguf"),
        runtimes
      )
      tutor.run()
      assert(
        tutor.state == ModelState.ModelMissing("a/b/missing.gguf"),
        Files.list(runtimes).count() == 0
      )
    }
    test("the MTP head given to the server when there is one") {
      val command = LlamaServer.command(
        Path.of("/llama/llama-server"),
        Path.of("/hf/model.gguf"),
        Some(Path.of("/hf/MTP/head.gguf")),
        4000,
        16384,
        "tutor"
      )
      assert(
        command.containsSlice(List("--model-draft", "/hf/MTP/head.gguf")),
        command.containsSlice(List("--spec-type", "draft-mtp")),
        command.containsSlice(List("--spec-draft-n-max", "1")),
        !LlamaServer
          .command(
            Path.of("/llama/llama-server"),
            Path.of("/hf/model.gguf"),
            None,
            4000,
            16384,
            "tutor"
          )
          .exists(_.startsWith("--spec"))
      )
    }
    test("the model not in the cache") {
      val executable = Files.createTempFile("llama-server", "")
      executable.toFile.setExecutable(true)
      val tutor = server(
        Map(
          "llama.server" -> executable.toString,
          "model.repository" -> "a/b",
          "model.file" -> "missing.gguf"
        ),
        cacheWith("a/b", "c.gguf")
      )
      tutor.run()
      assert(tutor.state == ModelState.ModelMissing("a/b/missing.gguf"))
    }
    test("a server path that is not an executable") {
      val tutor = server(
        Map(
          "llama.server" -> "/nowhere/llama-server",
          "model.repository" -> "a/b",
          "model.file" -> "c.gguf"
        ),
        cacheWith("a/b", "c.gguf")
      )
      tutor.run()
      assert(tutor.state.isInstanceOf[ModelState.Failed])
    }
  }
}
