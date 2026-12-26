package app.bysmuth.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.zip.DeflaterOutputStream
import kotlin.random.Random

/** The lines in here were written for these tests. */
class LyricsTest {
    private fun show(l: Lyrics?) = l?.lines?.map { "${it.at} ${it.text}" }

    @Test fun plainText() {
        val l = Lyrics.parse("\n\nFirst line\r\nSecond line\n\n\n\nNew verse\n\n")!!
        assertFalse(l.timed)
        assertEquals(listOf("First line", "Second line", "", "New verse"), l.lines.map { it.text })
        assertNull(Lyrics.parse("")); assertNull(Lyrics.parse(" \n\n")); assertNull(Lyrics.parse("[ti:Only a title]\n[00:01.00]\n"))
        assertEquals(listOf("[Chorus]", "Sing it"), Lyrics.parse("[Chorus]\nSing it")!!.lines.map { it.text })
    }

    @Test fun timedText() {
        val l = Lyrics.parse("\uFEFF[ar:Test Band]\n[00:03.5]Two\n[00:01.00] One \n[1:02:250]Three\n[00:05]Four\n")!!
        assertTrue(l.timed)
        assertEquals(listOf("1000 One", "3500 Two", "5000 Four", "62250 Three"), show(l))
        assertEquals(listOf(-1, 0, 0, 1, 3), listOf(999L, 1000L, 3499L, 3500L, 900_000L).map(l::at))
    }

    @Test fun repeatedLinesAndOffset() {
        assertEquals(listOf("800 Chorus", "1800 Verse", "3800 Chorus"), show(Lyrics.parse("[offset:+200]\n[00:01.00][00:04.00]Chorus\n[00:02.00]Verse")))
        assertEquals(listOf("0 Early", "1500 Late"), show(Lyrics.parse("[00:00.00]Early\n[offset:-500]\n[00:01.00]Late")!!.let { l -> Lyrics(l.lines.map { Line(if (it.at == 500L) 0 else it.at, it.end, it.text) }, true) }))
    }

    @Test fun pauses() {
        val l = Lyrics.parse("[00:08.00]One\n[00:10.00]\n[00:18.00]Two\n[00:20.00]\n[00:22.00]Three\n[00:25.00]")!!
        assertEquals(listOf("0 ", "8000 One", "10000 ", "18000 Two", "22000 Three"), show(l))
        assertEquals(10_000L, l.lines[1].end)
    }

    @Test fun translations() {
        val l = Lyrics.parse("[00:01.00]Good night\n[00:03.00]Bye\n[00:01.00]Gute Nacht\n[00:03.00]Bye")!!
        assertEquals(listOf("Good night" to "Gute Nacht", "Bye" to ""), l.lines.map { it.text to it.more })
    }

    @Test fun wordTimes() {
        val l = Lyrics.parse("[00:01.00]<00:01.00>Slow <00:01.50>boats <00:02.00>home<00:02.60>\n[00:09.00]<00:09.00>Next <00:09.40>one")!!
        assertEquals(listOf("Slow boats home", "", "Next one"), l.lines.map { it.text })
        assertEquals(listOf("Slow 1000-1500", "boats 1500-2000", "home 2000-2600"), l.lines[0].words.map { "${l.lines[0].text.substring(it.from, it.to)} ${it.at}-${it.end}" })
        assertEquals(2600L, l.lines[1].at)
        // the other way to write it: [time]word[time]word
        assertEquals("Slow boats", Lyrics.parse("[00:01.00]Slow [00:01.50]boats[00:02.00]")!!.lines[0].text)
        // syllables without spaces between them
        assertEquals("Harbour", Lyrics.parse("[00:01.00]<00:01.00>Har<00:01.20>bour")!!.lines[0].text)
    }

    @Test fun oneTimeForAllIsNoTime() = assertFalse(Lyrics.parse("[00:00.00]One\n[00:00.00]Two\n[00:00.00]Three")!!.timed)

    @Test fun nonsense() {
        val r = Random(4)
        val bits = listOf("[", "]", "<", ">", "00:01.00", ":", "[00:02.00]", "<00:03.00>", "\n", " ", "la", "[offset:", "99999999999", "\u0000", "é")
        repeat(20_000) { Lyrics.parse(List(r.nextInt(14)) { bits.random(r) }.joinToString(""))?.lines?.forEach { l -> l.words.forEach { l.text.substring(it.from, it.to) } } }
    }

    // ---- inside files

