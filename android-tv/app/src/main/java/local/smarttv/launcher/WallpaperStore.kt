package local.smarttv.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

class WallpaperStore(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "wallpaper.jpg"))

    fun load(): Bitmap? = if (file.baseFile.exists()) {
        file.openRead().use { BitmapFactory.decodeStream(it) }
    } else null

    fun import(uri: Uri): Bitmap {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            val scale = minOf(1.0, 1920.0 / width, 1080.0 / height)
            decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val stream = file.startWrite()
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)) {
                throw IOException("Wallpaper encoding failed")
            }
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        return bitmap
    }
}
