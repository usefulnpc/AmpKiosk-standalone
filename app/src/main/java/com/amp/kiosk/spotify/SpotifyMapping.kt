package com.amp.kiosk.spotify

import com.amp.kiosk.data.model.Track

/**
 * Maps a Spotify result to the app's common track model so lists, playback
 * state and artwork loading can be shared with the local library.
 */
fun SpotifyTrack.toTrack(): Track = Track(
    id = -1L,
    title = name,
    artist = artists,
    album = album,
    albumId = -1L,
    durationMs = durationMs,
    dataPath = "",
    artworkUri = imageUrl,
    spotifyUri = uri
)
