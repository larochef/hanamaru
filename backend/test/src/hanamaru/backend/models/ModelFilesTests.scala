package hanamaru.backend.models

import hanamaru.backend.reference.Download

import java.net.{InetSocketAddress, URI}
import java.net.http.HttpClient
import java.nio.file.{Files, Path}
import java.time.Duration
import scala.collection.mutable.ListBuffer

import com.sun.net.httpserver.HttpServer
import utest.*

object ModelFilesTests extends TestSuite {
  private val weights = Array.tabulate(3000000)(at => (at % 251).toByte)

  // Hugging Face with one file, MTP/head.gguf of a/b, listed with `sha256`; the
  // ranges asked are kept, and the first answer is cut after `cutAfter` bytes
  final private class Hub(sha256: String, cutAfter: Option[Int] = None) {
    val ranges: ListBuffer[String] = ListBuffer.empty
    private val server =
      HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val uri: URI =
      URI.create(s"http://127.0.0.1:${server.getAddress.getPort}")

    server.createContext(
      "/api/models/a/b/revision/main",
      exchange => {
        val revision = """{"id": "a/b", "sha": "c0331t"}""".getBytes
        exchange.sendResponseHeaders(200, revision.length.toLong)
        exchange.getResponseBody.write(revision)
        exchange.close()
      }
    )
    server.createContext(
      "/api/models/a/b/tree/c0331t/MTP",
      exchange => {
        val listed =
          s"""[{"type": "directory", "oid": "0", "size": 0, "path": "MTP/other"},
              {"type": "file", "oid": "1", "size": ${weights.length},
               "lfs": {"oid": "$sha256", "size": ${weights.length}},
               "path": "MTP/head.gguf"}]""".getBytes
        exchange.sendResponseHeaders(200, listed.length.toLong)
        exchange.getResponseBody.write(listed)
        exchange.close()
      }
    )
    server.createContext(
      "/a/b/resolve/c0331t/MTP/head.gguf",
      exchange => {
        val range = exchange.getRequestHeaders.getFirst("Range")
        ranges += range
        val rest = weights.drop(
          range.stripPrefix("bytes=").stripSuffix("-").toInt
        )
        exchange.sendResponseHeaders(206, rest.length.toLong)
        val cut = cutAfter.filter(_ => ranges.size == 1)
        exchange.getResponseBody.write(cut.fold(rest)(rest.take))
        exchange.close()
      }
    )
    server.start()

    def stop(): Unit = server.stop(0)
  }

  private def files(cache: Path, hub: URI) =
    ModelFiles(
      HuggingFaceCache(cache),
      HttpClient.newHttpClient(),
      hub,
      Duration.ofMillis(10)
    )

  private def folder() = Files.createTempDirectory("hanamaru-models")

  val tests: Tests = Tests {
    test("a file fetched whole, then found here") {
      val hub = Hub(sha256Of(weights))
      val here = folder()
      val models = files(here, hub.uri)
      val told = ListBuffer.empty[Int]
      val fetched = models.fetched("a/b", "MTP/head.gguf", told += _)
      val again = models.fetched("a/b", "MTP/head.gguf", told += _)
      hub.stop()
      assert(
        fetched == Right(
          here.resolve("models--a--b/snapshots/c0331t/MTP/head.gguf")
        ),
        // as Hugging Face's tools keep it: a link to its content
        Files.readSymbolicLink(fetched.toOption.get) ==
          Path.of(s"../../../blobs/${sha256Of(weights)}"),
        Files.readString(here.resolve("models--a--b/refs/main")) == "c0331t",
        fetched.exists(file => Files.readAllBytes(file).sameElements(weights)),
        again == fetched,
        hub.ranges.toList == List("bytes=0-"),
        told.lastOption.contains(100)
      )
    }
    test("a connection lost: gone on with where it stopped") {
      val hub = Hub(sha256Of(weights), cutAfter = Some(2000000))
      val fetched =
        files(folder(), hub.uri)
          .fetched("a/b", "MTP/head.gguf", _ => ())
      hub.stop()
      assert(
        fetched.exists(file => Files.readAllBytes(file).sameElements(weights)),
        hub.ranges.size == 2,
        hub.ranges.last != "bytes=0-"
      )
    }
    test("not what was published, or no such file: nothing kept") {
      val hub = Hub("0" * 64)
      val here = folder()
      val models = files(here, hub.uri)
      val other = models.fetched("a/b", "MTP/head.gguf", _ => ())
      val none = models.fetched("a/b", "MTP/none.gguf", _ => ())
      hub.stop()
      assert(
        other.isLeft,
        none.isLeft,
        models.file("a/b", "MTP/head.gguf").isEmpty,
        Files.list(here.resolve("models--a--b/blobs")).count() == 0
      )
    }
    test("one another application fetched: read, not fetched") {
      val shared = folder()
      val snapshot = Files.createDirectories(
        shared.resolve("models--a--b/snapshots/abc/MTP")
      )
      val there = Files.write(snapshot.resolve("head.gguf"), weights)
      val found = files(shared, URI.create("http://127.0.0.1:1"))
        .fetched("a/b", "MTP/head.gguf", _ => ())
      assert(found == Right(there))
    }
  }

  private def sha256Of(bytes: Array[Byte]): String = {
    val file = Files.createTempFile("hanamaru-weights", "")
    Files.write(file, bytes)
    Download.sha256Of(file)
  }
}
