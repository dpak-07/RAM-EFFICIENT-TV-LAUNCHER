package local.smarttv.launcher.iptv

import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.HttpURLConnection

data class Channel(
    val url: String, val name: String, val group: String, val language: String,
    val guideId: String = "", val hls: Boolean = false, val logoUrl: String = ""
) {
    val tamil: Boolean get() = sequenceOf(group, language, name).any {
        it.contains("Tamil", true) || it.contains("தமிழ்") || it.trim().equals("ta", true)
    }
}

object Playlist {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_CHANNELS = 10_000
    private val attribute = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(input: InputStream, base: URI?, allowHttp: Boolean): List<Channel> {
        val data = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(data.size() + count <= MAX_BYTES) { "Playlist exceeds 4 MB" }
            data.write(buffer, 0, count)
        }
        val lines = data.toString("UTF-8").removePrefix("\uFEFF")
        if (lines.lineSequence().any { it.startsWith("#EXT-X-") }) {
            return base?.let { listOf(single(it).copy(hls = true)) }.orEmpty()
        }
        val channels = linkedMapOf<String, Channel>()
        var metadata: String? = null
        for (raw in lines.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF:", true)) {
                metadata = line.take(4096)
                continue
            }
            if (line.isEmpty() || line.startsWith("#")) continue
            val url = streamUri(line, base, allowHttp)
            if (url != null) {
                val fields = metadata?.let { rawMetadata ->
                    attribute.findAll(rawMetadata).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                }.orEmpty()
                val name = metadata?.let(::displayName)?.trim().orEmpty().ifBlank {
                    fields["tvg-name"].orEmpty().ifBlank { single(url).name }
                }
                channels.putIfAbsent(url.toString(), Channel(url.toString(), name.take(200),
                    fields["group-title"].orEmpty().take(100), fields["tvg-language"].orEmpty().take(80), fields["tvg-id"].orEmpty().take(160),
                    logoUrl = fields["tvg-logo"]?.let { streamUri(it, base, false)?.toString() }.orEmpty()))
            }
            metadata = null
            if (channels.size >= MAX_CHANNELS) break
        }
        return channels.values.toList()
    }

    fun streamUri(text: String, base: URI?, allowHttp: Boolean): URI? = runCatching {
        val uri = base?.resolve(text.trim()) ?: URI(text.trim())
        val accepted = uri.scheme == "https" || (allowHttp && uri.scheme == "http")
        uri.takeIf { accepted && it.host != null && it.userInfo == null && it.toString().length <= 4096 }
    }.getOrNull()

    fun <T> fetch(uri: URI, allowHttp: Boolean, read: (InputStream, URI) -> T): T {
        var next = uri
        repeat(5) {
            val connection = next.toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 10_000
                connection.instanceFollowRedirects = false
                val code = connection.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    next = connection.getHeaderField("Location")
                        ?.let { Playlist.streamUri(it, next, allowHttp) }
                        ?: error("Invalid playlist redirect")
                } else {
                    check(code in 200..299) { "Playlist server returned $code" }
                    return connection.inputStream.use { read(it, next) }
                }
            } finally {
                connection.disconnect()
            }
        }
        error("Too many redirects")
    }

    fun single(uri: URI): Channel = Channel(uri.toString(), uri.path.orEmpty().substringAfterLast('/')
        .ifBlank { uri.host }.take(200), "", "")

    private fun displayName(metadata: String): String {
        var quoted = false
        for ((index, character) in metadata.withIndex()) {
            if (character == '"') quoted = !quoted
            if (character == ',' && !quoted) return metadata.substring(index + 1)
        }
        return ""
    }
}
