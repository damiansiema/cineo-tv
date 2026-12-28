package com.tvplayer.poc

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamMimeTest {
    @Test fun constantsMatchMedia3() {
        assertEquals(MimeTypes.APPLICATION_M3U8, StreamMime.HLS)
        assertEquals(MimeTypes.APPLICATION_MPD, StreamMime.DASH)
    }

    @Test fun hlsInQueryWithoutExtensionInPath() {
        assertEquals(StreamMime.HLS, StreamMime.of("https://cdn.example.test/vod-stream?id=42&format=.m3u8"))
        assertEquals(StreamMime.HLS, StreamMime.of("https://cdn.example.test/play?file=master.m3u8&t=1"))
        assertEquals(StreamMime.DASH, StreamMime.of("https://cdn.example.test/play?manifest=x.mpd"))
    }

    @Test fun extensionInPath() {
        assertEquals(StreamMime.HLS, StreamMime.of("https://a.test/hls/master.M3U8?token=abc"))
        assertEquals(StreamMime.DASH, StreamMime.of("https://a.test/dash/manifest.mpd"))
        assertNull(StreamMime.of("https://a.test/movie.mp4"))
        // a real file extension in the path wins over a stray mark in the query
        assertNull(StreamMime.of("https://a.test/movie.mp4?ref=list.m3u8"))
    }

    @Test fun unknownStaysUnset() {
        assertNull(StreamMime.of("https://a.test/stream?id=1"))
        assertNull(StreamMime.of("https://a.test/watch?v=m3u8fan"))
        assertNull(StreamMime.of("https://a.mpdcdn.test/v?id=1"))
    }

    @Test fun providerDeclaredTypeComesFirst() {
        assertEquals(StreamMime.HLS, StreamMime.of("https://a.test/stream?id=1", "hls"))
        assertEquals(StreamMime.HLS, StreamMime.of("https://a.test/movie.mp4", "application/vnd.apple.mpegurl"))
        assertEquals(StreamMime.DASH, StreamMime.of("https://a.test/x", "DASH"))
        assertNull(StreamMime.of("https://a.test/x?f=.m3u8", "progressive"))
        assertNull(StreamMime.of("https://a.test/x?f=.m3u8", "video/mp4"))
        // an unknown declared value falls back to the URL
        assertEquals(StreamMime.HLS, StreamMime.of("https://a.test/x?f=.m3u8", "cokolwiek"))
    }

    @Test fun parsedFromSourceJson() {
        val o = org.json.JSONObject().put("title", "t").put("url", "https://a.test/x").put("stream_type", "hls")
        assertEquals("hls", parseSource(o).streamType)
        val m = org.json.JSONObject().put("title", "t").put("url", "https://a.test/x").put("mime_type", "application/dash+xml")
        assertEquals("application/dash+xml", parseSource(m).streamType)
    }
}
