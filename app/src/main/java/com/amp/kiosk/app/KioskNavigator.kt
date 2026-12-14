package com.amp.kiosk.app

import com.amp.kiosk.data.model.Album

/** Navigation contract implemented by MainActivity and used by screens. */
interface KioskNavigator {
    fun openDestination(menuId: Int)
    fun openAlbum(album: Album)
    fun openArtist(artistName: String)
    fun openPlayer()
    fun openSettings()
    fun requestAudioAccess()
}
