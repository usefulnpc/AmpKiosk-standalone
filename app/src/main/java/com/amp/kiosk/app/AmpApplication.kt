package com.amp.kiosk.app

import android.app.Application
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.playback.PlaybackController

class AmpApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Attach state only. The media service is connected after the first
        // frame so it no longer delays cold start.
        PlaybackController.attach(this)
        LibraryStore.init(this)
    }
}
