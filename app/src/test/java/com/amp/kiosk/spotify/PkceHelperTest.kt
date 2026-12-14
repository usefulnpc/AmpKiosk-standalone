package com.amp.kiosk.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceHelperTest {

    @Test
    fun verifierUsesOnlyPkceSafeCharacters() {
        val verifier = PkceHelper.generateCodeVerifier()

        assertEquals(64, verifier.length)
        assertTrue(verifier.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test
    fun challengeMatchesRfc7636Example() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"

        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            PkceHelper.generateCodeChallenge(verifier)
        )
    }

    @Test
    fun base64UrlEncodingIsUnpaddedAndUrlSafe() {
        assertEquals("-_8", PkceHelper.base64UrlNoPad(byteArrayOf(0xFB.toByte(), 0xFF.toByte())))
    }
}
