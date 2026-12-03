package local.smarttv.launcher

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.service.dreams.DreamService
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.util.Calendar

class LauncherDreamService : DreamService() {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var videoView: TextureView? = null
    private var posterView: ImageView? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false

        val isDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) in 6..17
        val animated = getSharedPreferences("home", MODE_PRIVATE).getBoolean("motion", true) &&
            ValueAnimator.areAnimatorsEnabled()
        val stillRes = if (isDay) R.drawable.idle_day_still else R.drawable.idle_night_still
        val videoRes = if (isDay) R.raw.idle_day else R.raw.idle_night

        val poster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(stillRes)
        }
        posterView = poster

        val texture = TextureView(this).apply {
            visibility = if (animated) View.VISIBLE else View.GONE
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    crop(this@apply, w, h)
                    if (animated) startVideo(st, videoRes)
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) =
                    crop(this@apply, w, h)

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    releasePlayer()
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
            }
        }
        videoView = texture

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(texture, FrameLayout.LayoutParams(-1, -1))
            addView(poster, FrameLayout.LayoutParams(-1, -1))
            addView(badge("DEEPAK INOVATIONS").apply { letterSpacing = 0.12f }, badgeParams(Gravity.TOP or Gravity.END))
            addView(badge("Press any button to go back"), badgeParams(Gravity.BOTTOM or Gravity.END))
        }
        setContentView(root)
    }

    override fun onDreamingStopped() {
        releasePlayer()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        releasePlayer()
        super.onDetachedFromWindow()
    }

    private fun startVideo(st: SurfaceTexture, resource: Int) {
        if (player != null) return
        val next = MediaPlayer()
        player = next
        try {
            val out = Surface(st)
            surface = out
            resources.openRawResourceFd(resource).use { fd ->
                next.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            next.setSurface(out)
            next.setVolume(0f, 0f)
            next.isLooping = true
            next.setOnPreparedListener { if (player === it) it.start() }
            next.setOnInfoListener { current, what, _ ->
                if (player === current && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    posterView?.visibility = View.INVISIBLE
                }
                false
            }
            next.setOnErrorListener { current, _, _ ->
                if (player === current) {
                    releasePlayer()
                    videoView?.visibility = View.GONE
                    posterView?.visibility = View.VISIBLE
                }
                true
            }
            next.prepareAsync()
        } catch (_: Exception) {
            releasePlayer()
            videoView?.visibility = View.GONE
            posterView?.visibility = View.VISIBLE
        }
    }

    private fun releasePlayer() {
        player?.release()
        player = null
        surface?.release()
        surface = null
    }

    private fun crop(view: TextureView, width: Int, height: Int) {
        if (width == 0 || height == 0) return
        val screenRatio = width.toFloat() / height
        val videoRatio = 16f / 9f
        val matrix = Matrix()
        matrix.setScale(
            maxOf(1f, videoRatio / screenRatio), maxOf(1f, screenRatio / videoRatio),
            width / 2f, height / 2f
        )
        view.setTransform(matrix)
    }

    private fun badge(label: String) = TextView(this).apply {
        val d = resources.displayMetrics.density
        text = label
        textSize = 14f
        setTextColor(Color.WHITE)
        setBackgroundColor(0xB3080A10.toInt())
        setPadding((13 * d).toInt(), (7 * d).toInt(), (13 * d).toInt(), (7 * d).toInt())
    }

    private fun badgeParams(gravity: Int) = FrameLayout.LayoutParams(-2, -2, gravity).apply {
        val margin = (24 * resources.displayMetrics.density).toInt()
        setMargins(margin, margin, margin, margin)
    }
}
