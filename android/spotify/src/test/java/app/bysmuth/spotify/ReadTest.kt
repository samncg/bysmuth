package app.bysmuth.spotify

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadTest {
    private val song = """{"uri":"spotify:track:1","name":"One","duration_ms":61000,"artists":[{"name":"A"},{"name":"B"}],"album":{"name":"First","images":[{"url":"big"},{"url":"middle"},{"url":"tiny"}]}}"""

    @Test fun `a playlist's rows keep their place, and withdrawn ones leave a gap`() {
        val p = Read.page(JSONObject("""{"offset":50,"total":120,"items":[{"item":$song},{"item":null},null,{"track":$song},{"item":{"uri":"spotify:local:x","name":"Mine","is_local":true,"artists":null,"album":null}}]}"""), Read::entry)
        assertEquals(listOf(50, 53, 54), p.items.map { it.place })
        assertEquals(55, p.next)
        assertEquals(120, p.total)
        assertEquals(Track("spotify:track:1", "One", "A, B", "First", "middle", 61_000, 50, lead = "A", cover = "big"), p.items[0])
        assertFalse(p.items[2].playable)
        assertEquals("", p.items[2].by)
    }

    @Test fun `the last part has no next`() {
        assertNull(Read.page(JSONObject("""{"offset":50,"total":51,"items":[{"item":$song}]}"""), Read::entry).next)
        assertNull(Read.page(JSONObject("""{"offset":50,"total":90,"items":[]}"""), Read::entry).next)            // never asks for the same part forever
        assertTrue(Read.page(JSONObject("{}"), Read::entry).items.isEmpty())
    }

    @Test fun `playlists count their songs under either name, and may lack nearly everything`() {
        val a = Read.playlist(JSONObject("""{"uri":"spotify:playlist:7","name":"Mix","owner":{"display_name":"Me"},"images":[{"url":"big"},{"url":"middle"},{"url":"tiny"}],"items":{"total":12}}"""), 0)!!
        assertEquals(Shelf("spotify:playlist:7", "Mix", "Me", "middle", Shelf.Kind.Playlist, 12, "big"), a)
        assertEquals("7", a.id)
        val b = Read.playlist(JSONObject("""{"uri":"spotify:playlist:8","name":null,"owner":{"display_name":null},"images":null,"tracks":{"total":3}}"""), 0)!!
        assertEquals(Shelf("spotify:playlist:8", "Playlist", "", null, Shelf.Kind.Playlist, 3), b)
        assertNull(Read.playlist(JSONObject("{}"), 0))
    }

    @Test fun `artists are known by name, and those with a page can be opened`() {
        val t = Read.track(JSONObject("""{"uri":"spotify:track:4","name":"Four","artists":[{"name":"A","uri":"spotify:artist:a"},{"name":"B"}]}"""), -1)!!
        assertEquals("A, B", t.by); assertEquals("A", t.lead); assertEquals(listOf(Artist("spotify:artist:a", "A")), t.artists)
        val a = Read.artist(JSONObject("""{"uri":"spotify:artist:a","name":"A","images":[{"url":"big"},{"url":"middle"},{"url":"tiny"}]}"""), 0)!!
        assertEquals(Shelf("spotify:artist:a", "A", "", "middle", Shelf.Kind.Artist, cover = "big"), a)
        assertEquals("2021", Read.album(JSONObject("""{"uri":"spotify:album:5","name":"Five","release_date":"2021-04-23"}"""), 0)!!.year)
    }

    @Test fun `an album's tracks borrow its name and picture`() {
        val t = Read.track(JSONObject("""{"uri":"spotify:track:2","name":"Two","duration_ms":1000,"artists":[{"name":"A"}],"is_playable":false}"""), 1, "First", "cover")!!
        assertEquals("First", t.album); assertEquals("cover", t.picture); assertFalse(t.playable)
        val a = Read.album(JSONObject("""{"uri":"spotify:album:3","name":"First","artists":[{"name":"A"}],"total_tracks":9,"images":[]}"""), 0)!!
        assertEquals(Shelf("spotify:album:3", "First", "A", null, Shelf.Kind.Album, 9), a)
    }
}
