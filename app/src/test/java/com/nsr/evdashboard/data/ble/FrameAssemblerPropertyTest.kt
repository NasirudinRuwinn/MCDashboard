package com.nsr.evdashboard.data.ble

import com.nsr.evdashboard.testutil.telemetryJson
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll

/**
 * Leading garbage characters. Everything except '{' is allowed, including the other
 * structural bytes ('}', '"', '\') and multi-byte UTF-8 characters, because the assembler
 * must drop all of them while no object is open (Requirement 24.4).
 */
private val GARBAGE_ALPHABET: List<Char> =
    "abcXYZ0129 \t\r\n}]\":,\\/#~".toList() + listOf('\u0000', '\u00E9', '\u20AC')

/**
 * Tokens of a JSON string value. Braces inside a string and escaped quotes/backslashes
 * must not affect the brace balance (Requirement 24.1). Multi-byte characters let the
 * fragmentation split a UTF-8 sequence across chunks.
 */
private val STRING_TOKENS: List<String> =
    listOf("{", "}", "\\\"", "\\\\", "a", " ", "\u00E9", "\u20AC", "\\n", "\\u007B")

/** Optional garbage of 0..16 characters (0 means no garbage). */
private fun Arb.Companion.leadingGarbage(): Arb<String> =
    Arb.list(Arb.element(GARBAGE_ALPHABET), 0..16).map { it.joinToString("") }

/**
 * Valid telemetry JSON, optionally with an extra string field containing braces, escapes
 * and multi-byte characters. The extra field is still valid JSON; the assembler must
 * return the text unchanged.
 */
private fun Arb.Companion.frameJson(): Arb<String> = arbitrary {
    val json = Arb.telemetryJson().bind()
    if (Arb.boolean().bind()) {
        val value = Arb.list(Arb.element(STRING_TOKENS), 0..40).bind().joinToString("")
        json.dropLast(1) + ",\"note\":\"" + value + "\"}"
    } else {
        json
    }
}

/** A sequence of 1..10 frames, each preceded by optional garbage. */
private fun Arb.Companion.framesWithGarbage(): Arb<List<Pair<String, String>>> =
    Arb.list(
        arbitrary { Arb.leadingGarbage().bind() to Arb.frameJson().bind() },
        1..10,
    )

/**
 * Chunk size pattern, cycled over the byte stream. Every size is in 1..512. Mixing small
 * and large ranges makes both byte-by-byte splits and multi-frame notifications common.
 */
private fun Arb.Companion.chunkSizes(): Arb<List<Int>> =
    Arb.list(Arb.choice(Arb.int(1..8), Arb.int(1..64), Arb.int(1..512)), 1..32)

/** Splits [bytes] into consecutive chunks whose sizes cycle through [sizes]. */
private fun fragment(bytes: ByteArray, sizes: List<Int>): List<ByteArray> {
    val chunks = ArrayList<ByteArray>()
    var offset = 0
    var i = 0
    while (offset < bytes.size) {
        val end = minOf(offset + sizes[i % sizes.size], bytes.size)
        chunks.add(bytes.copyOfRange(offset, end))
        offset = end
        i++
    }
    return chunks
}

/**
 * Why the 512-byte overflow (Requirement 24.3) cannot trigger in this scenario:
 * the overflow check runs after all complete frames are extracted and, at depth 0,
 * after bytes before the next '{' are dropped. Garbage never contains '{' and only
 * appears between frames, so the bytes left after any append are always a strict
 * prefix of a single frame. Every generated frame is far below 512 bytes (asserted
 * below), so the remaining buffer never exceeds the limit, whatever the chunk size.
 */
class FrameAssemblerPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 6: Frame assembler mempertahankan JSON lintas fragmentasi - For all barisan teks JSON valid yang digabung lalu dipecah menjadi fragmen berukuran sembarang antara 1 dan 512 byte, urutan frame yang dikeluarkan FrameAssembler identik dan berurutan dengan barisan JSON asli (termasuk membuang karakter non-JSON sebelum "{" dan memisahkan beberapa objek dalam satu notifikasi).
    // **Validates: Requirements 24.5, 24.1, 24.2, 24.4**
    test("Property 6: fragmented JSON sequence is reassembled identically and in order") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.framesWithGarbage(),
            Arb.chunkSizes(),
        ) { items, sizes ->
            val expected = items.map { it.second }
            expected.forEach { frame ->
                frame.toByteArray(Charsets.UTF_8).size shouldBeLessThan FrameAssembler.MAX_BUFFER_BYTES
            }

            val stream = items.joinToString("") { (garbage, frame) -> garbage + frame }
                .toByteArray(Charsets.UTF_8)
            val chunks = fragment(stream, sizes)

            val assembler = FrameAssembler()
            val emitted = chunks.flatMap { assembler.append(it) }

            withClue("chunk sizes: ${chunks.map { it.size }}") {
                emitted shouldBe expected
                assembler.corruptPacketCount shouldBe 0
            }
        }
    }
})
