package com.tvplayer.poc

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogTest {
    @Test fun headingsListsAndBoldLoseTheirMarkers() {
        val out = formatChangelog("## Nowości\r\n- **Telefon:** dotyk\r\n  - gest\r\n\r\n### Instalacja\r\nPobierz `app.apk` (2 ** 3).")
        assertEquals("Nowości\n• Telefon: dotyk\n    ◦ gest\n\nInstalacja\nPobierz app.apk (2 ** 3).", out.text)
        val bold = out.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }.map { out.text.substring(it.start, it.end) }
        assertEquals(listOf("Nowości", "Telefon:", "Instalacja"), bold)
    }
}
