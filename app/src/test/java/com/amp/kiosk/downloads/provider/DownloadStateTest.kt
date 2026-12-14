package com.amp.kiosk.downloads.provider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStateTest {

    @Test
    fun happyPathTransitionsAreAllowed() {
        assertTrue(DownloadState.IDLE.canTransitionTo(DownloadState.RESOLVING))
        assertTrue(DownloadState.QUEUED.canTransitionTo(DownloadState.RESOLVING))
        assertTrue(DownloadState.RESOLVING.canTransitionTo(DownloadState.CHECKING))
        assertTrue(DownloadState.CHECKING.canTransitionTo(DownloadState.DOWNLOADING))
        assertTrue(DownloadState.CHECKING.canTransitionTo(DownloadState.QUEUED))
        assertTrue(DownloadState.QUEUED.canTransitionTo(DownloadState.DOWNLOADING))
        assertTrue(DownloadState.DOWNLOADING.canTransitionTo(DownloadState.PROCESSING))
        assertTrue(DownloadState.PROCESSING.canTransitionTo(DownloadState.COMPLETED))
    }

    @Test
    fun anyActiveStateCanFailOrCancel() {
        for (state in listOf(
            DownloadState.RESOLVING,
            DownloadState.CHECKING,
            DownloadState.QUEUED,
            DownloadState.DOWNLOADING,
            DownloadState.PROCESSING
        )) {
            assertTrue("$state -> FAILED", state.canTransitionTo(DownloadState.FAILED))
            assertTrue("$state -> CANCELLED", state.canTransitionTo(DownloadState.CANCELLED))
        }
    }

    @Test
    fun terminalStatesAbsorbAllTransitions() {
        for (terminal in listOf(
            DownloadState.COMPLETED,
            DownloadState.FAILED,
            DownloadState.CANCELLED
        )) {
            for (next in DownloadState.entries) {
                assertFalse("$terminal -> $next", terminal.canTransitionTo(next))
            }
        }
    }

    @Test
    fun backwardsAndSkippedTransitionsAreRejected() {
        assertFalse(DownloadState.RESOLVING.canTransitionTo(DownloadState.COMPLETED))
        assertFalse(DownloadState.DOWNLOADING.canTransitionTo(DownloadState.RESOLVING))
        assertFalse(DownloadState.PROCESSING.canTransitionTo(DownloadState.DOWNLOADING))
        assertFalse(DownloadState.IDLE.canTransitionTo(DownloadState.DOWNLOADING))
        assertFalse(DownloadState.IDLE.canTransitionTo(DownloadState.COMPLETED))
    }

    @Test
    fun activeAndTerminalFlags() {
        assertFalse(DownloadState.IDLE.isActive)
        assertTrue(DownloadState.QUEUED.isActive)
        assertTrue(DownloadState.DOWNLOADING.isActive)
        assertFalse(DownloadState.IDLE.isTerminal)
        assertTrue(DownloadState.COMPLETED.isTerminal)
        assertTrue(DownloadState.FAILED.isTerminal)
        assertTrue(DownloadState.CANCELLED.isTerminal)
    }
}
