package app.bysmuth.lyrics

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.zip.InflaterInputStream

/**
 * Finds lyrics inside song files: MP3, FLAC, M4A, Ogg, Opus, WAV and AIFF.
 * It skips pictures and sound without reading them, and gives up quietly on damaged files.
 */
class Tags(private val file: FileChannel, private val old: Charset = Charsets.ISO_8859_1) {
    private val found = ArrayList<String>()

    /** Every lyrics text in the file. Timed ones come as LRC. [old] is for texts from before Unicode. */
    fun lyrics(): List<String> {
        try { read() } catch (_: IOException) {} catch (_: RuntimeException) {}         // whatever was found before the damage still counts
        return found.map { it.replace("\r\n", "\n").replace('\r', '\n') }.filter { it.isNotBlank() }
    }

    private fun read() {
        var start = 0L
        while (magic(start, 3) == "ID3") start += id3(Span(start, file.size()))
        when {
            magic(start, 4) == "fLaC" -> flac(Span(start + 4, file.size()))
            magic(start, 4) == "OggS" -> ogg(start)
            magic(start, 4) == "RIFF" && magic(start + 8, 4) == "WAVE" -> chunks(Span(start + 12, file.size()), little = true)
            magic(start, 4) == "FORM" && magic(start + 8, 3) == "AIF" -> chunks(Span(start + 12, file.size()), little = false)
            magic(start + 4, 4) == "ftyp" -> mp4(Span(start, file.size()), "")
        }
    }

    // ---- reading bytes

    private abstract class Source {
        abstract val left: Long
        abstract fun bytes(n: Int): ByteArray
        abstract fun skip(n: Long)
        fun big(n: Int) = bytes(n).fold(0L) { a, b -> a shl 8 or (b.toLong() and 255) }
        fun little(n: Int) = bytes(n).foldRight(0L) { b, a -> a shl 8 or (b.toLong() and 255) }
        fun text(n: Int) = String(bytes(n), Charsets.ISO_8859_1)
        fun check(n: Long) { if (n < 0 || n > left) throw EOFException() }
    }

    private inner class Span(var at: Long, val end: Long) : Source() {
        override val left get() = end - at
        override fun bytes(n: Int): ByteArray { check(n.toLong()); return load(at, n).also { at += n } }
        override fun skip(n: Long) { check(n); at += n }
        fun part(n: Long): Span { check(n); return Span(at, at + n).also { at += n } }
    }

    private class Memory(val data: ByteArray, var at: Int = 0) : Source() {
        override val left get() = (data.size - at).toLong()
        override fun bytes(n: Int): ByteArray { check(n.toLong()); return data.copyOfRange(at, at + n).also { at += n } }
        override fun skip(n: Long) { check(n); at += n.toInt() }
    }

    private fun load(at: Long, n: Int): ByteArray {
        val b = ByteBuffer.allocate(n)
        while (b.hasRemaining()) if (file.read(b, at + b.position()) < 0) throw EOFException()
        return b.array()
    }

    private fun magic(at: Long, n: Int) = if (at + n > file.size()) "" else String(load(at, n), Charsets.ISO_8859_1)

    // ---- MP3 and others: ID3

    /** Returns how long the whole tag is. */
    private fun id3(p: Source): Long {
        p.skip(3)
        val version = p.big(1).toInt()
        p.skip(1)
        val flags = p.big(1).toInt()
        val size = safe(p.big(4))
        val total = 10 + size + if (flags and 0x10 != 0) 10 else 0
        val body = minOf(size, p.left)
        // before version 4, the padding that hides false sync marks runs through the whole tag, sizes included
        val whole = flags and 0x80 != 0 && version < 4
        val tag: Source = when {
            whole -> if (body <= 32 * MB) Memory(joined(p.bytes(body.toInt()))) else return total
            p is Span -> p.part(body)
            else -> p
        }
        if (flags and 0x40 != 0 && version > 2) if (version == 3) tag.skip(tag.big(4)) else tag.skip(safe(tag.big(4)) - 4)
        try { frames(tag, version, flags) } catch (_: IOException) {}
        return total
    }

