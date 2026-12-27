package com.example.data

import java.io.Closeable
import java.io.EOFException
import java.io.InputStream

/**
 * Compact open-addressed cache mapping 1..4 byte ASCII tokens (IATA codes, carrier codes,
 * ISO country codes, aircraft codes) packed into an [Int] directly to interned [String]s
 * without allocating a temporary [String] on cache hit.
 */
internal class ShortAsciiStringCache(initialPowerOfTwo: Int = 256) {
    private var keys = IntArray(initialPowerOfTwo)
    private var values = arrayOfNulls<String>(initialPowerOfTwo)
    private var mask = initialPowerOfTwo - 1
    private var size = 0
    private var threshold = (initialPowerOfTwo * 3) / 4

    fun getOrCreate(packedKey: Int, buf: ByteArray, offset: Int, len: Int): String {
        var slot = mix(packedKey) and mask
        while (true) {
            val k = keys[slot]
            if (k == packedKey) {
                return values[slot]!!
            }
            if (k == 0) {
                val created = String(buf, offset, len, Charsets.ISO_8859_1)
                keys[slot] = packedKey
                values[slot] = created
                if (++size >= threshold) rehash()
                return created
            }
            slot = (slot + 1) and mask
        }
    }

    fun getOrCreateFromString(packedKey: Int, value: String): String {
        var slot = mix(packedKey) and mask
        while (true) {
            val k = keys[slot]
            if (k == packedKey) {
                return values[slot]!!
            }
            if (k == 0) {
                keys[slot] = packedKey
                values[slot] = value
                if (++size >= threshold) rehash()
                return value
            }
            slot = (slot + 1) and mask
        }
    }

    private fun rehash() {
        val newCap = keys.size shl 1
        val newMask = newCap - 1
        val newKeys = IntArray(newCap)
        val newValues = arrayOfNulls<String>(newCap)
        for (i in keys.indices) {
            val k = keys[i]
            if (k != 0) {
                var slot = mix(k) and newMask
                while (newKeys[slot] != 0) {
                    slot = (slot + 1) and newMask
                }
                newKeys[slot] = k
                newValues[slot] = values[i]
            }
        }
        keys = newKeys
        values = newValues
        mask = newMask
        threshold = (newCap * 3) / 4
    }

    private fun mix(x: Int): Int {
        var h = x
        h = h xor (h ushr 16)
        h *= -0x7a143595
        h = h xor (h ushr 15)
        return h
    }
}

/**
 * Low-allocation UTF-8 streaming JSON reader built specifically to eliminate intermediate
 * `JsonElement` DOM trees and per-token numeric/key allocations during cold startup.
 */
