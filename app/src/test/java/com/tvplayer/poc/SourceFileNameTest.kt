package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceFileNameTest {
    private fun src(rd: JSONObject = JSONObject(), raw: JSONObject = JSONObject(), providerId: String = "ext:x", title: String = "t") =
        StreamSource(title, "", "", emptyMap(), resolveData = rd.toString(), rawJson = raw.toString(), providerId = providerId)

    @Test fun fromResolveData() {
        assertEquals("Film.2004.PL.1080p.mkv", sourceFileName(src(JSONObject().put("file_name", "Film.2004.PL.1080p.mkv"))))
        assertEquals("a.mp4", sourceFileName(src(JSONObject().put("filename", " a.mp4 "))))
    }

    @Test fun fromSourceItself() {
        assertEquals("b.mkv", sourceFileName(src(raw = JSONObject().put("file_name", "b.mkv"))))
    }

    @Test fun ownTorBoxFileUsesTitle() {
        val rd = JSONObject().put("kind", "TORRENT").put("item", 1).put("file", 2)
        assertEquals("Moj.Plik.mkv", sourceFileName(src(rd, providerId = TorBox.PROVIDER_ID, title = "Moj.Plik.mkv")))
    }

    @Test fun noneIsEmpty() {
        assertEquals("", sourceFileName(src()))
        assertEquals("", sourceFileName(src(JSONObject().put("file", 2), providerId = "ext:other")))
    }
}
