package com.tvplayer.poc

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The right-hand panel of one category. */
@Composable
internal fun CategoryPanel(cat: SettingsCategory, s: SettingsState) {
    PanelHeader(cat, "", s.compact)
    Spacer(Modifier.height(16.dp))
    when (cat) {
        SettingsCategory.SUPPORT -> LinkOrQr(Links.SUPPORT, "Wesprzyj", title = "Wesprzyj")
        SettingsCategory.APP -> LinkOrQr(Links.DISCORD, "Otwórz Discorda", title = "Coś nie działa?")
        else -> Unit
    }
}
