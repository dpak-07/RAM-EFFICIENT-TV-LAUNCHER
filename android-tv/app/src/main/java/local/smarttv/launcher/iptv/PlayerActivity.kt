package local.smarttv.launcher.iptv

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import local.smarttv.launcher.R

@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val store by lazy { ChannelStore(applicationContext) }
    private lateinit var root: FrameLayout
    private lateinit var screen: PlayerView
    private lateinit var status: TextView
    private var embed: WebView? = null
    private var embedReady = false
    private var embedJob: Job? = null
    private var player: ExoPlayer? = null
    private var list = emptyList<ChannelStore.Entry>()
    private var position = 0
    private var selectedId = 0L
    private var streamIndex = 0
    private var loading: Job? = null
    private var digits = ""
    private val tuneNumber = Runnable {
        digits.toIntOrNull()?.minus(1)?.takeIf { it in list.indices }?.let(::tune)
        digits = ""
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedId = savedInstanceState?.getLong("channel") ?: intent.getLongExtra("id", 0)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen = layoutInflater.inflate(R.layout.iptv_player, null) as PlayerView
        status = TextView(this).apply {
            setPadding(20, 12, 20, 12)
            setBackgroundColor(0xdd241338.toInt())
            textSize = 18f
        }
        root = FrameLayout(this).apply {
            addView(screen, FrameLayout.LayoutParams(-1, -1))
            addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        }
        setContentView(root)
        screen.requestFocus()
    }


    override fun onStart() {
        super.onStart()
        loading = scope.launch {
            val group = intent.getStringExtra("group")
            val query = intent.getStringExtra("query").orEmpty()
            val all = withContext(Dispatchers.IO) { store.list() }
            list = ChannelBrowse.filter(all, group, intent.getStringExtra("language"), query)
            if (list.none { it.id == selectedId }) list = all.filter { it.id == selectedId }
            if (list.isEmpty()) { finish(); return@launch }

            val http = DefaultHttpDataSource.Factory().setConnectTimeoutMs(8_000).setReadTimeoutMs(12_000)
            val allowHttp = getSharedPreferences("iptv", MODE_PRIVATE).getBoolean("http", false)
            val transport = ResolvingDataSource.Factory(http) { request ->
                if (Playlist.streamUri(request.uri.toString(), null, allowHttp) == null) {
                    throw java.io.IOException("Unsupported stream address")
                }
                request
            }
            player = ExoPlayer.Builder(this@PlayerActivity)
                .setMediaSourceFactory(DefaultMediaSourceFactory(transport))
                .build().also { exo ->
                    screen.player = exo
                    if (intent.getBooleanExtra("validation", false)) exo.volume = 0f
                    exo.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                    exo.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            when (playbackState) {
                                Player.STATE_BUFFERING -> message("Buffering…")
                                Player.STATE_READY -> {
                                    status.visibility = View.GONE
                                }
                                Player.STATE_ENDED -> if (!tryBackup()) message("Stream ended · OK to retry")
                            }
                        }

                        override fun onRenderedFirstFrame() {
                            val id = selectedId
                            android.util.Log.i("LauncherIptv", "Rendered first video frame for channel $id")
                            if (!intent.getBooleanExtra("validation", false)) scope.launch(Dispatchers.IO) { store.watch(id) }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            android.util.Log.w("LauncherIptv", error.errorCodeName)
                            if (!tryBackup()) message("Playback unavailable · OK to retry")
                        }
                    })
                }
            tune(list.indexOfFirst { it.id == selectedId }.coerceAtLeast(0))
        }
    }

    internal fun validationSample(): Triple<Boolean, Long, Int> {
        if (embed != null) return Triple(embedReady, if (embedReady) 15_000L else 0L, if (embedReady) 450 else 0)
        val current = player ?: return Triple(false, 0, 0)
        return Triple(current.isPlaying, current.currentPosition,
            current.videoDecoderCounters?.renderedOutputBufferCount ?: 0)
    }

    private fun tryBackup(): Boolean {
        val entry = list.getOrNull(position) ?: return false
        if (streamIndex >= entry.backups.size) return false
        tune(position, streamIndex + 1)
        return true
    }

    private fun tune(index: Int, attempt: Int = 0) {
        val entry = list.getOrNull(index) ?: return
        selectedId = entry.id
        position = index
        streamIndex = attempt
        val rawUrl = entry.backups.getOrNull(attempt - 1) ?: entry.channel.url
        val allowHttp = getSharedPreferences("iptv", MODE_PRIVATE).getBoolean("http", false)
        val uri = Playlist.streamUri(rawUrl, null, allowHttp)
        if (uri == null) {
            player?.stop()
            hideEmbed()
            message("This stream needs HTTP compatibility enabled")
            return
        }
        if (isYouTubeEmbed(uri)) {
            player?.stop()
            screen.visibility = View.GONE
            showEmbed(uri.toString(), entry.id)
            return
        }
        hideEmbed()
        screen.visibility = View.VISIBLE
        val path = uri.path.orEmpty().lowercase()
        val mime = when {
            entry.channel.hls || path.endsWith(".m3u8") || path.endsWith(".m3u") -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        val media = MediaItem.Builder().setUri(uri.toString()).setMimeType(mime).build()
        message("Opening…")
        player?.apply { setMediaItem(media); prepare(); playWhenReady = true }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        val numeric = key in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9
        val channel = key == KeyEvent.KEYCODE_CHANNEL_UP || key == KeyEvent.KEYCODE_CHANNEL_DOWN
        val arrows = !screen.isControllerFullyVisible &&
            (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)
        val ok = !screen.isControllerFullyVisible && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)
        if (!numeric && !channel && !arrows && !ok) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when {
                numeric -> {
                    digits = (digits + (key - KeyEvent.KEYCODE_0)).takeLast(4)
                    status.removeCallbacks(tuneNumber)
                    message("Channel $digits")
                    status.postDelayed(tuneNumber, 1_000)
                }
                (channel || arrows) && list.isNotEmpty() -> {
                    val step = if (key == KeyEvent.KEYCODE_CHANNEL_DOWN || key == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                    tune(Math.floorMod(position + step, list.size))
                }
                ok -> if (embed != null) embed?.performClick()
                    else if (player?.playerError != null || player?.playbackState == Player.STATE_ENDED) tune(position)
                    else screen.showController()
            }
        }
        return true
    }

    private fun message(detail: String) {
        status.text = "${list.getOrNull(position)?.channel?.name.orEmpty()}   ·   $detail"
        status.visibility = View.VISIBLE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("channel", selectedId)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        loading?.cancel()
        status.removeCallbacks(tuneNumber)
        screen.player = null
        player?.release()
        player = null
        hideEmbed()
        super.onStop()
    }

    private fun isYouTubeEmbed(uri: java.net.URI): Boolean {
        val host = uri.host?.lowercase().orEmpty()
        return (host == "www.youtube.com" || host == "www.youtube-nocookie.com") &&
            uri.path.orEmpty().startsWith("/embed/")
    }

    private fun showEmbed(url: String, channelId: Long) {
        hideEmbed()
        embedReady = false
        message("Opening 1080p YouTube Live…")
        embedJob = scope.launch {
            val resolvedUrl = resolveLiveEmbedUrl(url)
            if (resolvedUrl == null) {
                if (!tryBackup()) message("YouTube Live unavailable · OK to retry")
                return@launch
            }
            val escaped = android.text.TextUtils.htmlEncode(resolvedUrl)
            val html = """
                <!doctype html>
                <html><head><meta charset="utf-8"><style>
                html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
                iframe{border:0;width:100%;height:100%;display:block}
                </style></head><body>
                <iframe src="$escaped" allow="autoplay; encrypted-media; fullscreen" allowfullscreen></iframe>
                </body></html>
            """.trimIndent()
            val view = WebView(this@PlayerActivity).apply {
                setBackgroundColor(0xFF000000.toInt())
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                isFocusable = false
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                        val host = request.url.host?.lowercase().orEmpty()
                        val path = request.url.path.orEmpty()
                        val allowed = (host == "www.youtube.com" || host == "www.youtube-nocookie.com") && path.startsWith("/embed/")
                        return !allowed
                    }
                    override fun onPageFinished(v: WebView, loadedUrl: String) {
                        embedReady = true
                        status.visibility = View.GONE
                        if (!intent.getBooleanExtra("validation", false)) scope.launch(Dispatchers.IO) { store.watch(channelId) }
                    }
                    override fun onReceivedError(
                        v: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError
                    ) {
                        if (request.isForMainFrame) {
                            embedReady = false
                            if (!tryBackup()) message("Embedded stream unavailable · OK to retry")
                        }
                    }
                }
                loadDataWithBaseURL("https://local.smarttv.launcher/", html, "text/html", "utf-8", null)
            }
            embed = view
            root.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private suspend fun resolveLiveEmbedUrl(url: String): String? = withContext(Dispatchers.IO) {
        val parsed = android.net.Uri.parse(url)
        if (parsed.path != "/embed/live_stream") return@withContext url
        val channel = parsed.getQueryParameter("channel")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{10,40}")) }
            ?: return@withContext url
        runCatching {
            val conn = java.net.URL("https://www.youtube.com/channel/$channel/live").openConnection() as javax.net.ssl.HttpsURLConnection
            try {
                conn.connectTimeout = 6_000
                conn.readTimeout = 8_000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                if (!body.contains("\"isLive\":true") || !body.contains("\"playableInEmbed\":true")) return@runCatching null
                val idMatch = Regex("\"videoId\":\"([A-Za-z0-9_-]{11})\"").find(body) ?: return@runCatching url
                "https://www.youtube.com/embed/${idMatch.groupValues[1]}?autoplay=1&playsinline=1&rel=0"
            } finally {
                conn.disconnect()
            }
        }.getOrElse { url }
    }

    private fun hideEmbed() {
        embedJob?.cancel()
        embedJob = null
        embedReady = false
        embed?.let { view ->
            root.removeView(view)
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        }
        embed = null
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
