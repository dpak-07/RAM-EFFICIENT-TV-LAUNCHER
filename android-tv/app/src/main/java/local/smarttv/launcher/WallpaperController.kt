package local.smarttv.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.View
import local.smarttv.launcher.databinding.ActivityMainBinding

class WallpaperController(private val context: Context, private val binding: ActivityMainBinding) {
    enum class Mode { LIVE, STILL, GRADIENT, PHOTO, IDLE_DAY, IDLE_NIGHT, IDLE_DAY_STILL, IDLE_NIGHT_STILL }

    private var active = false
    private var mode = Mode.LIVE
    private var photo: Bitmap? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null

    init {
        binding.wallpaperVideo.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                cropVideo(width, height)
                play(texture)
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
                cropVideo(width, height)

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                releasePlayer()
                return true
            }

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
    }

    fun show(mode: Mode, photo: Bitmap?) {
        if (this.mode == mode && this.photo === photo && player != null) return
        if (this.mode != mode) releasePlayer()
        this.mode = mode
        this.photo = photo
        apply()
    }

    fun resume() {
        active = true
        apply()
    }

    fun pause() {
        active = false
        apply()
    }

    private fun showPoster() {
        when (mode) {
            Mode.LIVE, Mode.STILL -> binding.wallpaper.setImageResource(R.drawable.neon_waves_still)
            Mode.PHOTO -> binding.wallpaper.setImageBitmap(photo)
            Mode.GRADIENT -> binding.wallpaper.setImageDrawable(null)
            Mode.IDLE_DAY, Mode.IDLE_DAY_STILL -> binding.wallpaper.setImageResource(R.drawable.idle_day_still)
            Mode.IDLE_NIGHT, Mode.IDLE_NIGHT_STILL -> binding.wallpaper.setImageResource(R.drawable.idle_night_still)
        }
        val visible = mode != Mode.GRADIENT && (mode != Mode.PHOTO || photo != null)
        binding.wallpaper.visibility = if (visible) View.VISIBLE else View.GONE
        binding.wallpaperScrim.visibility = if (mode.name.startsWith("IDLE_")) View.GONE else binding.wallpaper.visibility
    }

    private val videoResource: Int?
        get() = when (mode) {
            Mode.LIVE -> R.raw.neon_waves_miami
            Mode.IDLE_DAY -> R.raw.idle_day
            Mode.IDLE_NIGHT -> R.raw.idle_night
            else -> null
        }

    private fun apply() {
        if (active && videoResource != null && player != null) return
        showPoster()
        val video = binding.wallpaperVideo
        if (active && videoResource != null) {
            video.visibility = View.VISIBLE
            if (video.isAvailable) {
                cropVideo(video.width, video.height)
                video.surfaceTexture?.let(::play)
            }
        } else {
            releasePlayer()
            video.visibility = View.GONE
        }
    }

    private fun play(texture: SurfaceTexture) {
        val resource = videoResource ?: return
        if (!active || player != null) return
        val next = MediaPlayer()
        player = next
        try {
            val output = Surface(texture)
            surface = output
            context.resources.openRawResourceFd(resource).use { source ->
                next.setDataSource(source.fileDescriptor, source.startOffset, source.length)
            }
            next.setSurface(output)
            next.setVolume(0f, 0f)
            next.isLooping = true
            next.setOnPreparedListener { if (player === it) it.start() }
            next.setOnInfoListener { current, what, _ ->
                if (player === current && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    binding.wallpaper.visibility = View.INVISIBLE
                    android.util.Log.i("LauncherWallpaper", "Live wallpaper rendering")
                }
                false
            }
            next.setOnErrorListener { current, what, extra ->
                if (player === current) fallback("Video error $what/$extra")
                true
            }
            next.prepareAsync()
        } catch (error: Exception) {
            fallback(error.message ?: "Video unavailable")
        }
    }

    private fun fallback(reason: String) {
        android.util.Log.w("LauncherWallpaper", reason)
        releasePlayer()
        binding.wallpaperVideo.visibility = View.GONE
        showPoster()
    }

    private fun releasePlayer() {
        player?.release()
        player = null
        surface?.release()
        surface = null
    }

    private fun cropVideo(width: Int, height: Int) {
        if (width == 0 || height == 0) return
        val screenRatio = width.toFloat() / height
        val videoRatio = 16f / 9f
        val matrix = Matrix()
        matrix.setScale(maxOf(1f, videoRatio / screenRatio), maxOf(1f, screenRatio / videoRatio),
            width / 2f, height / 2f)
        binding.wallpaperVideo.setTransform(matrix)
    }
}
