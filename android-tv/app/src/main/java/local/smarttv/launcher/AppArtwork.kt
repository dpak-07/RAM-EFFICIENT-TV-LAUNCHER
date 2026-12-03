package local.smarttv.launcher

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
internal class AppArtwork(private val packages: PackageManager) {
    data class Image(val bitmap: Bitmap, val banner: Boolean, val tint: Int)

    private val worker = Dispatchers.IO.limitedParallelism(2)
    private val cache = object : LruCache<String, Image>(3 * 1024 * 1024) {
        override fun sizeOf(key: String, image: Image) = image.bitmap.allocationByteCount
    }

    fun invalidate() = cache.evictAll()

    suspend fun load(entry: AppCatalog.Entry): Image? = withContext(worker) {
        val activity = entry.result.activityInfo
        val key = "${entry.component}:${activity.banner}:${activity.icon}:${activity.applicationInfo.sourceDir}"
        cache.get(key) ?: runCatching {
            val banner = activity.loadBanner(packages)
            val art = banner ?: entry.result.loadIcon(packages) ?: return@runCatching null
            val width = art.intrinsicWidth.takeIf { it > 0 } ?: 144
            val height = art.intrinsicHeight.takeIf { it > 0 } ?: 144
            val limit = if (banner == null) 144 else 360
            val scale = minOf(1f, limit.toFloat() / maxOf(width, height))
            val bitmap = Bitmap.createBitmap(
                (width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            art.setBounds(0, 0, bitmap.width, bitmap.height)
            art.draw(Canvas(bitmap))
            Image(bitmap, banner != null, tint(bitmap)).also { cache.put(key, it) }
        }.getOrNull()
    }

    private fun tint(bitmap: Bitmap): Int {
        val hsv = FloatArray(3)
        var weight = 0f
        var color = Color.TRANSPARENT
        for (row in 1..5) for (column in 1..5) {
            val pixel = bitmap.getPixel(column * bitmap.width / 6, row * bitmap.height / 6)
            if (Color.alpha(pixel) < 128) continue
            Color.colorToHSV(pixel, hsv)
            val strength = hsv[1] * hsv[2]
            if (strength > weight) {
                weight = strength
                hsv[1] = minOf(hsv[1], 0.66f)
                hsv[2] = 0.30f
                color = Color.HSVToColor(hsv)
            }
        }
        return if (weight > 0.20f) color else 0xff282e40.toInt()
    }
}
