package com.amp.kiosk.data.repository

import com.amp.kiosk.data.model.Album
import com.amp.kiosk.data.model.Artist
import com.amp.kiosk.data.model.Track
import java.text.Normalizer
import java.util.Locale

data class LocalSearchResults(
    val songs: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList()
) {
    val isEmpty: Boolean get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty()
    val totalCount: Int get() = songs.size + albums.size + artists.size
}

/**
 * Deterministic, unit-testable local search.
 *
 * Matching is accent/case insensitive and requires every query token to
 * appear somewhere in the searchable text. Results are ranked so exact and
 * prefix title matches win over incidental album/artist matches.
 */
object SearchEngine {

    fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return decomposed
            .replace(DIACRITICS, "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun searchLocal(
        query: String,
        tracks: List<Track>,
        albums: List<Album>,
        artists: List<Artist>,
        songLimit: Int = 80
    ): LocalSearchResults {
        val normalized = normalize(query)
        if (normalized.isBlank()) return LocalSearchResults()
        val tokens = normalized.split(' ').filter { it.isNotBlank() }

        val songs = tracks.asSequence()
            .mapNotNull { track -> scoreTrack(track, normalized, tokens)?.let { it.first to track } }
            .sortedWith(
                compareByDescending<Pair<Int, Track>> { it.first }
                    .thenBy { it.second.title.lowercase(Locale.ROOT) }
                    .thenBy { it.second.artist.lowercase(Locale.ROOT) }
            )
            .map { it.second }
            .distinctBy { it.stableKey }
            .take(songLimit)
            .toList()

        val albumResults = albums.asSequence()
            .mapNotNull { album -> scoreAlbum(album, normalized, tokens)?.let { it.first to album } }
            .sortedWith(
                compareByDescending<Pair<Int, Album>> { it.first }
                    .thenBy { it.second.name.lowercase(Locale.ROOT) }
            )
            .map { it.second }
            .distinctBy { it.id to it.name }
            .take(30)
            .toList()

        val artistResults = artists.asSequence()
            .mapNotNull { artist -> scoreArtist(artist, normalized, tokens)?.let { it.first to artist } }
            .sortedWith(
                compareByDescending<Pair<Int, Artist>> { it.first }
                    .thenBy { it.second.name.lowercase(Locale.ROOT) }
            )
            .map { it.second }
            .distinctBy { it.name.lowercase(Locale.ROOT) }
            .take(30)
            .toList()

        return LocalSearchResults(songs, albumResults, artistResults)
    }

    private fun scoreTrack(track: Track, query: String, tokens: List<String>): Pair<Int, Track>? {
        val title = normalize(track.title)
        val artist = normalize(track.artist)
        val album = normalize(track.album)
        val haystack = "$title $artist $album"
        if (!tokens.all { haystack.contains(it) }) return null

        var score = 0
        score += titleScore(title, query)
        score += fieldScore(artist, query, exact = 340, prefix = 260, contains = 160)
        score += fieldScore(album, query, exact = 150, prefix = 120, contains = 70)
        tokens.forEach { token ->
            if (title.contains(token)) score += 30
        }
        return score to track
    }

    private fun scoreAlbum(album: Album, query: String, tokens: List<String>): Pair<Int, Album>? {
        val name = normalize(album.name)
        val artist = normalize(album.artist)
        val haystack = "$name $artist"
        if (!tokens.all { haystack.contains(it) }) return null
        var score = fieldScore(name, query, exact = 1000, prefix = 760, contains = 480)
        score += fieldScore(artist, query, exact = 260, prefix = 190, contains = 110)
        return score to album
    }

    private fun scoreArtist(artist: Artist, query: String, tokens: List<String>): Pair<Int, Artist>? {
        val name = normalize(artist.name)
        if (!tokens.all { name.contains(it) }) return null
        return fieldScore(name, query, exact = 1000, prefix = 760, contains = 480) to artist
    }

    private fun titleScore(title: String, query: String): Int = when {
        title == query -> 1400
        title.startsWith(query) -> 1050
        title.startsWithWord(query) -> 850
        title.contains(query) -> 580
        else -> 0
    }

    private fun fieldScore(
        value: String,
        query: String,
        exact: Int,
        prefix: Int,
        contains: Int
    ): Int = when {
        value == query -> exact
        value.startsWith(query) -> prefix
        value.contains(query) -> contains
        else -> 0
    }

    private fun String.startsWithWord(query: String): Boolean =
        split(' ').any { it.startsWith(query) }

    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
}
