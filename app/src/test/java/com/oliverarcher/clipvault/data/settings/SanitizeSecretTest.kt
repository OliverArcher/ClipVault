package com.oliverarcher.clipvault.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SanitizeSecretTest {

    @Test
    fun removesZeroWidthAndControlCharacters_keepsNormalSpaces() {
        val raw = "\uFEFF  my\u200B pass\u200Dword\u00A0\n"
        assertEquals("my password", sanitizeSecret(raw))
    }
}
