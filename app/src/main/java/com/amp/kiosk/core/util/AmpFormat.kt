package com.amp.kiosk.core.util

import android.content.Context
import android.text.format.Formatter
import java.util.Locale
import java.util.concurrent.TimeUnit

object AmpFormat {

    fun duration(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(safe)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
        }
    }

    fun fileSize(context: Context, bytes: Long): String =
        Formatter.formatShortFileSize(context, bytes)

    fun count(value: Int): String = value.toString()
}
