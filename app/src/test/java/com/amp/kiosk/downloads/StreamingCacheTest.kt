package com.amp.kiosk.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class StreamingCacheTest {
    @Test
    fun evictsOldestAfterTwoSongsAndLeavesDownloadsUntouched() {
        val root = createTempDirectory("amp_ind_test").toFile()
        try {
            val cache = StreamingCacheManager(File(root, "cache"), maxCachedSongs = 2)
            val downloads = File(root, "AmpDownloads").apply { mkdirs() }
            val saved = File(downloads, "manual.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }

            val f1 = cache.putCachedTrack("s1.mp3", byteArrayOf(1))
            f1.setLastModified(1000L)
            val f2 = cache.putCachedTrack("s2.mp3", byteArrayOf(2))
            f2.setLastModified(2000L)
            val f3 = cache.putCachedTrack("s3.mp3", byteArrayOf(3))
            f3.setLastModified(3000L)

            assertFalse(f1.exists())
            assertTrue(f2.exists())
            assertTrue(f3.exists())
            assertEquals(2, cache.cachedFiles().size)
            assertTrue(saved.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
