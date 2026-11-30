package com.nsr.evdashboard.data.ble

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe

/**
 * Unit tests for the buffer overflow rule of [FrameAssembler].
 *
 * Requirement 24.3: if the buffer exceeds 512 bytes without forming a complete frame,
 * the assembler clears the buffer and increments the corrupt packet counter. The next
 * frame must still be read correctly.
 */
class FrameAssemblerTest : FunSpec({

    val limit = FrameAssembler.MAX_BUFFER_BYTES
    val validFrame = """{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}"""

    fun FrameAssembler.feed(text: String): List<String> = append(text.encodeToByteArray())

    test("unterminated object larger than 512 bytes clears the buffer and counts one corrupt packet") {
        val assembler = FrameAssembler()

        val frames = assembler.feed("{\"spd\":" + "9".repeat(600))

        frames.shouldBeEmpty()
        assembler.corruptPacketCount shouldBe 1
    }

    test("next frame is read after an overflow") {
        val assembler = FrameAssembler()
        assembler.feed("{" + "x".repeat(600))

        assembler.feed(validFrame) shouldContainExactly listOf(validFrame)
        assembler.corruptPacketCount shouldBe 1
    }

    test("overflow built from several fragments is detected and the next frame is read") {
        val assembler = FrameAssembler()
        assembler.feed("{\"rpm\":").shouldBeEmpty()

        // 7 + 5 * 100 = 507 bytes: still within the limit.
        repeat(5) { assembler.feed("1".repeat(100)).shouldBeEmpty() }
        assembler.corruptPacketCount shouldBe 0

        // 607 bytes: exceeds the limit.
        assembler.feed("1".repeat(100)).shouldBeEmpty()
        assembler.corruptPacketCount shouldBe 1

        // The tail of the discarded object does not leak into the next frame.
        assembler.feed("1}").shouldBeEmpty()
        assembler.feed(validFrame) shouldContainExactly listOf(validFrame)
        assembler.corruptPacketCount shouldBe 1
    }

    test("buffer of exactly 512 bytes is kept and the 513th byte triggers the overflow") {
        val assembler = FrameAssembler()

        assembler.feed("{" + "x".repeat(limit - 1)).shouldBeEmpty()
        assembler.corruptPacketCount shouldBe 0

        assembler.feed("x").shouldBeEmpty()
        assembler.corruptPacketCount shouldBe 1

        assembler.feed(validFrame) shouldContainExactly listOf(validFrame)
    }

    test("a frame closed within the limit is emitted without counting a corrupt packet") {
        val assembler = FrameAssembler()
        val longFrame = "{" + "x".repeat(limit - 2) + "}" // exactly 512 bytes

        assembler.feed(longFrame.dropLast(1)).shouldBeEmpty()
        assembler.feed("}") shouldContainExactly listOf(longFrame)
        assembler.corruptPacketCount shouldBe 0
    }

    test("overflow inside a string resets string state so the next frame parses correctly") {
        val assembler = FrameAssembler()

        // Open string containing many '}' bytes, which must be ignored as structure.
        assembler.feed("{\"s\":\"" + "}".repeat(600)).shouldBeEmpty()
        assembler.corruptPacketCount shouldBe 1

        assembler.feed(validFrame) shouldContainExactly listOf(validFrame)
        assembler.corruptPacketCount shouldBe 1
    }

    test("complete frames before an overflowing tail are still returned") {
        val assembler = FrameAssembler()

        val frames = assembler.feed(validFrame + "{" + "x".repeat(600))

        frames shouldContainExactly listOf(validFrame)
        assembler.corruptPacketCount shouldBe 1
        assembler.feed(validFrame) shouldContainExactly listOf(validFrame)
    }

    test("each overflow increments the counter once") {
        val assembler = FrameAssembler()

        repeat(3) { assembler.feed("{" + "x".repeat(600)) }

        assembler.corruptPacketCount shouldBe 3
        assembler.feed(validFrame) shouldContainExactly listOf(validFrame)
    }

    test("garbage without any opening brace is discarded and not counted as corrupt") {
        val assembler = FrameAssembler()

        assembler.feed("z".repeat(600)).shouldBeEmpty()

        assembler.corruptPacketCount shouldBe 0
        assembler.feed(validFrame) shouldContainExactly listOf(validFrame)
    }
})
