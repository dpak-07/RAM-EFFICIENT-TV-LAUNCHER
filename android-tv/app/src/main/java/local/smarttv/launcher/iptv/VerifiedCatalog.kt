package local.smarttv.launcher.iptv

import android.content.Context
import org.json.JSONObject
import java.io.File

internal object VerifiedCatalog {
    data class Verified(val id: String, val channel: Channel, val backups: List<String>)
    private data class Snapshot(val timestamp: String, val entries: List<Verified>)
    private var applied: String? = null

    @Synchronized
    fun sync(context: Context, store: ChannelStore) {
        val bundled = runCatching {
            context.assets.open("verified_channels.json").bufferedReader().use { parse(it.readText()) }
        }.onFailure { android.util.Log.e("LauncherCatalog", "Invalid bundled verified catalog", it) }.getOrNull()
        val delivered = runCatching {
            val file = File(context.filesDir, "verified_channels.json")
            if (file.length() in 1..2_000_000) parse(file.readText()) else null
        }.getOrNull()
        val snapshot = listOfNotNull(bundled, delivered).maxByOrNull { it.timestamp } ?: return
        if (snapshot.timestamp == applied) return
        store.replaceVerified(snapshot.entries, snapshot.timestamp)
        applied = snapshot.timestamp
    }

    private fun parse(text: String): Snapshot {
        val root = JSONObject(text)
        val timestamp = root.getString("checkedAt")
        java.time.OffsetDateTime.parse(timestamp)
        val channels = root.getJSONArray("channels")
        val entries = List(channels.length().also { require(it <= 1000) }) { index ->
            val row = channels.getJSONObject(index)
            val id = row.getString("id").also { require(it.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) }
            val uri = row.getString("streamUrl")
            require(row.getString("status") == "verified" && row.getInt("playbackSeconds") >= 15)
            require(Playlist.streamUri(uri, null, false) != null)
            java.time.OffsetDateTime.parse(row.getString("verifiedAt"))
            val backup = row.getJSONArray("backupUrls")
            val urls = List(backup.length().coerceAtMost(8)) { backup.getString(it) }
                .filter { Playlist.streamUri(it, null, false) != null && it != uri }.distinct()
            Verified(id, Channel(uri, row.getString("name"), if (row.optBoolean("permanentNews", true)) row.getString("category") else "Limited schedule", row.getString("language"),
                id, hls = true, logoUrl = row.optString("logo")), urls)
        }
        require(entries.map { it.id }.distinct().size == entries.size)
        require(entries.map { it.channel.url }.distinct().size == entries.size)
        return Snapshot(timestamp, entries)
    }
}
