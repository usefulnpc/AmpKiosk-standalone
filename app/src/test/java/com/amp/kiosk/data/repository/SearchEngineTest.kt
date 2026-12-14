package com.amp.kiosk.data.repository

import com.amp.kiosk.data.model.Album
import com.amp.kiosk.data.model.Artist
import com.amp.kiosk.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineTest {

    @Test
    fun normalizeRemovesAccentsCaseAndExtraWhitespace() {
        assertEquals("beyonce knowles", SearchEngine.normalize("  Beyoncé   KNOWLES "))
    }

    @Test
    fun blankQueryReturnsNoResults() {
        val results = SearchEngine.searchLocal(
            query = "   ",
            tracks = listOf(track(1, "Hello", "Adele")),
            albums = emptyList(),
            artists = emptyList()
        )

        assertTrue(results.isEmpty)
    }

    @Test
    fun searchIgnoresAccentsInTrackFields() {
        val results = SearchEngine.searchLocal(
            query = "beyonce",
            tracks = listOf(track(1, "Halo", "Beyoncé")),
            albums = emptyList(),
            artists = emptyList()
        )

        assertEquals(listOf(1L), results.songs.map { it.id })
    }

    @Test
    fun everyTokenCanMatchAcrossDifferentFields() {
        val results = SearchEngine.searchLocal(
            query = "adele hello",
            tracks = listOf(track(1, "Hello", "Adele")),
            albums = emptyList(),
            artists = emptyList()
        )

        assertEquals(listOf(1L), results.songs.map { it.id })
    }

    @Test
    fun exactTitleOutranksPrefixAndArtistMatches() {
        val exact = track(1, "Hello", "Other")
        val prefix = track(2, "Hello Again", "Somebody")
        val artistMatch = track(3, "Unrelated", "Hello")

        val results = SearchEngine.searchLocal(
            query = "hello",
            tracks = listOf(artistMatch, prefix, exact),
            albums = emptyList(),
            artists = emptyList()
        )

        assertEquals(listOf(1L, 2L, 3L), results.songs.map { it.id })
    }

    @Test
    fun duplicateStableKeysAreCollapsed() {
        val results = SearchEngine.searchLocal(
            query = "hello",
            tracks = listOf(
                track(7, "Hello", "Adele"),
                track(7, "Hello", "Adele")
            ),
            albums = emptyList(),
            artists = emptyList()
        )

        assertEquals(1, results.songs.size)
    }

    @Test
    fun songLimitIsRespected() {
        val tracks = (1L..5L).map { track(it, "Hello $it", "Adele") }

        val results = SearchEngine.searchLocal(
            query = "hello",
            tracks = tracks,
            albums = emptyList(),
            artists = emptyList(),
            songLimit = 2
        )

        assertEquals(2, results.songs.size)
    }

    @Test
    fun albumsAndArtistsAreSearched() {
        val albumTrack = track(1, "Come Together", "The Beatles", "Abbey Road")
        val albums = listOf(Album(10, "Abbey Road", "The Beatles", listOf(albumTrack)))
        val artists = listOf(Artist("The Beatles", listOf(albumTrack)))

        val albumResults = SearchEngine.searchLocal("abbey", emptyList(), albums, artists)
        assertEquals(listOf("Abbey Road"), albumResults.albums.map { it.name })

        val artistResults = SearchEngine.searchLocal("beatles", emptyList(), albums, artists)
        assertEquals(listOf("The Beatles"), artistResults.artists.map { it.name })
    }

    @Test
    fun trackSameAsMatchesStableIdentity() {
        val original = track(3, "Hello", "Adele")
        val copy = original.copy(title = "Hello (Remastered)")
        val different = track(4, "Hello", "Adele")

        assertTrue(original.sameAs(copy))
        assertTrue(!original.sameAs(different))
    }

    private fun track(
        id: Long,
        title: String,
        artist: String = "Artist",
        album: String = "Album"
    ): Track = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumId = 1L,
        durationMs = 180_000L,
        dataPath = "/music/$id.mp3"
    )
}
