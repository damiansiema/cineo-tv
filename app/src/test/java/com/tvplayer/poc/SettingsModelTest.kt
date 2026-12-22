package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsModelTest {
    @Test fun tvGetsQrCodes() {
        assertEquals(LinkMode.QR, linkMode(isTelevision = true, hasLeanback = false, hasTouch = true))
        assertEquals(LinkMode.QR, linkMode(isTelevision = false, hasLeanback = true, hasTouch = false))
        assertEquals(LinkMode.QR, linkMode(isTelevision = false, hasLeanback = false, hasTouch = false))
    }

    @Test fun touchDevicesGetButtons() {
        assertEquals(LinkMode.BUTTON, linkMode(isTelevision = false, hasLeanback = false, hasTouch = true))
    }

    @Test fun shortUrlDropsSchemeAndSlash() {
        assertEquals("discord.gg/pV8gB32J6y", shortUrl("https://discord.gg/pV8gB32J6y"))
        assertEquals("cineo-tv.pages.dev", shortUrl("https://www.cineo-tv.pages.dev/"))
    }

    @Test fun categoriesInOrder() {
        assertEquals(
            listOf("Konto Cineo", "Dostawcy", "TorBox", "Motywy", "Napisy", "Odtwarzacz", "Aplikacja", "Wesprzyj projekt"),
            SettingsCategory.entries.map { it.title },
        )
    }
}