internal class StreamingJsonReader(
    private val input: InputStream,
    bufferSize: Int = 16 * 1024
) : Closeable {

    private val buf = ByteArray(bufferSize)
    private var pos = 0
    private var limit = 0
    private var strBuf = CharArray(256)

    companion object {
        private val POW10 = doubleArrayOf(
            1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9,
            1e10, 1e11, 1e12, 1e13, 1e14, 1e15
        )
    }

    override fun close() {
        input.close()
    }

    private fun fillBuffer(): Boolean {
        if (pos < limit) return true
        pos = 0
        val read = input.read(buf, 0, buf.size)
        if (read <= 0) {
            limit = 0
            return false
        }
        limit = read
        return true
    }

    private fun nextByte(): Int {
        if (pos >= limit && !fillBuffer()) return -1
        return buf[pos++].toInt() and 0xFF
    }

    private fun requireByte(): Int {
        val b = nextByte()
        if (b == -1) throw EOFException("Unterminated JSON string")
        return b
    }

    private fun peekNonWhitespace(): Int {
        while (true) {
            if (pos >= limit && !fillBuffer()) return -1
            val b = buf[pos].toInt() and 0xFF
            if (b > 0x20) return b
            if (b == ' '.code || b == '\n'.code || b == '\r'.code || b == '\t'.code) {
                pos++
            } else {
                return b
            }
        }
    }

    fun peekChar(): Int = peekNonWhitespace()

    fun beginArray() {
        val c = peekNonWhitespace()
        if (c != '['.code) error("Expected '[' but got ${c.toChar()}")
        pos++
    }

    fun endArray() {
        val c = peekNonWhitespace()
        if (c != ']'.code) error("Expected ']' but got ${c.toChar()}")
        pos++
    }

    /**
     * Advances past comma separators inside an array and returns true if another element follows.
     * Pass [isFirst] = true on the first iteration before any elements have been read.
     */
    fun hasNextArrayElement(isFirst: Boolean): Boolean {
        val c = peekNonWhitespace()
        if (c == ']'.code || c == -1) return false
        if (!isFirst) {
            if (c == ','.code) {
                pos++
                return peekNonWhitespace() != ']'.code
            }
            return false
        }
        return true
    }

    fun beginObject() {
        val c = peekNonWhitespace()
        if (c != '{'.code) error("Expected '{' but got ${c.toChar()}")
        pos++
    }

    fun endObject() {
        val c = peekNonWhitespace()
        if (c != '}'.code) error("Expected '}' but got ${c.toChar()}")
        pos++
    }

    fun hasNextObjectEntry(isFirst: Boolean): Boolean {
        val c = peekNonWhitespace()
        if (c == '}'.code || c == -1) return false
        if (!isFirst) {
            if (c == ','.code) {
                pos++
                return peekNonWhitespace() != '}'.code
            }
            return false
        }
        return true
    }

    fun nextName(): String {
        val name = readQuotedString()
        val colon = peekNonWhitespace()
        if (colon != ':'.code) error("Expected ':' after key '$name'")
        pos++
        return name
    }

    fun nextNameInterned(shortCache: ShortAsciiStringCache, fallbackPool: HashMap<String, String>? = null): String {
        val name = readQuotedStringInterned(shortCache, fallbackPool)
        val colon = peekNonWhitespace()
        if (colon != ':'.code) error("Expected ':' after key '$name'")
        pos++
        return name
    }

    fun nextStringSafe(): String {
        val c = peekNonWhitespace()
        return when (c) {
            '"'.code -> readQuotedString()
            'n'.code -> { consumeLiteral("null"); "" }
            't'.code -> { consumeLiteral("true"); "true" }
            'f'.code -> { consumeLiteral("false"); "false" }
            '-'.code, in '0'.code..'9'.code -> readRawNumberAsString()
            else -> { skipValue(); "" }
        }
    }

    fun nextInternedStringSafe(
        shortCache: ShortAsciiStringCache,
        fallbackPool: HashMap<String, String>? = null
    ): String {
        val c = peekNonWhitespace()
        return when (c) {
            '"'.code -> readQuotedStringInterned(shortCache, fallbackPool)
            'n'.code -> { consumeLiteral("null"); "" }
            't'.code -> { consumeLiteral("true"); "true" }
            'f'.code -> { consumeLiteral("false"); "false" }
            '-'.code, in '0'.code..'9'.code -> readRawNumberAsString()
            else -> { skipValue(); "" }
        }
    }

    fun nextIntSafe(default: Int): Int {
        val c = peekNonWhitespace()
        return when (c) {
            '-'.code, in '0'.code..'9'.code -> readIntDirect(default)
            '"'.code -> readQuotedString().toIntOrNull() ?: default
            'n'.code -> { consumeLiteral("null"); default }
            else -> { skipValue(); default }
        }
    }

    fun nextDoubleSafe(default: Double): Double {
        val c = peekNonWhitespace()
        return when (c) {
            '-'.code, in '0'.code..'9'.code -> readDoubleDirect(default)
            '"'.code -> readQuotedString().toDoubleOrNull() ?: default
            'n'.code -> { consumeLiteral("null"); default }
            else -> { skipValue(); default }
        }
    }

    fun nextBooleanSafe(default: Boolean): Boolean {
        val c = peekNonWhitespace()
        return when (c) {
            't'.code -> { consumeLiteral("true"); true }
            'f'.code -> { consumeLiteral("false"); false }
            '-'.code, in '0'.code..'9'.code -> readIntDirect(0) != 0
            '"'.code -> {
                val s = readQuotedString()
                s == "1" || s.equals("true", ignoreCase = true)
            }
            'n'.code -> { consumeLiteral("null"); default }
            else -> { skipValue(); default }
        }
    }

    fun nextIntlFlag(): Boolean {
        val c = peekNonWhitespace()
        return when (c) {
            '-'.code, in '0'.code..'9'.code -> readIntDirect(0) == 1
            't'.code -> { consumeLiteral("true"); true }
            'f'.code -> { consumeLiteral("false"); false }
            '"'.code -> {
                val s = readQuotedString()
                s == "1" || s.equals("true", ignoreCase = true)
            }
            'n'.code -> { consumeLiteral("null"); false }
            else -> { skipValue(); false }
        }
    }

    fun nextNullIfPresent(): Boolean {
        if (peekNonWhitespace() == 'n'.code) {
            consumeLiteral("null")
            return true
        }
        return false
    }

    fun skipValue() {
        when (peekNonWhitespace()) {
            '"'.code -> skipQuotedString()
            '{'.code -> {
                pos++
                var first = true
                while (hasNextObjectEntry(first)) {
                    first = false
                    skipQuotedString()
                    if (peekNonWhitespace() == ':'.code) pos++
                    skipValue()
                }
                if (peekNonWhitespace() == '}'.code) pos++
            }
            '['.code -> {
                pos++
                var first = true
                while (hasNextArrayElement(first)) {
                    first = false
                    skipValue()
                }
                if (peekNonWhitespace() == ']'.code) pos++
            }
            't'.code -> consumeLiteral("true")
            'f'.code -> consumeLiteral("false")
            'n'.code -> consumeLiteral("null")
            '-'.code, in '0'.code..'9'.code -> skipNumber()
            -1 -> Unit
            else -> pos++
        }
    }

    private fun readQuotedStringInterned(
        shortCache: ShortAsciiStringCache,
        fallbackPool: HashMap<String, String>?
    ): String {
        val open = peekNonWhitespace()
        if (open != '"'.code) error("Expected '\"'")
        pos++

        // Fast zero-allocation path: short 1..4 byte plain ASCII string completely inside buf
        val start = pos
        val maxFast = minOf(start + 5, limit)
        var p = start
        var packed = 0
        var shift = 0
        while (p < maxFast) {
            val b = buf[p].toInt()
            if (b == '"'.code) {
                val len = p - start
                pos = p + 1
                if (len == 0) return ""
                return shortCache.getOrCreate(packed, buf, start, len)
            }
            if (b < 0x20 || b == '\\'.code || b < 0) break // control, escape, or non-ASCII
            if (shift >= 32) break // longer than 4 bytes
            packed = packed or ((b and 0xFF) shl shift)
            shift += 8
            p++
        }

        // General path (longer ASCII, buffer boundary, escape, or UTF-8)
        val s = readQuotedStringBodyFrom(start)
        if (s.length in 1..4) {
            var allAscii = true
            var key = 0
            for (i in 0 until s.length) {
                val ch = s[i].code
                if (ch <= 0 || ch >= 0x80) {
                    allAscii = false
                    break
                }
                key = key or (ch shl (i shl 3))
            }
            if (allAscii) {
                return shortCache.getOrCreateFromString(key, s)
            }
        }
        if (fallbackPool != null) {
            val existing = fallbackPool[s]
            if (existing != null) return existing
            fallbackPool[s] = s
        }
        return s
    }

    private fun readQuotedString(): String {
        val open = peekNonWhitespace()
        if (open != '"'.code) error("Expected '\"'")
        pos++
        return readQuotedStringBodyFrom(pos)
    }

    private fun readQuotedStringBodyFrom(startPos: Int): String {
        // Fast scan if plain ASCII string lies completely inside current buffer
        var p = startPos
        val lim = limit
        val bArr = buf
        while (p < lim) {
            val b = bArr[p].toInt()
            if (b == '"'.code) {
                val len = p - startPos
                pos = p + 1
                if (len == 0) return ""
                return String(bArr, startPos, len, Charsets.ISO_8859_1)
            }
            if (b == '\\'.code || b < 0) break
            p++
        }

        // Copy ASCII prefix already scanned into strBuf
        var outLen = p - startPos
        ensureStrCap(outLen + 16)
        var sBuf = strBuf
        for (i in 0 until outLen) {
            sBuf[i] = (bArr[startPos + i].toInt() and 0xFF).toChar()
        }
        pos = p

        while (true) {
            val b = nextByte()
            if (b == -1) throw EOFException("Unterminated JSON string")
            if (b == '"'.code) {
                return String(strBuf, 0, outLen)
            }
            if (b == '\\'.code) {
                val esc = requireByte()
                val ch = when (esc) {
                    '"'.code -> '"'
                    '\\'.code -> '\\'
                    '/'.code -> '/'
                    'b'.code -> '\b'
                    'f'.code -> '\u000C'
                    'n'.code -> '\n'
                    'r'.code -> '\r'
                    't'.code -> '\t'
                    'u'.code -> readHex4()
                    else -> esc.toChar()
                }
                ensureStrCap(outLen + 1)
                strBuf[outLen++] = ch
            } else if (b < 0x80) {
                ensureStrCap(outLen + 1)
                strBuf[outLen++] = b.toChar()
            } else if ((b and 0xE0) == 0xC0) {
                val b2 = requireByte()
                ensureStrCap(outLen + 1)
                strBuf[outLen++] = (((b and 0x1F) shl 6) or (b2 and 0x3F)).toChar()
            } else if ((b and 0xF0) == 0xE0) {
                val b2 = requireByte()
                val b3 = requireByte()
                ensureStrCap(outLen + 1)
                strBuf[outLen++] = (((b and 0x0F) shl 12) or ((b2 and 0x3F) shl 6) or (b3 and 0x3F)).toChar()
            } else if ((b and 0xF8) == 0xF0) {
                val b2 = requireByte()
                val b3 = requireByte()
                val b4 = requireByte()
                val cp = ((b and 0x07) shl 18) or ((b2 and 0x3F) shl 12) or ((b3 and 0x3F) shl 6) or (b4 and 0x3F)
                val adjusted = cp - 0x10000
                ensureStrCap(outLen + 2)
                strBuf[outLen++] = (0xD800 + (adjusted ushr 10)).toChar()
                strBuf[outLen++] = (0xDC00 + (adjusted and 0x3FF)).toChar()
            }
        }
    }

    private fun readHex4(): Char {
        var value = 0
        repeat(4) {
            val b = requireByte()
            val d = when (b) {
                in '0'.code..'9'.code -> b - '0'.code
                in 'a'.code..'f'.code -> b - 'a'.code + 10
                in 'A'.code..'F'.code -> b - 'A'.code + 10
                else -> 0
            }
            value = (value shl 4) or d
        }
        return value.toChar()
    }

    private fun skipQuotedString() {
        val open = peekNonWhitespace()
        if (open != '"'.code) return
        pos++
        while (true) {
            val b = nextByte()
            if (b == -1 || b == '"'.code) return
            if (b == '\\'.code) {
                val esc = nextByte()
                if (esc == -1) return
                if (esc == 'u'.code) {
                    repeat(4) { if (nextByte() == -1) return }
                }
            }
        }
    }

    private fun readIntDirect(default: Int): Int {
        var neg = false
        var c = nextByte()
        if (c == '-'.code) {
            neg = true
            c = nextByte()
        }
        var result = 0L
        var digits = 0
        var overflow = false
        while (c in '0'.code..'9'.code) {
            val d = c - '0'.code
            if (!overflow) {
                if (result > (Long.MAX_VALUE - d) / 10L) {
                    overflow = true
                } else {
                    result = result * 10L + d
                }
            }
            digits++
            c = nextByte()
        }
        if (c == '.'.code || c == 'e'.code || c == 'E'.code) {
            // Decimal/exponent fallback: consume rest of number cleanly
            var len = 0
            ensureStrCap(32)
            if (neg) strBuf[len++] = '-'
            val intPart = result.toString()
            for (ch in intPart) strBuf[len++] = ch
            strBuf[len++] = c.toChar()
            while (true) {
                val n = nextByte()
                if (isNumberChar(n)) {
                    ensureStrCap(len + 1)
                    strBuf[len++] = n.toChar()
                } else {
                    if (n != -1) pos--
                    break
                }
            }
            if (overflow) return default
            return String(strBuf, 0, len).toIntOrNull() ?: default
        }
        if (c != -1) pos--
        if (digits == 0 || overflow) return default
        val signed = if (neg) -result else result
        return if (signed in Int.MIN_VALUE..Int.MAX_VALUE) signed.toInt() else default
    }

    private fun readDoubleDirect(default: Double): Double {
        var len = 0
        var neg = false
        var mantissa = 0L
        var sigDigits = 0
        var fracDigits = 0
        var inFrac = false
        var hasExp = false

        var c = nextByte()
        if (c == '-'.code) {
            neg = true
            strBuf[len++] = '-'
            c = nextByte()
        }
        while (true) {
            when {
                c in '0'.code..'9'.code -> {
                    ensureStrCap(len + 1)
                    strBuf[len++] = c.toChar()
                    if (sigDigits < 16) {
                        mantissa = mantissa * 10 + (c - '0'.code)
                        if (mantissa != 0L) sigDigits++
                    } else {
                        sigDigits++
                    }
                    if (inFrac) fracDigits++
                }
                c == '.'.code && !inFrac -> {
                    inFrac = true
                    ensureStrCap(len + 1)
                    strBuf[len++] = '.'
                }
                c == 'e'.code || c == 'E'.code || c == '+'.code || c == '-'.code -> {
                    hasExp = true
                    ensureStrCap(len + 1)
                    strBuf[len++] = c.toChar()
                }
                else -> {
                    if (c != -1) pos--
                    break
                }
            }
            c = nextByte()
        }
        if (len == 0) return default

        // Clinger's fast path: <= 15 significant digits and <= 15 fractional digits is bit-exact IEEE-754
        if (!hasExp && sigDigits <= 15 && fracDigits <= 15) {
            val v = if (fracDigits == 0) mantissa.toDouble() else mantissa.toDouble() / POW10[fracDigits]
            return if (neg) -v else v
        }
        return String(strBuf, 0, len).toDoubleOrNull() ?: default
    }

    private fun readRawNumberAsString(): String {
        var len = 0
        while (true) {
            val c = nextByte()
            if (isNumberChar(c)) {
                ensureStrCap(len + 1)
                strBuf[len++] = c.toChar()
            } else {
                if (c != -1) pos--
                break
            }
        }
        return String(strBuf, 0, len)
    }

    private fun skipNumber() {
        while (true) {
            val c = nextByte()
            if (!isNumberChar(c)) {
                if (c != -1) pos--
                return
            }
        }
    }

    private fun isNumberChar(c: Int): Boolean =
        (c in '0'.code..'9'.code) || c == '-'.code || c == '+'.code || c == '.'.code || c == 'e'.code || c == 'E'.code

    private fun consumeLiteral(expected: String) {
        for (i in 0 until expected.length) {
            val b = nextByte()
            if (b != expected[i].code) {
                error("Expected '$expected'")
            }
        }
    }

    private fun ensureStrCap(needed: Int) {
        if (needed > strBuf.size) {
            strBuf = strBuf.copyOf(maxOf(strBuf.size shl 1, needed))
        }
    }
}
