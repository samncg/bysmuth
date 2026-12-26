package app.bysmuth.spotify

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickTest {
    private fun song(title: String, by: String = "The Band", s: Int = 200) = Wanted(title, by, "Album", s * 1000L)
    private fun answer(title: String, s: Double, synced: String? = null, plain: String? = null, by: String = "The Band", silent: Boolean = false) =
        JSONObject().put("trackName", title).put("artistName", by).put("duration", s).put("instrumental", silent).put("syncedLyrics", synced ?: JSONObject.NULL).put("plainLyrics", plain ?: JSONObject.NULL)

    @Test fun `what gets added to titles is ignored`() {
        assertEquals("Song", Pick.bare("Song (Official Visualizer)"))
        assertEquals("Song", Pick.bare("Song [Official Music Video] (HD)"))
        assertEquals("Song", Pick.bare("Song (feat. Somebody)"))
        assertEquals("Song", Pick.bare("Song - 2011 Remaster"))
        assertEquals("Song", Pick.bare("Song [with Friends] - Radio Edit"))
        assertEquals("Up - Down", Pick.bare("Up - Down"))
        assertEquals("(I Can't) Wait", Pick.bare("(I Can't) Wait"))
        assertEquals("(feat. Nobody)", Pick.bare("(feat. Nobody)"))
    }

    @Test fun `times are only used for a recording of the same length`() {
        val far = answer("Song", 225.0, "[00:01.00]far", "far")
        val near = answer("Söng", 201.5, "[00:01.00]near", "near")
        assertEquals(Words("[00:01.00]near"), Pick.best(song("Song (feat. X)"), listOf(far, near)))
        assertEquals(Words("far"), Pick.best(song("Song"), listOf(far)))
        assertEquals(Words(null), Pick.best(song("Song"), listOf(answer("Song", 300.0, "[00:01.00]other", "other"))))
    }

    @Test fun `an artist hidden in the title is found`() {
        fun guess(title: String, by: String?) = Wanted.guesses(title, by, "", 1).map { "${it.artist}: ${it.title}" }
        assertEquals(listOf("The Band: Song"), guess("Song", "The Band"))
        assertEquals(listOf("The Band: Song"), guess("Song", "The Band - Topic"))
        assertEquals(listOf("The Band: Song"), guess("The Band - Song", "the band"))
        assertEquals(listOf("The Band: Song - Live"), guess("The Band - Song - Live", null))
        assertEquals(listOf("SomeChannel: The Band - Song", "The Band: Song"), guess("The Band - Song", "SomeChannel"))
        assertEquals(emptyList<String>(), guess("VID_1234", null))
        assertEquals(listOf("The Band", "The Band", "The Band", "The Lefts"), listOf("The Band; Other", "The Band, Other", "The Band feat. Other", "The Lefts").map(Pick::first))
    }

    @Test fun `other songs and other artists don't count`() {
        assertEquals(Words(null), Pick.best(song("Song"), listOf(answer("Song Two", 200.0, "[00:01.00]a"), answer("Song", 200.0, "[00:01.00]b", by = "Somebody"))))
        assertEquals(Words("[00:01.00]c"), Pick.best(song("Song"), listOf(answer("Song", 200.0, "[00:01.00]c", by = "The Band, Somebody"))))
    }

    @Test fun `a song without singing says so`() {
        assertEquals(Words(null, true), Pick.best(song("Song"), listOf(answer("Song", 199.0, silent = true))))
        assertEquals(Words(null), Pick.best(song("Song"), emptyList()))
    }

    private val file = """
        version: "1.0"
        metadata:
          title: One
        lines:
        - text: "la \"li\" "
          start_ms: 61005
          end_ms: 62500
          words:
          - text: "la "
            start_ms: 61005
            end_ms: 61500
          - text: "\"li\" "
            start_ms: 61600
            end_ms: 62500
        - text: lo
          start_ms: 63000
          end_ms: 64000
          words:
          - text: lo
            start_ms: 63000
            end_ms: 64000
    """.trimIndent()

    @Test fun `every word keeps its time`() {
        assertEquals("[01:01.005]<01:01.005>la <01:01.500><01:01.600>\"li\" <01:02.500>\n[01:03.000]<01:03.000>lo<01:04.000>", Pick.everyWord(file))
        val o = answer("Song", 200.0, "[01:01.00]la").put("hasWordSync", true).put("lyricsfile", file)
        assertEquals(Pick.everyWord(file), Pick.words(o).text)
    }

    @Test fun `an unexpected file falls back to whole lines`() {
        assertNull(Pick.everyWord(file.replace("text: lo", "text: |")))
        assertNull(Pick.everyWord("something else"))
        assertEquals("[01:01.00]la", Pick.words(answer("Song", 200.0, "[01:01.00]la").put("hasWordSync", true).put("lyricsfile", "?")).text)
    }
}
