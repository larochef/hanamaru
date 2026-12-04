package hanamaru.backend.models

import hanamaru.backend.reference.Download

import java.net.{InetSocketAddress, URI}
import java.net.http.HttpClient
import java.nio.file.{Files, Path}

import com.sun.net.httpserver.HttpServer
import utest.*

object LlamaBuildsTests extends TestSuite {

  // GitHub's list of releases: a version tag first, with no build; a build
  // whose archives are not uploaded yet; then `number`, its Vulkan archive
  // at `archive` with its SHA-256
  private def listed(number: Int, archive: String, sha256: String) =
    s"""[
      {"tag_name": "v1.1.1", "assets": [{"name": "nightly-tag.txt",
        "browser_download_url": "https://example.org/nightly-tag.txt",
        "digest": "sha256:00"}]},
      {"tag_name": "b${number + 1}", "assets": []},
      {"tag_name": "b$number", "assets": [
        {"name": "llama-b$number-bin-ubuntu-x64.tar.gz",
         "browser_download_url": "https://example.org/cpu.tar.gz",
         "digest": "sha256:11"},
        {"name": "llama-b$number-bin-ubuntu-vulkan-x64.tar.gz",
         "browser_download_url": "$archive", "digest": "sha256:$sha256",
         "size": 36505403}]}
    ]"""

  // a build's archive as llama.cpp packs it: one folder, its libraries
  // linked to each other
  private def archiveOf(number: Int): Path = {
    val root = Files.createTempDirectory("hanamaru-llama-src")
    val inside = Files.createDirectories(root.resolve(s"llama-b$number"))
    val server = inside.resolve("llama-server")
    Files.writeString(server, "#!/bin/sh\nexit 0\n")
    server.toFile.setExecutable(true)
    Files.writeString(inside.resolve("libllama.so.1.1.1"), "library")
    Files.createSymbolicLink(
      inside.resolve("libllama.so.1"),
      Path.of("libllama.so.1.1.1")
    )
    val archive = root.resolve("build.tar.gz")
    val tar = ProcessBuilder(
      "tar",
      "-czf",
      archive.toString,
      "-C",
      root.toString,
      s"llama-b$number"
    ).start()
    assert(tar.waitFor() == 0)
    archive
  }

  // a server of this machine answering the list at /releases and the
  // archive at /build.tar.gz
  private def serving(number: Int): (HttpServer, URI) = {
    val archive = archiveOf(number)
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val base = URI.create(s"http://127.0.0.1:${server.getAddress.getPort}")
    def answer(path: String, body: => Array[Byte]): Unit =
      server.createContext(
        path,
        exchange => {
          val bytes = body
          exchange.sendResponseHeaders(200, bytes.length.toLong)
          exchange.getResponseBody.write(bytes)
          exchange.close()
        }
      )
    answer(
      "/releases",
      listed(
        number,
        base.resolve("/build.tar.gz").toString,
        Download.sha256Of(archive)
      ).getBytes
    )
    answer("/build.tar.gz", Files.readAllBytes(archive))
    server.start()
    (server, base.resolve("/releases"))
  }

  private def builds(folder: Path, releases: URI) = {
    val http = HttpClient.newHttpClient()
    LlamaBuilds(folder, http, Download(http), releases)
  }

  val tests: Tests = Tests {
    test("the newest build listed with its Vulkan archive and its SHA-256") {
      val newest = LlamaBuilds.newest(
        listed(12977, "https://example.org/vulkan.tar.gz", "ab12")
      )
      assert(
        newest.contains(
          LlamaBuilds.Release(
            12977,
            URI.create("https://example.org/vulkan.tar.gz"),
            "ab12"
          )
        )
      )
    }
    test("the newest build fetched once, kept whole, then left as it is") {
      val (server, releases) = serving(12)
      try {
        val folder = Files.createTempDirectory("hanamaru-runtimes")
        val here = builds(folder, releases)
        val fetched = here.update()
        assert(fetched.exists(_.exists(_.number == 12)))
        val List(build) = here.installed: @unchecked
        assert(
          Files.isExecutable(build.server),
          Files.isSymbolicLink(build.server.resolveSibling("libllama.so.1")),
          Files.exists(build.server.resolveSibling("libllama.so.1"))
        )
        // nothing newer: nothing fetched
        assert(here.update() == Right(None))
        // a build that could not serve: neither used nor fetched again
        here.failed(build)
        assert(here.installed.isEmpty, here.update() == Right(None))
      } finally server.stop(0)
    }
    test("the list out of reach: why, and nothing fetched") {
      val folder = Files.createTempDirectory("hanamaru-runtimes")
      val here = builds(folder, URI.create("http://127.0.0.1:1/releases"))
      assert(here.update().isLeft, here.installed.isEmpty)
    }
  }
}
