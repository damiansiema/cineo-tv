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
            listOf("Konto Cineo", "Dostawcy", "TorBox", "Wygląd", "Napisy", "Odtwarzacz", "Aplikacja", "Wesprzyj projekt"),
            SettingsCategory.entries.map { it.title },
        )
    }

    @Test fun savedThemeSurvivesTabRename() {
        // the tab is called "Wygląd" now, but the theme is still read from the same key and names
        assertEquals("theme", THEME_KEY)
        assertEquals(com.tvplayer.poc.ui.AppTheme.OLED, storedTheme("OLED"))
        assertEquals(com.tvplayer.poc.ui.AppTheme.CLASSIC, storedTheme("CLASSIC"))
        assertEquals(com.tvplayer.poc.ui.AppTheme.CINEMA, storedTheme(null))
        assertEquals(com.tvplayer.poc.ui.AppTheme.CINEMA, storedTheme("???"))
    }

    @Test fun navigationDefaultsToSide() {
        // never chosen (no saved value) -> the top island; a hand-picked "Boczna" stays
        assertEquals(NavPosition.TOP, storedNavPosition(null))
        assertEquals(NavPosition.TOP, storedNavPosition("x"))
        assertEquals(NavPosition.SIDE, storedNavPosition("SIDE"))
        assertEquals(NavPosition.TOP, storedNavPosition("TOP"))
        assertEquals(listOf("Boczna", "Górna"), NavPosition.entries.map { it.label })
    }

    @Test fun appearanceTileShowsBothChoicesOnTv() {
        assertEquals("Kinowy · nawigacja boczna", appearanceSubtitle(com.tvplayer.poc.ui.AppTheme.CINEMA, NavPosition.SIDE, tv = true))
        assertEquals("Czarny OLED · nawigacja górna", appearanceSubtitle(com.tvplayer.poc.ui.AppTheme.OLED, NavPosition.TOP, tv = true))
        assertEquals("Kinowy", appearanceSubtitle(com.tvplayer.poc.ui.AppTheme.CINEMA, NavPosition.TOP, tv = false))
    }

    @Test fun providerNotesFromErrors() {
        val notes = mergeProviderNotes(
            mapOf("kinara" to "zgłosił problem przy wyszukiwaniu"),
            listOf(ProviderError("ext:maxvod_provider", "Brak danych logowania"), ProviderError("TorBox", "401")),
            succeeded = setOf("ext:kinara_provider"),
        )
        assertEquals(mapOf("maxvod" to "wymaga zalogowania do serwisu"), notes)
        assertEquals("chwilowo niedostępny w Twojej sieci", providerNote("ConnectTimeout: timed out"))
    }

    @Test fun torBoxSourcesCanBeHidden() {
        val r = StreamsResult(
            listOf(StreamSource(title = "", url = "a", quality = "", headers = emptyMap(), providerId = "torbox"), StreamSource(title = "", url = "b", quality = "", headers = emptyMap(), providerId = "ext:torbox_provider"), StreamSource(title = "", url = "c", quality = "", headers = emptyMap(), providerId = "ext:x")),
            listOf(ProviderError("TorBox", "x"), ProviderError("ext:x", "y")),
        )
        val hidden = withoutTorBox(r, hide = true)
        assertEquals(listOf("c"), hidden.streams.map { it.url })
        assertEquals(listOf("ext:x"), hidden.errors.map { it.provider })
        assertEquals(r, withoutTorBox(r, hide = false))
    }

    @Test fun themesSwitchTheBackgroundTokens() {
        val before = com.tvplayer.poc.ui.ThemeState.theme
        try {
            com.tvplayer.poc.ui.ThemeState.theme = com.tvplayer.poc.ui.AppTheme.OLED
            assertEquals(androidx.compose.ui.graphics.Color(0xFF000000), com.tvplayer.poc.ui.Ink.Base)
            com.tvplayer.poc.ui.ThemeState.theme = com.tvplayer.poc.ui.AppTheme.CINEMA
            assertEquals(androidx.compose.ui.graphics.Color(0xFF14110F), com.tvplayer.poc.ui.Ink.Base)
        } finally { com.tvplayer.poc.ui.ThemeState.theme = before }
    }
}
