package local.smarttv.launcher.iptv

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class PlaylistTest {
    @Test fun resolvesRelativeStreamsAndKeepsTamilMetadata() {
        val channels = Playlist.parse("""
            #EXTM3U
            #EXTINF:-1 group-title="Tamil, News" tvg-language="ta" tvg-logo="art/logo.png", Evening bulletin
            news.m3u8
            #EXTINF:-1, Duplicate
            news.m3u8
            #EXTINF:-1, Disallowed
            file:///etc/hosts
        """.trimIndent().byteInputStream(), URI("https://example.com/live/index.m3u"), false)
        assertEquals(1, channels.size)
        assertEquals("Evening bulletin", channels.single().name)
        assertEquals("https://example.com/live/news.m3u8", channels.single().url)
        assertTrue(channels.single().tamil)
        assertEquals("https://example.com/live/art/logo.png", channels.single().logoUrl)
    }

    @Test fun httpRequiresOptIn() {
        assertNull(Playlist.streamUri("http://example.com/live", null, false))
        assertNotNull(Playlist.streamUri("http://example.com/live", null, true))
    }

    @Test fun hlsSegmentsAreNotImportedAsChannels() {
        val address = URI("https://example.com/live")
        val result = Playlist.parse("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nsegment.ts".byteInputStream(), address, false)
        assertEquals(address.toString(), result.single().url)
    }
}
