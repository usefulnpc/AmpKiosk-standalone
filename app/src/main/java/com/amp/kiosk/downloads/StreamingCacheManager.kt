package com.amp.kiosk.downloads

import java.io.File

/**
 * Bounded temporary streaming cache that retains at most [maxCachedSongs] files,
 * evicting oldest entries first without touching explicit downloads.
 */
class StreamingCacheManager(
    private val cacheDir: File,
    private val maxCachedSongs: Int = 2
) {
    init {
        cacheDir.mkdirs()
    }

    fun putCachedTrack(fileName: String, content: ByteArray): File {
        cacheDir.mkdirs()
        val target = File(cacheDir, fileName)
        target.writeBytes(content)
        target.setLastModified(System.currentTimeMillis())
        evictOverflow()
        return target
    }

    fun cachedFiles(): List<File> =
        cacheDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()

    private fun evictOverflow() {
        val files = cacheDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }.orEmpty()
        val excess = files.size - maxCachedSongs
        if (excess > 0) {
            files.take(excess).forEach { it.delete() }
        }
    }
}
