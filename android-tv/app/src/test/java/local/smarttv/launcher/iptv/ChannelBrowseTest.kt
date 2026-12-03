package local.smarttv.launcher.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelBrowseTest {
    @Test fun aliasesAndMultipleCategories() {
        val channel = Channel("https://example.org/live", "Cinema", "Movie;Entertainment", "tam, en")
        assertEquals(setOf("Tamil", "English"), ChannelBrowse.languages(channel))
        assertEquals(setOf("Movies", "Entertainment"), ChannelBrowse.categories(channel))
    }

    @Test fun categoryLanguageAndSearchNarrowTheSamePlaybackList() {
        val entries = listOf(
            entry(1, "Sunset News", "News;General", "Tamil"),
            entry(2, "Morning News", "News", "Hindi"),
            entry(3, "Sunset Songs", "Music", "ta")
        )
        assertEquals(listOf(1L), ChannelBrowse.filter(entries, "News", "Tamil", "sunset").map { it.id })
    }

    @Test fun recentChannelsKeepNewestFirst() {
        val entries = listOf(entry(1, "First", "General", "", 15),
            entry(2, "Second", "General", "", 120), entry(3, "Third", "General", ""))
        assertEquals(listOf(2L, 1L), ChannelBrowse.filter(entries, ChannelBrowse.RECENT, null, "").map { it.id })
    }

    private fun entry(id: Long, name: String, group: String, language: String, watched: Long = 0) =
        ChannelStore.Entry(id, Channel("https://example.org/$id", name, group, language), false, watched)
}
