package code.name.monkey.retromusic.service

import code.name.monkey.retromusic.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueMatcherTest {

    @Test
    fun queueLookupMatchesSameSongIdWhenRestoredMetadataDiffers() {
        val restoredSong = song(albumArtist = "")
        val mediaStoreSong = song(albumArtist = "Various Tones")

        assertEquals(0, indexOfSongById(listOf(restoredSong), mediaStoreSong))
        assertTrue(containsSongById(listOf(restoredSong), mediaStoreSong))
    }

    @Test
    fun queueLookupDoesNotMatchDifferentSongIds() {
        val queuedSong = song(id = 1)
        val deletedSong = song(id = 2)

        assertEquals(-1, indexOfSongById(listOf(queuedSong), deletedSong))
        assertFalse(containsSongById(listOf(queuedSong), deletedSong))
    }

    private fun song(id: Long = 1, albumArtist: String = "Various Tones") = Song(
        id = id,
        title = "AA Bravo",
        trackNumber = 2,
        year = 2026,
        duration = 180_000,
        data = "/music/aa-bravo.mp3",
        dateModified = 1_764_000_000,
        albumId = 10,
        albumName = "Album Artist Album",
        artistId = 20,
        artistName = "AA Bravo Artist",
        composer = "",
        albumArtist = albumArtist
    )
}
