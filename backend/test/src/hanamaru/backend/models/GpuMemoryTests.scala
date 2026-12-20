package hanamaru.backend.models

import utest.*

object GpuMemoryTests extends TestSuite {

  val tests: Tests = Tests {
    test("a GPU sharing the computer's memory") {
      assert(
        GpuMemory.read(
          """0.00.011.200 D ggml_vulkan: Found 1 Vulkan devices:
            |0.00.011.297 D ggml_vulkan: 0 = AMD Radeon 8060S Graphics (RADV STRIX_HALO) (radv) | uma: 1 | rebar: 1 | fp16: dot2
            |Available devices:
            |  Vulkan0: AMD Radeon 8060S Graphics (RADV STRIX_HALO) (128504 MiB, 117276 MiB free)
            |""".stripMargin
        ) == Right(Some(128504))
      )
    }
    test("a card before the processor's GPU, whatever the memory it shares") {
      assert(
        GpuMemory.read(
          """D ggml_vulkan: 0 = AMD Radeon Graphics (RADV RAPHAEL) (radv) | uma: 1 | rebar: 1
            |D ggml_vulkan: 1 = A card (its driver) | uma: 0 | rebar: 1
            |Available devices:
            |  Vulkan0: AMD Radeon Graphics (RADV RAPHAEL) (31800 MiB, 31000 MiB free)
            |  Vulkan1: A card (8192 MiB, 7400 MiB free)
            |""".stripMargin
        ) == Right(Some(8192))
      )
    }
    test("no GPU, or an answer not understood") {
      assert(
        GpuMemory.read("Available devices:\n  (none)\n") == Right(None),
        GpuMemory.read("error: unknown argument").isLeft,
        GpuMemory.read("Available devices:\n  something else\n").isLeft
      )
    }
  }
}
