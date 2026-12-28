package dev.personal.nooklauncher.web


/** Makes QR codes of up to [MOST] bytes: byte mode, error correction L, versions 1 to 6. The last one has its data in two blocks. */
object Qr {
    const val MOST = 134
    /** Bytes for data, and for the error correction of each block, by version. */
    private val SIZES = listOf(19 to 7, 34 to 10, 55 to 15, 80 to 20, 108 to 26, 136 to 18)

    /** Rows of modules, true for black, without the white edge a reader needs around it. */
    fun encode(text: String): Array<BooleanArray> {
        val bytes = text.toByteArray()
        val version = SIZES.indexOfFirst { bytes.size + 2 <= it.first } + 1
        require(version > 0) { "too long for a QR code" }
        val (room, extra) = SIZES[version - 1]
        val blocks = data(bytes, room).toList().chunked(if (version == 6) room / 2 else room) { it.toIntArray() }
        // Taken from the blocks in turn, first the data, then the correction.
        val all = (blocks[0].indices.flatMap { i -> blocks.map { it[i] } } + blocks.map { correction(it, extra) }.let { all -> (0 until extra).flatMap { i -> all.map { it[i] } } }).toIntArray()
        return (0..7).map { draw(version, all, it) }.minByOrNull { penalty(it) }!!
    }

    private fun data(bytes: ByteArray, room: Int): IntArray {
        val bits = ArrayList<Int>()
        fun put(value: Int, count: Int) = (count - 1 downTo 0).forEach { bits.add(value shr it and 1) }
        put(4, 4)
        put(bytes.size, 8)
        bytes.forEach { put(it.toInt() and 255, 8) }
        put(0, 4)
        while (bits.size % 8 != 0) bits.add(0)
        val used = bits.size / 8
        return IntArray(room) { i ->
            when {
                i < used -> (0..7).fold(0) { sum, b -> sum * 2 + bits[i * 8 + b] }
                (i - used) % 2 == 0 -> 0xEC
                else -> 0x11
            }
        }
    }

    /** Multiplication in the field of 256 elements that Reed-Solomon codes for QR use. */
    private fun times(a: Int, b: Int): Int {
        var x = a
        var y = b
        var sum = 0
        while (y > 0) {
            if (y and 1 == 1) sum = sum xor x
            x = x shl 1
            if (x > 255) x = x xor 0x11D
            y = y shr 1
        }
        return sum
    }

    internal fun correction(data: IntArray, count: Int): IntArray {
        // The product of (x - 2^i), without its leading 1.
        var divisor = IntArray(count).also { it[count - 1] = 1 }
        var root = 1
        repeat(count) {
            divisor = IntArray(count) { i -> times(divisor[i], root) xor (if (i + 1 < count) divisor[i + 1] else 0) }
            root = times(root, 2)
        }
        val rest = IntArray(count)
        for (value in data) {
            val factor = value xor rest[0]
            for (i in 0 until count) rest[i] = (if (i + 1 < count) rest[i + 1] else 0) xor times(divisor[i], factor)
        }
        return rest
    }

    private fun draw(version: Int, codes: IntArray, mask: Int): Array<BooleanArray> {
        val n = 17 + 4 * version
        val black = Array(n) { BooleanArray(n) }
        val fixed = Array(n) { BooleanArray(n) }
        fun set(row: Int, column: Int, on: Boolean) {
            if (row !in 0 until n || column !in 0 until n) return
            black[row][column] = on
            fixed[row][column] = true
        }
        for (i in 0 until n) {
            set(6, i, i % 2 == 0)
            set(i, 6, i % 2 == 0)
        }
        for ((row, column) in listOf(3 to 3, 3 to n - 4, n - 4 to 3)) for (y in -4..4) for (x in -4..4) {
            val ring = maxOf(Math.abs(x), Math.abs(y))
            set(row + y, column + x, ring != 2 && ring != 4)
        }
        if (version > 1) for (y in -2..2) for (x in -2..2) set(n - 7 + y, n - 7 + x, maxOf(Math.abs(x), Math.abs(y)) != 1)

        // The mask's number, twice. Level L is 01.
        val kind = 1 shl 3 or mask
        var rest = kind
        repeat(10) { rest = rest shl 1 xor (rest shr 9) * 0x537 }
        val format = (kind shl 10 or rest) xor 0x5412
        for (i in 0..14) {
            val on = format shr i and 1 == 1
            when {
                i < 6 -> set(i, 8, on)
                i < 8 -> set(i + 1, 8, on)
                i == 8 -> set(8, 7, on)
                else -> set(8, 14 - i, on)
            }
            if (i < 8) set(8, n - 1 - i, on) else set(n - 15 + i, 8, on)
        }
        set(n - 8, 8, true)

        var bit = 0
        var right = n - 1
        while (right > 0) {
            if (right == 6) right--
            val up = (n - 1 - (if (right < 6) right + 1 else right)) / 2 % 2 == 0
            for (step in 0 until n) for (column in listOf(right, right - 1)) {
                val row = if (up) n - 1 - step else step
                if (fixed[row][column]) continue
                val on = bit < codes.size * 8 && codes[bit / 8] shr (7 - bit % 8) and 1 == 1
                bit++
                black[row][column] = on != flips(mask, row, column)
            }
            right -= 2
        }
        return black
    }

    private fun flips(mask: Int, y: Int, x: Int) = when (mask) {
        0 -> (x + y) % 2
        1 -> y % 2
        2 -> x % 3
        3 -> (x + y) % 3
        4 -> (x / 3 + y / 2) % 2
        5 -> x * y % 2 + x * y % 3
        6 -> (x * y % 2 + x * y % 3) % 2
        else -> ((x + y) % 2 + x * y % 3) % 2
    } == 0

    /** How hard a pattern is to read: long runs, blocks, look-alikes of the corners, and too much of one color. */
    private fun penalty(black: Array<BooleanArray>): Int {
        val n = black.size
        var sum = 0
        for (turned in listOf(false, true)) for (a in 0 until n) {
            val line = BooleanArray(n) { if (turned) black[it][a] else black[a][it] }
            var run = 1
            for (i in 1..n) {
                if (i < n && line[i] == line[i - 1]) run++ else {
                    if (run >= 5) sum += run - 2
                    run = 1
                }
            }
            for (i in 0..n - 11) if (CORNER.indices.all { line[i + it] == CORNER[it] } || CORNER.indices.all { line[i + 10 - it] == CORNER[it] }) sum += 40
        }
        for (y in 1 until n) for (x in 1 until n) {
            val c = black[y][x]
            if (c == black[y - 1][x] && c == black[y][x - 1] && c == black[y - 1][x - 1]) sum += 3
        }
        val share = black.sumOf { row -> row.count { it } } * 100 / (n * n)
        return sum + Math.abs(share - 50) / 5 * 10
    }

    private val CORNER = booleanArrayOf(true, false, true, true, true, false, true, false, false, false, false)
}
