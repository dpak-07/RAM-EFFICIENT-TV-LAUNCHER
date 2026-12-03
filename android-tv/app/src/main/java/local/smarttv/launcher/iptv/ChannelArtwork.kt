package local.smarttv.launcher.iptv

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URL
import java.nio.ByteBuffer
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
object ChannelArtwork {
    private val io = Dispatchers.IO.limitedParallelism(2)
    private val cached = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, bitmap: Bitmap) = bitmap.allocationByteCount
    }
    private val failed = LruCache<String, Long>(128)

    suspend fun load(address: String): Bitmap? = withContext(io) {
        cached.get(address)?.let { return@withContext it }
        val failure = failed.get(address)
        if (failure != null && SystemClock.elapsedRealtime() - failure < 5 * 60_000) return@withContext null
        val bitmap = runCatching { download(address) }.getOrNull()
        if (bitmap == null) failed.put(address, SystemClock.elapsedRealtime())
        else cached.put(address, bitmap)
        bitmap
    }

    private fun download(address: String): Bitmap? {
        val uri = Playlist.streamUri(address, null, false) ?: return null
        val hosts = InetAddress.getAllByName(uri.host)
        if (hosts.any { it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                it.isSiteLocalAddress || it.isMulticastAddress }) return null
        val connection = URL(uri.toString()).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 3_500
            connection.readTimeout = 3_500
            connection.instanceFollowRedirects = false
            if (connection.responseCode != 200 || connection.contentType?.startsWith("image/") != true) return null
            val data = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (data.size() + read > 512 * 1024) return null
                    data.write(buffer, 0, read)
                }
            }
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data.toByteArray()))) { decoder, info, _ ->
                require(info.size.width in 1..4096 && info.size.height in 1..4096)
                val scale = minOf(1.0, 320.0 / info.size.width, 150.0 / info.size.height)
                decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } finally {
            connection.disconnect()
        }
    }
}
