package app.bysmuth

import androidx.compose.ui.geometry.Rect
import app.bysmuth.library.Music
import app.bysmuth.library.Playlist
import app.bysmuth.library.Song
import app.bysmuth.library.entry

/** What the menus offer, and what happens then. */
class Actions(
    private val model: AppModel, private val music: Music, private val lists: List<Playlist>, private val overlay: Overlay,
    private val say: (String) -> Unit, private val open: (key: String) -> Unit,
) {
    fun forSong(s: Song, from: Rect, list: Playlist?, inAlbum: Boolean) = buildList {
        add(Choice(Icons.PlayNext, "Play next") { enqueue(listOf(s), true) })
        add(Choice(Icons.Queue, "Add to queue") { enqueue(listOf(s), false) })
        add(Choice(Icons.Plus, "Add to a playlist") { choosePlaylist(listOf(s), from) })
        if (!inAlbum) add(Choice(Icons.Disc, "Go to album") { open("a${s.albumId}") })
        if (list != null) add(Choice(Icons.Trash, "Remove from playlist") { model.playlists.remove(list.id, s) })
    }

    fun forPlaying(s: Song, from: Rect) = listOf(
        Choice(Icons.Plus, "Add to a playlist") { choosePlaylist(listOf(s), from) },
        Choice(Icons.Disc, "Go to album") { open("a${s.albumId}") },
        Choice(Icons.Shuffle, "Shuffle this album") { music.album(s.albumId)?.let { model.player.play(it.songs, it.songs.indices.random(), true) } },
        Choice(Icons.Equalizer, "Equalizer") { overlay.equalizer = true },
        cdChoice(model.cd.value, model::setCd),
    )

    fun forPage(d: Detail, from: Rect, edit: () -> Unit) = buildList {
        val l = d.list
        if (l != null) add(Choice(Icons.Plus, "Add songs") { overlay.sheet = Sheet("Add songs", "Save songs", picked = d.songs) { _, songs -> model.playlists.setEntries(l.id, songs.map { it.entry() } + l.entries.filter { music.find(it) == null }) } })
        if (l != null && d.songs.isNotEmpty()) add(Choice(Icons.Grip, "Edit songs", edit))
        if (l != null && !l.isFavorites) add(Choice(Icons.Pencil, "Rename") { overlay.sheet = Sheet("Rename playlist", "Rename", name = l.name) { name, _ -> if (name.isNotEmpty()) model.playlists.rename(l.id, name) } })
        if (d.songs.isNotEmpty()) {
            add(Choice(Icons.PlayNext, "Play next") { enqueue(d.songs, true) })
            add(Choice(Icons.Queue, "Add to queue") { enqueue(d.songs, false) })
        }
        if (l == null) add(Choice(Icons.Plus, "Add to a playlist") { choosePlaylist(d.songs, from) })
        if (l != null && !l.isFavorites) add(Choice(Icons.Trash, "Delete playlist") {
            overlay.sheet = Sheet("Delete “${l.name}”?", "Delete", "Its songs stay in your library.") { _, _ -> model.playlists.delete(l.id); say("Playlist deleted") }
        })
    }

    fun newPlaylist(songs: List<Song>, then: (Playlist) -> Unit = {}) {
        overlay.sheet = Sheet("New playlist", "Create", name = "", picked = songs) { name, picked ->
            val l = model.playlists.create(name.ifEmpty { "New playlist" }, picked)
            then(l)
            if (songs.isEmpty()) open(l.key) else say("Added to ${l.name}")
        }
    }

    private fun choosePlaylist(songs: List<Song>, from: Rect) {
        overlay.menu = Menu(listOf(Choice(Icons.Plus, "New playlist") { newPlaylist(songs) }) + lists.map { l ->
            Choice(if (l.isFavorites) Icons.Star else Icons.Queue, l.name) {
                val n = model.playlists.add(l.id, songs)
                say(if (n > 0) "Added to ${l.name}" else "Already in ${l.name}")
            }
        }, from)
    }

    private fun enqueue(songs: List<Song>, next: Boolean) {
        if (model.player.state.value.queue.isEmpty()) return model.player.play(songs, 0)
        model.player.add(songs, next)
        say(if (next) "Playing next" else "Added to the queue")
    }
}
