package com.nsr.evdashboard.data.ble

/**
 * Reassembles BLE notification fragments into complete JSON object texts
 * (Requirement 24).
 *
 * The buffer holds raw bytes rather than decoded text, so a multi-byte UTF-8
 * character split across two notifications is decoded only once the whole
 * frame has arrived. Scanning on bytes is safe because the structural ASCII
 * bytes (`{`, `}`, `"`, `\`) never occur inside a UTF-8 multi-byte sequence
 * (lead bytes are >= 0xC0 and continuation bytes are 0x80..0xBF).
 *
 * Behaviour:
 * - Bytes before the first `{` while no object is open are discarded (24.4).
 * - A frame is emitted when the curly-brace depth returns to zero. Braces
 *   inside JSON strings, including escaped quotes (`\"`), are ignored (24.1).
 * - Several complete objects in one notification are emitted in order (24.2).
 * - If, after extracting all complete frames, the remaining buffer exceeds
 *   [maxBufferBytes], the buffer is cleared and [corruptPacketCount] is
 *   incremented (24.3).
 *
 * Not thread-safe: call [append] from a single thread (e.g. the BLE callback
 * thread or one coroutine).
 */
class FrameAssembler(
    private val maxBufferBytes: Int = MAX_BUFFER_BYTES,
) {
    private var buffer = ByteArray(INITIAL_CAPACITY)
    private var size = 0

    // Incremental scan state for buffer[0 until scanIndex], so bytes are not
    // rescanned when a frame spans several notifications.
    private var scanIndex = 0
    private var depth = 0
    private var inString = false
    private var escaped = false

    /** Number of times the buffer overflowed without producing a complete frame. */
    var corruptPacketCount: Int = 0
        private set

    /**
     * Appends [chunk] to the buffer and returns every complete JSON object
     * text now available, in arrival order (possibly empty).
     */
    fun append(chunk: ByteArray): List<String> {
        if (chunk.isEmpty()) return emptyList()

        ensureCapacity(size + chunk.size)
        chunk.copyInto(buffer, destinationOffset = size)
        size += chunk.size

        val frames = ArrayList<String>(1)
        while (true) {
            if (depth == 0) {
                dropBeforeFirstBrace()
                if (size == 0) break
            }
            val end = scanForFrameEnd()
            if (end < 0) break
            frames.add(String(buffer, 0, end + 1, Charsets.UTF_8))
            removePrefix(end + 1)
        }

        if (size > maxBufferBytes) {
            clearBuffer()
            corruptPacketCount++
        }
        return frames
    }

    /** Discards any partial frame without counting it as corrupt (e.g. on a new connection). */
    fun reset() {
        clearBuffer()
    }

    /** Removes bytes before the first `{`. Only valid while no object is open. */
    private fun dropBeforeFirstBrace() {
        var start = -1
        for (i in 0 until size) {
            if (buffer[i] == OPEN_BRACE) {
                start = i
                break
            }
        }
        when {
            start < 0 -> clearBuffer()
            start > 0 -> removePrefix(start)
        }
    }

    /**
     * Continues scanning from [scanIndex]. Returns the index of the `}` that
     * closes the object starting at index 0, or -1 if the object is not complete yet.
     */
    private fun scanForFrameEnd(): Int {
        var i = scanIndex
        while (i < size) {
            val b = buffer[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    b == BACKSLASH -> escaped = true
                    b == QUOTE -> inString = false
                }
            } else {
                when (b) {
                    QUOTE -> inString = true
                    OPEN_BRACE -> depth++
                    CLOSE_BRACE -> {
                        depth--
                        if (depth == 0) {
                            scanIndex = i + 1
                            return i
                        }
                    }
                }
            }
            i++
        }
        scanIndex = size
        return -1
    }

    private fun removePrefix(count: Int) {
        buffer.copyInto(buffer, destinationOffset = 0, startIndex = count, endIndex = size)
        size -= count
        scanIndex = (scanIndex - count).coerceAtLeast(0)
    }

    private fun clearBuffer() {
        size = 0
        scanIndex = 0
        depth = 0
        inString = false
        escaped = false
    }

    private fun ensureCapacity(required: Int) {
        if (required <= buffer.size) return
        val newCapacity = maxOf(required, buffer.size * 2)
        buffer = buffer.copyOf(newCapacity)
    }

    companion object {
        /** Maximum buffered bytes without a complete frame (Requirement 24.3). */
        const val MAX_BUFFER_BYTES = 512

        private const val INITIAL_CAPACITY = 256
        private const val OPEN_BRACE: Byte = 0x7B   // '{'
        private const val CLOSE_BRACE: Byte = 0x7D  // '}'
        private const val QUOTE: Byte = 0x22        // '"'
        private const val BACKSLASH: Byte = 0x5C    // '\'
    }
}