    private fun frames(p: Source, version: Int, tagFlags: Int) {
        val short = version == 2
        while (p.left > if (short) 6 else 10) {
            val id = p.text(if (short) 3 else 4)
            if (id.any { it !in 'A'..'Z' && it !in '0'..'9' }) return                      // padding
            val written = p.big(if (short) 3 else 4)
            val flags = if (short) 0 else p.big(2).toInt() and 255
            val size = if (version == 4) size4(p, written) else written
            val kind = when (id) { "USLT", "ULT" -> 'u'; "SYLT", "SLT" -> 's'; "TXXX", "TXX" -> 't'; else -> null }
            if (kind == null || size > MB) { p.skip(size); continue }
            var data = p.bytes(size.toInt())
            var skip = 0
            var packed = false
            if (version == 3) {
                if (flags and 0x40 != 0) continue                                          // encrypted
                packed = flags and 0x80 != 0
                if (packed) skip += 4
                if (flags and 0x20 != 0) skip += 1
            } else if (version == 4) {
                if (flags and 0x04 != 0) continue
                packed = flags and 0x08 != 0
                if (flags and 0x02 != 0 || tagFlags and 0x80 != 0) data = joined(data)
                if (flags and 0x40 != 0) skip += 1
                if (flags and 0x01 != 0) skip += 4
            }
            if (skip > data.size) continue
            data = data.copyOfRange(skip, data.size)
            if (packed) data = InflaterInputStream(data.inputStream()).use { s -> ByteArray(MB.toInt()).let { b -> var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) } }
            if (data.isNotEmpty()) when (kind) {
                'u' -> Strings(data, 0).run { at = 4; next(); found += next() }
                't' -> Strings(data, 0).run { at = 1; if (named(next())) found += next() }
                's' -> timed(data)
            }
        }
    }

    /** Version 4 stores sizes in 7-bit bytes, but some programs wrote normal ones. The right size leads to another frame. */
    private fun size4(p: Source, written: Long): Long {
        val good = safe(written)
        if (good == written) return good
        if (written and 0x80808080 != 0L) return written
        if (p !is Span) return good
        fun fits(n: Long) = p.at + n == p.end || p.at + n < p.end && load(p.at + n, 1)[0].toInt().let { it == 0 || it in 'A'.code..'Z'.code }
        return if (!fits(good) && fits(written)) written else good
    }

    private fun safe(n: Long) = n and 127 or (n shr 8 and 127 shl 7) or (n shr 16 and 127 shl 14) or (n shr 24 and 127 shl 21)

    /** Drops the zero that was put after every FF. */
    private fun joined(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) { out.write(b[i].toInt()); if (b[i] == (-1).toByte() && i + 1 < b.size && b[i + 1].toInt() == 0) i++; i++ }
        return out.toByteArray()
    }

    /** Texts in a frame, one after the other, each closed by a zero. */
    private inner class Strings(val b: ByteArray, encodingAt: Int) {
        private val encoding = b[encodingAt].toInt()
        private var wide = Charsets.UTF_16LE
        var at = 0

        fun next(): String {
            val from = at
            val step = if (encoding == 1 || encoding == 2) 2 else 1
            while (at + step <= b.size && (b[at].toInt() != 0 || step == 2 && b[at + 1].toInt() != 0)) at += step
            var start = minOf(from, b.size)
            val end = minOf(at, b.size)
            at += step
            if (encoding == 1 && end - start >= 2) {
                val mark = b[start].toInt() and 255 shl 8 or (b[start + 1].toInt() and 255)
                if (mark == 0xFFFE) { wide = Charsets.UTF_16LE; start += 2 } else if (mark == 0xFEFF) { wide = Charsets.UTF_16BE; start += 2 }
            }
            return when (encoding) {
                1 -> String(b, start, end - start, wide)
                2 -> String(b, start, end - start, Charsets.UTF_16BE)
                3 -> String(b, start, end - start, Charsets.UTF_8)
                else -> decode(b.copyOfRange(start, end), old)
            }
        }
    }

    /** ID3's own timed lyrics, by line or by syllable, turned into LRC. */
    private fun timed(b: ByteArray) {
        if (b.size < 7 || b[4].toInt() != 2 || b[5].toInt() !in 0..2) return               // only milliseconds, only sung or spoken text
        val s = Strings(b, 0)
        s.at = 6
        s.next()
        val parts = ArrayList<Pair<Long, String>>()
        while (s.at < b.size) {
            val text = s.next()
            if (s.at + 4 > b.size) break
            parts += Memory(b, s.at).big(4) to text
            s.at += 4
        }
        val broken = parts.any { it.second.startsWith('\n') || it.second.endsWith('\n') }   // then the line breaks are marked, and these are syllables
        found += buildString {
            var fresh = true
            for ((ms, text) in parts) {
                if (!broken || fresh || text.startsWith('\n')) append('\n').append(stamp(ms, '[', ']')) else append(stamp(ms, '<', '>'))
                append(text.trim('\n', '\r'))
                fresh = text.endsWith('\n')
            }
        }
    }

    private fun stamp(ms: Long, open: Char, close: Char) = "%c%02d:%02d.%03d%c".format(java.util.Locale.ROOT, open, ms / 60_000, ms / 1000 % 60, ms % 1000, close)

    // ---- FLAC, Ogg and Opus: named comments

    private fun flac(p: Span) {
        while (p.left > 4) {
            val type = p.big(1).toInt()
            val block = p.part(p.big(3))
            if (type and 127 == 4) return comments(block)
            if (type and 128 != 0) return
        }
    }

    private fun comments(p: Source) {
        p.skip(p.little(4))
        repeat(minOf(p.little(4), 10_000).toInt()) {
            val size = p.little(4)
            val head = p.bytes(minOf(size, 32).toInt())
            val cut = head.indexOf('='.code.toByte())
            val rest = size - head.size
            if (cut > 0 && rest < MB && named(String(head, 0, cut, Charsets.ISO_8859_1))) found += String(head.copyOfRange(cut + 1, head.size) + p.bytes(rest.toInt()), Charsets.UTF_8)
            else p.skip(rest)
        }
    }

    /** The comments are the second packet. A picture among them can spread it over many pages. */
    private fun ogg(start: Long) {
        val spans = ArrayList<Span>()
        var at = start
        var packet = 0
        var stream: Long? = null
        while (packet < 2 && spans.size < 5000) {
            val p = Span(at, file.size())
            if (p.text(4) != "OggS") return
            p.skip(10)
            val serial = p.little(4)
            p.skip(8)
            val sizes = p.bytes(p.big(1).toInt()).map { it.toInt() and 255 }
            at = p.at + sizes.sum()
            if (stream == null) stream = serial
            if (serial != stream) continue
            var from = p.at
            var to = from
            for (n in sizes) {
                to += n
                if (n == 255) continue
                if (packet == 1) spans += Span(from, to)
                from = to
                if (++packet == 2) break
            }
            if (packet == 1 && to > from) spans += Span(from, to)
        }
        val p = object : Source() {
            override val left get() = spans.sumOf { it.left }
            override fun bytes(n: Int): ByteArray {
                val out = ByteArrayOutputStream(n)
                for (s in spans) if (out.size() < n && s.left > 0) out.write(s.bytes(minOf(s.left, (n - out.size()).toLong()).toInt()))
                if (out.size() < n) throw EOFException()
                return out.toByteArray()
            }
            override fun skip(n: Long) { check(n); var rest = n; for (s in spans) { val k = minOf(rest, s.left); s.skip(k); rest -= k } }
        }
        val head = p.text(4)
        when {
            head == "Opus" -> { p.skip(4); comments(p) }                                   // OpusTags
            head.startsWith("\u0003vor") -> { p.skip(3); comments(p) }                     // 3, vorbis
            head[0].code and 127 == 4 -> comments(p)                                       // a FLAC block inside Ogg
        }
    }

    // ---- WAV and AIFF: an ID3 tag in a chunk

    private fun chunks(p: Span, little: Boolean) {
        while (p.left > 8) {
            val name = p.text(4)
            val size = if (little) p.little(4) else p.big(4)
            if (name.equals("id3 ", true)) { id3(p.part(minOf(size, p.left))); return }
            p.skip(minOf(size + (size and 1), p.left))
        }
    }

    // ---- M4A: boxes in boxes

    private fun mp4(p: Span, inside: String) {
        var name = ""
        while (p.left >= 8) {
            val size = p.big(4)
            val type = p.text(4)
            val box = p.part(when (size) { 0L -> p.left; 1L -> p.big(8) - 16; else -> size - 8 })
            when (inside + type) {
                "moov", "udta", "ilst", "\u00A9lyr", "----" -> mp4(box, if (type == "\u00A9lyr" || type == "----") "$type/" else "")
                "meta" -> { if (magic(box.at + 4, 4) != "hdlr") box.skip(4); mp4(box, "") }
                "----/name" -> { box.skip(4); name = box.text(minOf(box.left, 100).toInt()) }
                "\u00A9lyr/data", "----/data" -> if ((inside != "----/" || named(name)) && box.left in 9..MB) {
                    val kind = box.big(4)
                    box.skip(4)
                    found += String(box.bytes(box.left.toInt()), if (kind == 2L) Charsets.UTF_16BE else Charsets.UTF_8)
                }
            }
        }
    }

    companion object {
        private const val MB = 1_048_576L
        private val names = setOf("lyrics", "syncedlyrics", "unsyncedlyrics", "synchronizedlyrics", "unsynchronizedlyrics", "synchronisedlyrics", "unsynchronisedlyrics", "lrc", "uslt", "sylt")
        private val withLanguage = Regex("lyrics[^a-z][a-z]{3}")                           // ffmpeg turns an MP3's lyrics into "lyrics-eng" or "USLT"
        private fun named(s: String) = s.lowercase().let { l -> l.filter { it in 'a'..'z' } in names || withLanguage.matches(l) }

        /** Text of unknown origin: Unicode when it is valid, otherwise [old]. */
        fun decode(b: ByteArray, old: Charset): String {
            fun starts(vararg v: Int) = b.size >= v.size && v.indices.all { b[it].toInt() and 255 == v[it] }
            if (starts(0xFF, 0xFE)) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
            if (starts(0xFE, 0xFF)) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
            val from = if (starts(0xEF, 0xBB, 0xBF)) 3 else 0
            return try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b, from, b.size - from)).toString() } catch (_: CharacterCodingException) { String(b, old) }
        }
    }
}
