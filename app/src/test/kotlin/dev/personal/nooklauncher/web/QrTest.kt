package dev.personal.nooklauncher.web

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class QrTest {
    /** The worked example of the standard: HELLO WORLD at level M. */
    @Test
    fun correction() = assertArrayEquals(
        intArrayOf(196, 35, 39, 119, 235, 215, 231, 226, 93, 23),
        Qr.correction(intArrayOf(32, 91, 11, 120, 209, 114, 220, 77, 67, 64, 236, 17, 236, 17, 236, 17), 10)
    )

    /** Reads the code back the way a phone does, from the format bits to the text. */
    @Test
    fun readBack() {
        for (text in listOf("a", "http://10.0.0.2:8080/#0042", "http://192.168.178.123:8080/#9999", "x".repeat(60), "é".repeat(53), "y".repeat(107), "https://example.org/".padEnd(Qr.MOST, 'z'))) {
            assertEquals(text, read(Qr.encode(text)))
        }
    }

    private fun read(m: Array<BooleanArray>): String {
        val n = m.size
        val version = (n - 17) / 4
        // Level L by mask, as listed in the standard, highest bit first.
        val formats = listOf(
            "111011111000100", "111001011110011", "111110110101010", "111100010011101",
            "110011000101111", "110001100011000", "110110001000001", "110100101110110"
        )
        val near = (0..5).map { m[8][it] } + m[8][7] + m[8][8] + m[7][8] + (5 downTo 0).map { m[it][8] }
        val far = (0..6).map { m[n - 1 - it][8] } + (7 downTo 0).map { m[8][n - 1 - it] }
        val bits = near.joinToString("") { if (it) "1" else "0" }
        assertEquals(bits, far.joinToString("") { if (it) "1" else "0" })
        val mask = formats.indexOf(bits)
        assertEquals("format $bits", true, mask >= 0)
        assertEquals(true, m[n - 8][8])
        val taken = { y: Int, x: Int ->
            y == 6 || x == 6 || y < 9 && x < 9 || y < 9 && x >= n - 8 || y >= n - 8 && x < 9 || version > 1 && y in n - 9..n - 5 && x in n - 9..n - 5
        }
        val stream = ArrayList<Int>()
        var up = true
        for (right in (n - 1 downTo 1 step 2).map { if (it <= 6) it - 1 else it }) {
            for (y in if (up) n - 1 downTo 0 else 0 until n) for (x in listOf(right, right - 1)) if (!taken(y, x)) {
                val flip = when (mask) {
                    0 -> (y + x) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (y + x) % 3 == 0
                    4 -> (y / 2 + x / 3) % 2 == 0
                    5 -> (y * x) % 2 + (y * x) % 3 == 0
                    6 -> ((y * x) % 2 + (y * x) % 3) % 2 == 0
                    else -> ((y + x) % 2 + (y * x) % 3) % 2 == 0
                }
                stream.add(if (m[y][x] != flip) 1 else 0)
            }
            up = !up
        }
        val bytes = stream.chunked(8).filter { it.size == 8 }.map { it.fold(0) { sum, b -> sum * 2 + b } }
        val (room, extra) = listOf(19 to 7, 34 to 10, 55 to 15, 80 to 20, 108 to 26, 68 to 18)[version - 1]
        val count = if (version == 6) 2 else 1
        assertEquals((room + extra) * count, bytes.size)
        val blocks = (0 until count).map { b -> bytes.filterIndexed { i, _ -> i % count == b } }
        for (block in blocks) assertArrayEquals(Qr.correction(block.take(room).toIntArray(), extra), block.drop(room).toIntArray())
        return text(blocks.flatMap { it.take(room) })
    }

    private fun text(bytes: List<Int>): String {
        assertEquals(4, bytes[0] shr 4)
        val count = bytes[0] and 15 shl 4 or (bytes[1] shr 4)
        return ByteArray(count) { (bytes[it + 1] and 15 shl 4 or (bytes[it + 2] shr 4)).toByte() }.toString(Charsets.UTF_8)
    }
}