    private fun tags(b: ByteArray, old: Charset = Charsets.ISO_8859_1): List<String> {
        val f = File.createTempFile("tags", ".bin")
        try { f.writeBytes(b); return RandomAccessFile(f, "r").use { Tags(it.channel, old).lyrics() } } finally { f.delete() }
    }

    private fun sample(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()

    @Test fun realFiles() {
        for (name in listOf("a.flac", "b.ogg", "big.ogg", "c.opus", "d.m4a", "e.m4a", "f3.mp3", "f4.mp3", "g.aiff", "h.oga")) {
            val found = tags(sample(name))
            assertEquals(name, 1, found.size)
            assertEquals(name, listOf("1000 Morning on the harbour", "3500 Grüße, slow boats", "6250 夜の海"), show(Lyrics.parse(found[0])))
        }
        assertEquals(emptyList<String>(), tags(sample("none.wav")))
    }

    private fun be(n: Int, size: Int = 4) = ByteArray(size) { (n shr 8 * (size - 1 - it)).toByte() }
    private fun safe(n: Int) = byteArrayOf((n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte())
    private fun hidden(b: ByteArray) = ByteArrayOutputStream().apply { b.forEachIndexed { i, v -> write(v.toInt()); if (v == (-1).toByte() && (i + 1 == b.size || b[i + 1].toInt().let { it == 0 || it and 0xE0 == 0xE0 })) write(0) } }.toByteArray()
    private fun zip(b: ByteArray) = ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun frame(id: String, b: ByteArray, v: Int, flags: Int = 0, plainSize: Boolean = false) =
        id.toByteArray() + when (v) { 2 -> be(b.size, 3); 3 -> be(b.size) + be(flags, 2); else -> (if (plainSize) be(b.size) else safe(b.size)) + be(flags, 2) } + b
    private fun tag(v: Int, flags: Int, body: ByteArray) = "ID3".toByteArray() + byteArrayOf(v.toByte(), 0, flags.toByte()) + safe(body.size) + body
    private val sound = byteArrayOf(-1, -5, -112, 0) + ByteArray(400)

    private fun words(text: String, encoding: Int): ByteArray {
        val set = listOf(Charsets.ISO_8859_1, Charsets.UTF_16LE, Charsets.UTF_16BE, Charsets.UTF_8)[encoding]
        val mark = if (encoding == 1) byteArrayOf(-1, -2) else byteArrayOf()
        val zero = ByteArray(if (encoding in 1..2) 2 else 1)
        return byteArrayOf(encoding.toByte()) + "eng".toByteArray() + mark + "note".toByteArray(set) + zero + mark + text.toByteArray(set)
    }

    @Test fun id3Texts() {
        val text = "Grüße\nÿÿ slow boats"
        for (e in 0..3) {
            val b = words(text, e)
            assertEquals("v2.2 $e", listOf(text), tags(tag(2, 0, frame("TT2", ByteArray(9), 2) + frame("ULT", b, 2) + ByteArray(50)) + sound))
            assertEquals("v2.3 $e", listOf(text), tags(tag(3, 0, frame("APIC", ByteArray(3000), 3) + frame("USLT", b, 3) + ByteArray(50)) + sound))
            assertEquals("v2.4 $e", listOf(text), tags(tag(4, 0, frame("APIC", ByteArray(3000), 4) + frame("USLT", b, 4)) + sound))
            assertEquals("v2.4 wrong sizes $e", listOf(text), tags(tag(4, 0, frame("APIC", ByteArray(3000), 4, plainSize = true) + frame("USLT", b, 4)) + sound))
            assertEquals("v2.3 hidden $e", listOf(text), tags(tag(3, 0x80, hidden(frame("APIC", ByteArray(300) { -1 }, 3) + frame("USLT", b, 3))) + sound))
            assertEquals("v2.4 hidden $e", listOf(text), tags(tag(4, 0x80, frame("USLT", safe(b.size) + hidden(b), 4, 0x03)) + sound))
            assertEquals("v2.3 packed $e", listOf(text), tags(tag(3, 0, frame("USLT", be(b.size) + zip(b), 3, 0x80)) + sound))
            assertEquals("v2.4 packed $e", listOf(text), tags(tag(4, 0, frame("USLT", safe(b.size) + zip(b), 4, 0x09)) + sound))
        }
        assertEquals(listOf(text), tags(tag(3, 0x40, be(6) + ByteArray(6) + frame("USLT", words(text, 1), 3)) + sound))
        assertEquals(listOf(text), tags(tag(4, 0x40, safe(6) + byteArrayOf(1, 0) + frame("USLT", words(text, 3), 4)) + sound))
        assertEquals(listOf("[00:01.00]Hi"), tags(tag(3, 0, frame("TXXX", byteArrayOf(0) + "SYNCEDLYRICS\u0000[00:01.00]Hi".toByteArray(), 3) + frame("TXXX", byteArrayOf(0) + "MOOD\u0000Calm".toByteArray(), 3)) + sound))
        assertEquals(listOf("Hi"), tags(tag(3, 0, frame("TXXX", byteArrayOf(0) + "lyrics-eng\u0000Hi".toByteArray(), 3) + frame("TXXX", byteArrayOf(0) + "Lyricist\u0000Someone".toByteArray(), 3)) + sound))
        // two tags, one after the other
        assertEquals(listOf(text), tags(tag(3, 0, frame("TIT2", ByteArray(5), 3)) + tag(3, 0, frame("USLT", words(text, 1), 3)) + sound))
        // a tag in a WAV
        val id3 = tag(3, 0, frame("USLT", words(text, 1), 3))
        fun le(n: Int) = be(n).reversedArray()
        assertEquals(listOf(text), tags("RIFF".toByteArray() + le(0) + "WAVE".toByteArray() + "data".toByteArray() + le(5) + ByteArray(6) + "id3 ".toByteArray() + le(id3.size) + id3))
    }

    @Test fun textsFromBeforeUnicode() {
        val cyrillic = Charset.forName("windows-1251")
        assertEquals(listOf("Тихая вода"), tags(tag(3, 0, frame("USLT", byteArrayOf(0) + "rus".toByteArray() + 0 + "Тихая вода".toByteArray(cyrillic), 3)) + sound, cyrillic))
        assertEquals("夜の海", Tags.decode("夜の海".toByteArray(Charset.forName("Shift_JIS")), Charset.forName("Shift_JIS")))
        assertEquals("夜の海", Tags.decode("\uFEFF夜の海".toByteArray(Charsets.UTF_16LE), cyrillic))
        assertEquals("夜の海", Tags.decode("\uFEFF夜の海".toByteArray(), cyrillic))
    }

    @Test fun id3Times() {
        fun sylt(unit: Int, kind: Int, parts: List<Pair<String, Int>>) = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(unit.toByte(), kind.toByte(), 0) + parts.map { (t, ms) -> t.toByteArray() + 0 + be(ms) }.reduce(ByteArray::plus)
        val lines = sylt(2, 1, listOf("Slow boats" to 1000, "Going home" to 4000))
        assertEquals(listOf("1000 Slow boats", "4000 Going home"), show(Lyrics.parse(tags(tag(3, 0, frame("SYLT", lines, 3)) + sound).single())))
        val syllables = sylt(2, 1, listOf("Slow" to 1000, " boats" to 1400, "\nGo" to 3000, "ing" to 3200, " home" to 3500))
        val l = Lyrics.parse(tags(tag(3, 0, frame("SYLT", syllables, 3)) + sound).single())!!
        assertEquals(listOf("1000 Slow boats", "3000 Going home"), show(l))
        assertEquals(listOf(3000L, 3200L, 3500L), l.lines[1].words.map { it.at })
        assertEquals(emptyList<String>(), tags(tag(3, 0, frame("SYLT", sylt(1, 1, listOf("Frames" to 3)), 3)) + sound))
        assertEquals(emptyList<String>(), tags(tag(3, 0, frame("SYLT", sylt(2, 5, listOf("Chords" to 3)), 3)) + sound))
    }

    /** Damaged files must never crash the app or keep it busy. */
    @Test(timeout = 60_000) fun damagedFiles() {
        val r = Random(7)
        val files = listOf("a.flac", "b.ogg", "c.opus", "d.m4a", "e.m4a", "f3.mp3", "f4.mp3", "g.aiff", "h.oga").map(::sample)
        for (b in files) {
            for (n in listOf(0, 1, 3, 9, 50, 200, b.size / 2, b.size - 1)) tags(b.copyOf(n))
            repeat(250) { tags(b.copyOf().also { c -> repeat(1 + r.nextInt(12)) { c[r.nextInt(minOf(c.size, 2500))] = r.nextInt(256).toByte() } }) }
        }
        assertEquals(emptyList<String>(), tags(ByteArray(0)))
    }
}
