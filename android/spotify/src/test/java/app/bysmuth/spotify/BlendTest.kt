package app.bysmuth.spotify

import org.junit.Assert.assertEquals
import org.junit.Test

class BlendTest {
    private fun song(title: String, artist: String) = Similar.Song("$artist $title", title, artist, "")

    @Test fun `lists take turns, and a short one just ends`() {
        assertEquals(listOf(1, 10, 2, 20, 3), Blend.turns(listOf(listOf(1, 2, 3), listOf(10, 20), emptyList())))
        assertEquals(emptyList<Int>(), Blend.turns(emptyList<List<Int>>()))
    }

    @Test fun `a song comes once, whatever is added to its title`() {
        val all = Blend.turns(listOf(listOf(song("One", "A"), song("One (Remastered)", "A feat. B"), song("Two", "A"))), emptyList(), 5, 50)
        assertEquals(listOf("One", "Two"), all.map { it.title })
    }

    @Test fun `no artist fills the list, and the songs it began with stay out`() {
        val all = Blend.turns(listOf(listOf(song("One", "A"), song("Two", "A"), song("Three", "A"), song("Four", "Á"), song("Five", "C"))), listOf("one" to "a"), 2, 50)
        assertEquals(listOf("Two", "Three", "Five"), all.map { it.title })
        assertEquals(1, Blend.turns(listOf(listOf(song("Two", "A"), song("Five", "C"))), emptyList(), 2, 1).size)
    }

    @Test fun `whoever is on most songs comes first, and the artist themself stays out`() {
        fun with(uri: String, vararg names: String) = Track(uri, uri, "", "", null, 0, artists = names.map { Artist("spotify:artist:$it", it) })
        assertEquals(listOf("C", "B"), Blend.company(listOf(with("1", "A", "B"), with("2", "C", "a"), with("3", "A", "C"), with("1", "A", "B")), "A"))
    }
}
