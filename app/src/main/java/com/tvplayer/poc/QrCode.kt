package com.tvplayer.poc

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

/**
 * A small QR code encoder (byte mode, error correction level M, versions 1-10: up to ~200 characters), enough for
 * the "Zaloguj telefonem" address. Follows ISO/IEC 18004; no extra library.
 */
object Qr {
    // error correction level M, index = version
    private val ECC_PER_BLOCK = intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26)
    private val NUM_BLOCKS = intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5)

    /** [y][x] = dark module. Throws when the text does not fit version 10. */
    fun encode(text: String): Array<BooleanArray> {
        val data = text.toByteArray(Charsets.UTF_8)
        val version = (1..10).firstOrNull { v -> 4 + (if (v <= 9) 8 else 16) + data.size * 8 <= dataCodewords(v) * 8 }
            ?: error("QR: tekst za długi")
        val cap = dataCodewords(version)

        // ---- bit stream: mode 0100 (byte), count, data, terminator, padding ----
        val bits = ArrayList<Boolean>()
        fun put(value: Int, len: Int) { for (i in len - 1 downTo 0) bits += (value ushr i) and 1 == 1 }
        put(0b0100, 4)
        put(data.size, if (version <= 9) 8 else 16)
        data.forEach { put(it.toInt() and 0xFF, 8) }
        put(0, minOf(4, cap * 8 - bits.size))
        put(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < cap * 8) { put(pad, 8); pad = pad xor 0xEC xor 0x11 }
        val codewords = ByteArray(cap) { i -> var b = 0; for (j in 0 until 8) b = (b shl 1) or (if (bits[i * 8 + j]) 1 else 0); b.toByte() }

        val all = addEcc(codewords, version)
        val size = version * 4 + 17
        val m = Array(size) { BooleanArray(size) }
        val fn = Array(size) { BooleanArray(size) }
        drawFunctions(m, fn, version)
        placeData(m, fn, all)

        // the mask with the lowest penalty
        var best = 0
        var bestScore = Int.MAX_VALUE
        for (mask in 0 until 8) {
            applyMask(m, fn, mask)
            drawFormat(m, fn, mask)
            val score = penalty(m)
            if (score < bestScore) { best = mask; bestScore = score }
            applyMask(m, fn, mask) // undo (XOR)
        }
        applyMask(m, fn, best)
        drawFormat(m, fn, best)
        return m
    }

    private fun rawModules(v: Int): Int {
        var r = (16 * v + 128) * v + 64
        if (v >= 2) {
            val n = v / 7 + 2
            r -= (25 * n - 10) * n - 55
            if (v >= 7) r -= 36
        }
        return r
    }

    private fun dataCodewords(v: Int) = rawModules(v) / 8 - ECC_PER_BLOCK[v] * NUM_BLOCKS[v]

    private fun addEcc(data: ByteArray, v: Int): ByteArray {
        val numBlocks = NUM_BLOCKS[v]
        val eccLen = ECC_PER_BLOCK[v]
        val raw = rawModules(v) / 8
        val numShort = numBlocks - raw % numBlocks
        val shortLen = raw / numBlocks
        val divisor = rsDivisor(eccLen)
        val blocks = ArrayList<ByteArray>()
        var k = 0
        for (i in 0 until numBlocks) {
            val datLen = shortLen - eccLen + (if (i < numShort) 0 else 1)
            val dat = data.copyOfRange(k, k + datLen)
            k += datLen
            val ecc = rsRemainder(dat, divisor)
            // short blocks get a placeholder byte so all blocks have the same length (skipped when interleaving)
            val block = ByteArray(shortLen + 1)
            dat.copyInto(block, 0)
            ecc.copyInto(block, shortLen + 1 - eccLen)
            blocks += block
        }
        val out = ByteArray(raw)
        var o = 0
        for (i in 0 until shortLen + 1) {
            for (j in 0 until numBlocks) {
                if (i != shortLen - eccLen || j >= numShort) out[o++] = blocks[j][i]
            }
        }
        return out
    }

    private fun mul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }

    private fun rsDivisor(degree: Int): IntArray {
        val r = IntArray(degree)
        r[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                r[j] = mul(r[j], root)
                if (j + 1 < degree) r[j] = r[j] xor r[j + 1]
            }
            root = mul(root, 0x02)
        }
        return r
    }

    private fun rsRemainder(data: ByteArray, div: IntArray): ByteArray {
        val r = IntArray(div.size)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor r[0]
            for (i in 0 until r.size - 1) r[i] = r[i + 1]
            r[r.size - 1] = 0
            for (i in r.indices) r[i] = r[i] xor mul(div[i], factor)
        }
        return ByteArray(r.size) { r[it].toByte() }
    }

    private fun drawFunctions(m: Array<BooleanArray>, fn: Array<BooleanArray>, v: Int) {
        val size = m.size
        fun set(x: Int, y: Int, dark: Boolean) { m[y][x] = dark; fn[y][x] = true }
        for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
            for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx
                val y = cy + dy
                if (x in 0 until size && y in 0 until size) {
                    val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    set(x, y, d != 2 && d != 4)
                }
            }
        }
        val pos = alignment(v, size)
        for (i in pos.indices) for (j in pos.indices) {
            if ((i == 0 && j == 0) || (i == 0 && j == pos.lastIndex) || (i == pos.lastIndex && j == 0)) continue
            for (dy in -2..2) for (dx in -2..2) set(pos[i] + dx, pos[j] + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
        }
        drawFormat(m, fn, 0) // reserve the format areas (redrawn with the real mask)
        if (v >= 7) {
            var rem = v
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = (v shl 12) or rem
            for (i in 0 until 18) {
                val bit = (bits ushr i) and 1 == 1
                val a = size - 11 + i % 3
                val b = i / 3
                set(a, b, bit)
                set(b, a, bit)
            }
        }
    }

    private fun alignment(v: Int, size: Int): IntArray {
        if (v == 1) return IntArray(0)
        val n = v / 7 + 2
        val step = (v * 4 + n * 2 + 1) / (n * 2 - 2) * 2
        val r = IntArray(n)
        r[0] = 6
        var p = size - 7
        for (i in n - 1 downTo 1) { r[i] = p; p -= step }
        return r
    }

    private fun drawFormat(m: Array<BooleanArray>, fn: Array<BooleanArray>, mask: Int) {
        val size = m.size
        fun set(x: Int, y: Int, dark: Boolean) { m[y][x] = dark; fn[y][x] = true }
        val data = (0 shl 3) or mask // level M = 00
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        val bits = ((data shl 10) or rem) xor 0x5412
        fun bit(i: Int) = (bits ushr i) and 1 == 1
        for (i in 0..5) set(8, i, bit(i))
        set(8, 7, bit(6))
        set(8, 8, bit(7))
        set(7, 8, bit(8))
        for (i in 9..14) set(14 - i, 8, bit(i))
        for (i in 0..7) set(size - 1 - i, 8, bit(i))
        for (i in 8..14) set(8, size - 15 + i, bit(i))
        set(8, size - 8, true)
    }

    private fun placeData(m: Array<BooleanArray>, fn: Array<BooleanArray>, data: ByteArray) {
        val size = m.size
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) {
                for (j in 0 until 2) {
                    val x = right - j
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    if (!fn[y][x] && i < data.size * 8) {
                        m[y][x] = ((data[i ushr 3].toInt() ushr (7 - (i and 7))) and 1) == 1
                        i++
                    }
                }
            }
            right -= 2
        }
    }

    private fun applyMask(m: Array<BooleanArray>, fn: Array<BooleanArray>, mask: Int) {
        for (y in m.indices) for (x in m.indices) {
            if (fn[y][x]) continue
            val invert = when (mask) {
                0 -> (x + y) % 2 == 0
                1 -> y % 2 == 0
                2 -> x % 3 == 0
                3 -> (x + y) % 3 == 0
                4 -> (x / 3 + y / 2) % 2 == 0
                5 -> x * y % 2 + x * y % 3 == 0
                6 -> (x * y % 2 + x * y % 3) % 2 == 0
                else -> ((x + y) % 2 + x * y % 3) % 2 == 0
            }
            if (invert) m[y][x] = !m[y][x]
        }
    }

    /** Simplified penalty: long runs, 2x2 blocks and dark / light balance. */
    private fun penalty(m: Array<BooleanArray>): Int {
        val size = m.size
        var score = 0
        for (pass in 0 until 2) {
            for (a in 0 until size) {
                var run = 1
                for (b in 1 until size) {
                    val cur = if (pass == 0) m[a][b] else m[b][a]
                    val prev = if (pass == 0) m[a][b - 1] else m[b - 1][a]
                    if (cur == prev) { run++; if (run == 5) score += 3 else if (run > 5) score++ } else run = 1
                }
            }
        }
        for (y in 0 until size - 1) for (x in 0 until size - 1) {
            val c = m[y][x]
            if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) score += 3
        }
        val dark = m.sumOf { row -> row.count { it } }
        val total = size * size
        score += (kotlin.math.abs(dark * 20 - total * 10) + total - 1) / total * 10
        return score
    }
}

/** Draws a QR code: dark modules on white, with the 4-module quiet zone readers need. */
@Composable
fun QrImage(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { runCatching { Qr.encode(text) }.getOrNull() }
    Canvas(modifier) {
        drawRect(Color.White)
        val m = matrix ?: return@Canvas
        val n = m.size + 8
        val cell = minOf(size.width, size.height) / n
        val ox = (size.width - cell * n) / 2 + cell * 4
        val oy = (size.height - cell * n) / 2 + cell * 4
        for (y in m.indices) for (x in m.indices) {
            // slightly oversized cells: no hairline gaps between neighbours
            if (m[y][x]) drawRect(Color(0xFF0A0B0F), Offset(ox + x * cell, oy + y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
