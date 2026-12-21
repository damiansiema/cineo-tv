package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Test

/** The selector's parameters themselves need Android (Media3 uses TextUtils), so only the shared language list is checked here. */
class PolishPreferenceTest {
    @Test fun polishLanguageListUsedForAudioAndSubtitles() {
        assertEquals(listOf("pl", "pol", "polish"), POLISH_LANGUAGES.toList())
    }
}
