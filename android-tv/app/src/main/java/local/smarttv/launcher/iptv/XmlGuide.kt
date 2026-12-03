package local.smarttv.launcher.iptv

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.FilterInputStream
import java.io.InputStream
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class Programme(val channel: String, val start: Long, val stop: Long, val title: String)

object XmlGuide {
    private val withZone = DateTimeFormatter.ofPattern("uuuuMMddHHmmss xx")
    private val withoutZone = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")

    fun time(value: String?): Long? = runCatching {
        val normalized = value.orEmpty().trim().replace(Regex("\\s+"), " ")
        if (normalized.length == 14) LocalDateTime.parse(normalized, withoutZone)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        else OffsetDateTime.parse(normalized, withZone).toInstant().toEpochMilli()
    }.getOrNull()

    fun read(input: InputStream, accept: (Programme) -> Unit) {
        val guarded = object : FilterInputStream(input) {
            private var consumed = 0L
            private fun count(n: Int) {
                if (n > 0) consumed += n
                require(consumed <= 16 * 1024 * 1024) { "Guide exceeds 16 MB" }
            }
            override fun read(): Int = super.read().also { if (it >= 0) count(1) }
            override fun read(buffer: ByteArray, off: Int, len: Int): Int =
                super.read(buffer, off, len).also(::count)
        }
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            setInput(guarded, null)
        }
        val now = System.currentTimeMillis()
        var foundRoot = false
        var count = 0
        var channel = ""
        var start: Long? = null
        var stop: Long? = null
        var title = ""
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG) {
                when {
                    parser.depth == 1 -> {
                        require(parser.name == "tv") { "Expected an XMLTV guide" }
                        foundRoot = true
                    }
                    parser.depth == 2 && parser.name == "programme" -> {
                        channel = parser.getAttributeValue(null, "channel").orEmpty().take(160)
                        start = time(parser.getAttributeValue(null, "start"))
                        stop = time(parser.getAttributeValue(null, "stop"))
                        title = ""
                    }
                    parser.depth == 3 && parser.name == "title" && title.isEmpty() -> {
                        title = parser.nextText().trim().take(200)
                    }
                }
            }
            if (parser.eventType == XmlPullParser.END_TAG && parser.depth == 2 && parser.name == "programme") {
                val begin = start
                val end = stop
                if (begin != null && end != null && end > now && end > begin && channel.isNotBlank() && title.isNotBlank()) {
                    require(++count <= 50_000) { "Guide exceeds 50,000 programmes" }
                    accept(Programme(channel, begin, end, title))
                }
            }
            parser.next()
        }
        require(foundRoot) { "Expected an XMLTV guide" }
    }
}
