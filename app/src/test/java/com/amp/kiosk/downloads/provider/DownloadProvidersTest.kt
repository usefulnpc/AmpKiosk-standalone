package com.amp.kiosk.downloads.provider

import com.amp.kiosk.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadProvidersTest {

    private class FakeProvider(
        override val id: String,
        override val isAvailable: Boolean = true,
        private val supportsFn: (Track, String?) -> Boolean
    ) : DownloadProvider {
        override val nameRes: Int = 0
        override val descriptionRes: Int = 0

        override fun supports(track: Track, directUrl: String?): Boolean = supportsFn(track, directUrl)

        override suspend fun resolve(track: Track, directUrl: String?): ResolvedAudio =
            throw DownloadException(DownloadErrorKind.UNKNOWN, "fake")
    }

    private fun localTrack(path: String = "/music/song.mp3") = Track(
        id = 1L,
        title = "Song",
        artist = "Artist",
        album = "Album",
        albumId = 1L,
        durationMs = 1000L,
        dataPath = path
    )

    private fun spotifyTrack() = localTrack("").copy(spotifyUri = "spotify:track:abc123")

    @Test
    fun preferredProviderWinsWhenAvailableAndSupporting() {
        val first = FakeProvider("first", supportsFn = { _, _ -> true })
        val preferred = FakeProvider("preferred", supportsFn = { _, _ -> true })
        val selected = DownloadProviders.select(
            listOf(first, preferred), "preferred", localTrack(), null
        )
        assertEquals("preferred", selected?.id)
    }

    @Test
    fun unavailablePreferredProviderIsSkipped() {
        val unavailable = FakeProvider("spotiflyer-like", isAvailable = false, supportsFn = { _, _ -> true })
        val fallback = FakeProvider("local", supportsFn = { _, _ -> true })
        val selected = DownloadProviders.select(
            listOf(unavailable, fallback), "spotiflyer-like", spotifyTrack(), null
        )
        assertEquals("local", selected?.id)
    }

    @Test
    fun nonSupportingPreferredProviderFallsBackToFirstSupporting() {
        val preferred = FakeProvider("preferred", supportsFn = { _, _ -> false })
        val first = FakeProvider("first", supportsFn = { _, _ -> false })
        val second = FakeProvider("second", supportsFn = { _, _ -> true })
        val selected = DownloadProviders.select(
            listOf(preferred, first, second), "preferred", localTrack(), null
        )
        assertEquals("second", selected?.id)
    }

    @Test
    fun noSupportingProviderReturnsNull() {
        val providers = listOf(
            FakeProvider("a", supportsFn = { _, _ -> false }),
            FakeProvider("b", isAvailable = false, supportsFn = { _, _ -> true })
        )
        assertNull(DownloadProviders.select(providers, "a", localTrack(), null))
    }

    @Test
    fun resolveStoredIdCoercesUnavailableAndUnknownIds() {
        val providers = listOf(
            FakeProvider("dead", isAvailable = false, supportsFn = { _, _ -> true }),
            FakeProvider("local", supportsFn = { _, _ -> true }),
            FakeProvider("spotdl", supportsFn = { _, _ -> true })
        )
        assertEquals("local", DownloadProviders.resolveStoredId(providers, "dead"))
        assertEquals("local", DownloadProviders.resolveStoredId(providers, "missing"))
        assertEquals("local", DownloadProviders.resolveStoredId(providers, null))
        assertEquals("spotdl", DownloadProviders.resolveStoredId(providers, "spotdl"))
    }

    @Test
    fun realSpotiFlyerProviderIsUnavailableEvenForSpotifyTracks() {
        val provider = SpotiFlyerProvider()
        assertFalse(provider.isAvailable)
        assertTrue(provider.supports(spotifyTrack(), null))
        // Even when preferred, selection must skip it.
        val providers = listOf<DownloadProvider>(provider, DirectUrlProvider())
        assertNull(DownloadProviders.select(providers, "spotiflyer", spotifyTrack(), null))
        assertEquals(
            "direct_url",
            DownloadProviders.select(providers, "spotiflyer", spotifyTrack(), "https://x.test/a.mp3")?.id
        )
    }

    @Test
    fun realDirectUrlProviderSupportsExplicitAndEmbeddedUrls() {
        val provider = DirectUrlProvider()
        assertTrue(provider.supports(localTrack(), "https://x.test/a.mp3"))
        assertTrue(provider.supports(localTrack("https://x.test/b.mp3"), null))
        assertFalse(provider.supports(localTrack(), null))
        assertFalse(provider.supports(localTrack(), "ftp://x.test/a.mp3"))
    }

    @Test
    fun realLocalProviderSupportsOnlyExistingFiles() {
        val provider = LocalLibraryProvider()
        val temp = File.createTempFile("amp-test", ".mp3")
        try {
            assertTrue(provider.supports(localTrack(temp.absolutePath), null))
        } finally {
            temp.delete()
        }
        assertFalse(provider.supports(localTrack("/definitely/missing/song.mp3"), null))
        assertFalse(provider.supports(spotifyTrack(), null))
        assertFalse(provider.supports(localTrack("https://x.test/a.mp3"), null))
    }
}
