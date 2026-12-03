package local.smarttv.launcher

import android.app.Activity
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.app.ActivityManager
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.smarttv.launcher.databinding.ActivityMainBinding
import local.smarttv.launcher.databinding.AppsPanelBinding
import local.smarttv.launcher.inputs.InputActivity
import local.smarttv.launcher.iptv.IptvActivity
import local.smarttv.launcher.iptv.ChannelStore
import local.smarttv.launcher.iptv.ChannelBrowse
import local.smarttv.launcher.iptv.ChannelArtwork
import local.smarttv.launcher.iptv.ChannelSources
import local.smarttv.launcher.iptv.PlayerActivity
import local.smarttv.launcher.iptv.Playlist
import local.smarttv.launcher.databinding.TvPanelBinding
import local.smarttv.launcher.remote.LauncherApplication
import local.smarttv.launcher.remote.PhoneServer
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import local.smarttv.launcher.inputs.InputSourceManager
import java.util.Date

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private val preferences by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private val wallpaperStore by lazy { WallpaperStore(this) }
    private lateinit var wallpaper: WallpaperController
    private var wallpaperBitmap: Bitmap? = null
    private var importingWallpaper = false
    private var wallpaperMode = WallpaperController.Mode.LIVE
    private val effectsEnabled: Boolean
        get() = preferences.getBoolean("motion", true) && ValueAnimator.areAnimatorsEnabled()
    private val catalog by lazy { AppCatalog(this) }
    private val appArtwork by lazy { AppArtwork(packageManager) }
    private val inputs by lazy { InputSourceManager(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null
    private var apps = emptyList<AppCatalog.Entry>()
    private enum class Section { TV, APPS, INPUTS, SETTINGS }
    private var section = Section.TV
    private val channels by lazy { ChannelStore(applicationContext) }
    private var channelList = emptyList<ChannelStore.Entry>()
    private var channelShelves = ChannelShelves(emptyList())
    private var appArtworkRevision = 0
    private class ChannelShelves(entries: List<ChannelStore.Entry>) {
        private val verified = (ChannelSources.broadcaster + ChannelSources.expansion).map { it.url }.toSet()
        val tamil = entries.filter { it.channel.tamil }.sortedWith(
            compareBy<ChannelStore.Entry> { "News" !in ChannelBrowse.categories(it.channel) }
                .thenBy { it.channel.url !in verified }
        )
        val favorites = entries.filter { it.favorite }
        val recent = entries.filter { it.watched > 0 }.sortedByDescending { it.watched }
        private val byGuideId = entries.associateBy { it.channel.guideId.substringBefore('@') }
        val popular = (listOf(
            "DDTamil.in", "News18TamilNadu.in", "ThanthiTV.in", "PolimerNews.in",
            "PuthiyaThalaimurai.in", "News7Tamil.in", "GemTV.in",
            "NDTV.in", "IndiaToday.in", "CNBCTV18.in",
            "AajTak.in", "ABPNews.in", "DDNews.in",
            "AlJazeera.qa", "TRTWorld.tr", "BBCNews.uk", "ABCNews.au"
        ).mapNotNull(byGuideId::get) + recent)
            .distinctBy { it.channel.guideId.substringBefore('@').ifBlank { it.channel.url } }.take(12)
    }
    private var channelRefresh: Job? = null
    private val idleHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val idleDelay = 5 * 60_000L
    private val idleTimer = Runnable { showIdleScreen() }
    private var idleFocus: View? = null
    private var idlePreviewHour: Int? = null
    private var swallowWakeKey = false
    private val tabs get() = listOf(binding.tabTv, binding.tabApps, binding.tabInputs, binding.tabSettings)
    private var loaded = false
    private val remote get() = (application as LauncherApplication).phoneServer
    private var pairDialog: AlertDialog? = null
    private var focusedKey: String? = null
    private data class Position(val key: String?, val scroll: Int, val offsets: Map<String, android.os.Parcelable?>)
    private val positions = mutableMapOf<Section, Position>()
    private var renderedSection: Section? = null
    private val shelves = linkedMapOf<String, Pair<LinearLayout, RecyclerView>>()
    private var header: View? = null
    private var heroArtwork: Job? = null
    private var settingsPanel: SettingsPanel? = null
    private var settingsIndex = 0
    private var homePressCount = 0
    private var lastHomePressAt = 0L

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            updateStatus()
            if (intent.action == Intent.ACTION_TIME_TICK) {
                refreshChannels()
                if (binding.idleScreen.visibility == View.VISIBLE) applyIdleWallpaper()
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            appArtwork.invalidate()
            appArtworkRevision++
            refreshApps(forceRender = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.idleScreen.setOnClickListener { hideIdleScreen() }
        binding.status.setOnClickListener { connections() }
        binding.rows.viewTreeObserver.addOnGlobalFocusChangeListener { _, focused ->
            (focused?.tag as? String)?.let { focusedKey = it }
        }
        val icons = listOf(R.drawable.live_icon, R.drawable.symbol_apps, R.drawable.symbol_hdmi, R.drawable.symbol_settings)
        tabs.forEachIndexed { index, button -> setButtonIcon(button, icons[index]) }
        setButtonIcon(binding.quickRemote, R.drawable.remote_icon)
        setButtonIcon(binding.quickSearch, R.drawable.symbol_search)
        setButtonIcon(binding.quickBluetooth, R.drawable.symbol_bluetooth)
        binding.quickSearch.setOnClickListener {
            if (section == Section.APPS) browseApps(true)
            else open(Intent(this, IptvActivity::class.java).putExtra("show_search", true))
        }
        binding.quickBluetooth.setOnClickListener { openPlatformSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
        binding.navigation.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> moveIndicator(false) }
        binding.quickRemote.setOnClickListener { phoneRemote() }
        wallpaper = WallpaperController(this, binding)
        wallpaperMode = WallpaperController.Mode.entries.firstOrNull {
            it.name == preferences.getString("wallpaper", null)
        } ?: WallpaperController.Mode.LIVE
        updateWallpaper()
        if (wallpaperMode == WallpaperController.Mode.PHOTO) {
            scope.launch {
                wallpaperBitmap = withContext(Dispatchers.IO) { runCatching { wallpaperStore.load() }.getOrNull() }
                updateWallpaper()
            }
        }
        focusedKey = savedInstanceState?.getString("focus")
        section = Section.entries.firstOrNull { it.name == savedInstanceState?.getString("section") } ?: Section.TV
        tabs.forEachIndexed { index, tab ->
            tab.setOnClickListener { showSection(Section.entries[index]) }
        }
        render()
        if (focusedKey == null) tabs[section.ordinal].requestFocus()
        if (savedInstanceState == null && intent.hasCategory(Intent.CATEGORY_HOME)) {
            homePressCount = 1
            lastHomePressAt = android.os.SystemClock.elapsedRealtime()
        }
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("launch_tv_panel", false)) showSection(Section.TV)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) handleHomePress()
    }

    private fun handleHomePress() {
        hideIdleScreen()
        val now = android.os.SystemClock.elapsedRealtime()
        homePressCount = if (now - lastHomePressAt <= 2_000L) homePressCount + 1 else 1
        lastHomePressAt = now
        if (homePressCount >= 4) {
            homePressCount = 0
            lastHomePressAt = 0L
            val googleHome = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .setComponent(android.content.ComponentName("com.google.android.tvlauncher", "com.google.android.tvlauncher.MainActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            if (!open(googleHome)) {
                Toast.makeText(this, "Google Launcher is unavailable", Toast.LENGTH_SHORT).show()
            }
        } else if (section != Section.TV) {
            showSection(Section.TV)
        }
    }

    private fun showSection(next: Section) {
        if (section != next) {
            val direction = if (next.ordinal > section.ordinal) 1 else -1
            positions[section] = Position(currentFocus?.tag as? String ?: focusedKey,
                binding.scroll.scrollY, shelves.mapValues { it.value.second.layoutManager?.onSaveInstanceState() })
            section = next
            val previous = positions[next]
            focusedKey = previous?.key
            tabs[next.ordinal].requestFocus()
            render(previous)
            moveIndicator(true)
            animateRows(dp(22).toFloat() * direction)
        } else tabs[next.ordinal].requestFocus()
    }

    private fun moveIndicator(animated: Boolean) {
        val tab = tabs[section.ordinal]
        val indicator = binding.activeIndicator
        if (tab.width == 0 || indicator.width == 0) return
        val offset = (binding.navigation.left + tab.left + (tab.width - indicator.width) / 2 - indicator.left).toFloat()
        indicator.animate().cancel()
        if (animated && effectsEnabled) indicator.animate().translationX(offset).setDuration(185).start()
        else indicator.translationX = offset
    }

    private fun animateRows(horizontal: Float = 0f, vertical: Float = 0f) = with(binding.rows) {
        animate().cancel()
        alpha = 1f
        translationX = 0f
        translationY = 0f
        if (effectsEnabled) {
            alpha = 0.55f
            translationX = horizontal
            translationY = vertical
            animate().alpha(1f).translationX(0f).translationY(0f).setDuration(225L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("section", section.name)
        outState.putString("focus", currentFocus?.tag as? String ?: focusedKey)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(clockReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
        })
        registerReceiver(packageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        updateStatus()
        refreshApps()
    }

    override fun onResume() {
        super.onResume()
        updateWallpaper()
        wallpaper.resume()
        refreshChannels()
        if (section == Section.INPUTS) render()
        phoneAddressChanged()
    }

    override fun onPause() {
        idleHandler.removeCallbacks(idleTimer)
        hideIdleScreen()
        idleHandler.removeCallbacks(idleTimer)
        wallpaper.pause()
        super.onPause()
    }

    private fun updateWallpaper() {
        val mode = if (wallpaperMode == WallpaperController.Mode.LIVE && !effectsEnabled) {
            WallpaperController.Mode.STILL
        } else wallpaperMode
        wallpaper.show(mode, wallpaperBitmap)
        settingsPanel?.refresh()
    }

    private fun appearance() {
        val motion = preferences.getBoolean("motion", true)
        val entries = arrayOf("Neon Waves Miami • Animated", "Neon Waves Miami • Still",
            "Dark gradient", "Choose a photo", if (motion) "Reduce motion" else "Enable motion",
            "Preview daytime screensaver", "Preview nighttime screensaver")
        AlertDialog.Builder(this).setTitle("Appearance").setItems(entries) { _, selected ->
            when (selected) {
                0 -> {
                    preferences.edit().putBoolean("motion", true).apply()
                    setWallpaper(WallpaperController.Mode.LIVE)
                    render()
                }
                1 -> setWallpaper(WallpaperController.Mode.STILL)
                2 -> setWallpaper(WallpaperController.Mode.GRADIENT)
                3 -> choosePhoto()
                4 -> {
                    preferences.edit().putBoolean("motion", !motion).apply()
                    updateWallpaper()
                    render()
                }
                5, 6 -> {
                    val hour = if (selected == 5) 12 else 0
                    binding.root.postDelayed({ showIdleScreen(hour) }, 350L)
                }
            }
        }.setNegativeButton("Close", null).show()
    }

    private fun setWallpaper(mode: WallpaperController.Mode) {
        wallpaperMode = mode
        preferences.edit().putString("wallpaper", mode.name).apply()
        if (mode != WallpaperController.Mode.PHOTO) wallpaperBitmap = null
        updateWallpaper()
    }

    private fun choosePhoto() {
        if (importingWallpaper) return
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        try {
            startActivityForResult(picker, PHOTO_REQUEST)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "A file picker is unavailable on this TV", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PHOTO_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importingWallpaper = true
        scope.launch {
            try {
                wallpaperBitmap = withContext(Dispatchers.IO) { wallpaperStore.import(uri) }
                setWallpaper(WallpaperController.Mode.PHOTO)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "Could not load this photo", Toast.LENGTH_LONG).show()
            } finally {
                importingWallpaper = false
            }
        }
    }

    override fun onStop() {
        focusedKey = currentFocus?.tag as? String ?: focusedKey
        refresh?.cancel()
        channelRefresh?.cancel()
        unregisterReceiver(clockReceiver)
        unregisterReceiver(packageReceiver)
        super.onStop()
    }

    override fun onDestroy() {
        pairDialog?.dismiss()
        scope.cancel()
        super.onDestroy()
    }

    private data class Connection(
        val title: String, val icon: Int, val addresses: List<String>, val internet: Boolean, val wifiConnected: Boolean
    )

    private fun connection(): Connection {
        val manager = getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork
        val capabilities = manager.getNetworkCapabilities(network)
        val wifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val (name, icon) = when {
            wifi -> "Wi-Fi Connected" to R.drawable.symbol_wifi
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet (No Wi-Fi)" to R.drawable.symbol_ethernet
            capabilities != null -> "No Wi-Fi" to R.drawable.symbol_network
            else -> "Wi-Fi Disconnected" to R.drawable.symbol_network
        }
        val addresses = manager.getLinkProperties(network)?.linkAddresses.orEmpty()
            .mapNotNull { it.address.hostAddress?.substringBefore('%') }
        return Connection(name, icon, addresses, capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true, wifi)
    }

    private fun bluetoothState(): String = runCatching {
        getSystemService(BluetoothManager::class.java)?.adapter?.let { if (it.isEnabled) "On" else "Off" }
    }.getOrNull() ?: "Unavailable"

    private fun remoteState(): String {
        if (!connection().wifiConnected) return "Wi-Fi required"
        return remote?.let {
            when {
                it.isPaired() -> "Paired"
                it.canPair() -> "Ready to pair"
                else -> "New PIN needed"
            }
        } ?: if ((application as LauncherApplication).phoneRemoteEnabled) "Waiting for Wi-Fi" else "Off"
    }

    private fun updateStatus() {
        val current = connection()
        if (!current.wifiConnected && (application as LauncherApplication).phoneRemoteEnabled) {
            (application as LauncherApplication).stopPhoneRemote()
            pairDialog?.dismiss()
        }
        val time = DateFormat.getTimeFormat(this).format(Date())
        binding.status.text = "${current.title}  $time"
        val statusColor = getColor(if (current.wifiConnected) R.color.cyan else R.color.device_offline)
        binding.status.setTextColor(getColor(if (current.wifiConnected) R.color.text_primary else R.color.device_offline))
        binding.quickRemote.isActivated = current.wifiConnected && remote?.isPaired() == true
        binding.quickRemote.alpha = if (current.wifiConnected) 1f else .38f
        binding.quickRemote.contentDescription = if (current.wifiConnected) "Phone remote, ${remoteState()}"
            else "Phone remote unavailable, Wi-Fi disconnected"
        val bluetooth = bluetoothState()
        binding.quickBluetooth.alpha = if (bluetooth == "On") 1f else .72f
        binding.quickBluetooth.contentDescription = "Bluetooth, $bluetooth"
        settingsPanel?.refresh()
        val icon = getDrawable(current.icon)?.mutate()?.apply {
            setTint(statusColor)
            setBounds(0, 0, dp(18), dp(18))
        }
        binding.status.setCompoundDrawablesRelative(icon, null, null, null)
        binding.status.contentDescription = "Connections. ${current.title}. Phone remote ${remoteState()}. $time"
    }

    private fun setButtonIcon(button: android.widget.Button, resource: Int) {
        val icon = getDrawable(resource)?.apply { setBounds(0, 0, dp(17), dp(17)) }
        button.setCompoundDrawablesRelative(icon, null, null, null)
    }

    private fun connections() {
        val current = connection()
        val addressLines = current.addresses.ifEmpty { listOf("No network address") }.joinToString("\n")
        val devices = apps.firstOrNull { it.key == "com.xiaomi.mitv.smartshare" }
        val options = mutableListOf(
            "Network settings" to { openPlatformSettings(Settings.ACTION_WIRELESS_SETTINGS) },
            "Bluetooth settings" to { openPlatformSettings(Settings.ACTION_BLUETOOTH_SETTINGS) },
            "Phone remote" to { phoneRemote() }
        )
        if (devices != null) options.add("Screen mirroring" to { openApp(devices) })
        val summary = TextView(this).apply {
            text = "${current.title}  ·  ${if (current.internet) "Internet available" else "Internet not verified"}\n" +
                "$addressLines\nBluetooth  ·  ${bluetoothState()}\nPhone remote  ·  ${remoteState()}"
            setPadding(dp(24), dp(8), dp(24), dp(10))
            setTextColor(getColor(R.color.lavender))
            textSize = 15f
        }
        AlertDialog.Builder(this).setTitle("Connections").setView(summary)
            .setItems(options.map { it.first }.toTypedArray()) { _, index -> options[index].second() }
            .setNegativeButton("Close", null).show()
    }

    private fun openPlatformSettings(action: String) {
        val target = Intent(action)
        if (target.resolveActivity(packageManager) != null) open(target)
        else open(Intent(Settings.ACTION_SETTINGS))
    }
    private fun refreshApps(forceRender: Boolean = false) {
        refresh?.cancel()
        refresh = scope.launch {
            val discovered = withContext(Dispatchers.IO) { catalog.discover() }
            if (forceRender || !loaded || apps.map { it.component to it.label } != discovered.map { it.component to it.label }) {
                apps = discovered
                val firstRender = !loaded
                loaded = true
                if (section == Section.APPS || section == Section.INPUTS) render()
                if (firstRender && section == Section.APPS) animateRows(vertical = dp(10).toFloat())
            } else {
                apps = discovered
            }
        }
    }

    private fun getList(key: String) = preferences.getString(key, "").orEmpty()
        .split(',').filter(String::isNotEmpty)

    private fun saveList(key: String, values: List<String>) {
        preferences.edit().putString(key, values.joinToString(",")).apply()
    }

    private fun toggle(key: String, packageName: String) {
        val values = getList(key).toMutableList()
        if (!values.remove(packageName)) values.add(packageName)
        saveList(key, values)
        render()
    }

    private fun orderedApps(): List<AppCatalog.Entry> {
        val defaultOrder = listOf("com.google.android.youtube.tv", "app.netmirror.newtv", "com.android.vending",
            "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "in.startv.hotstar", "com.sonyliv",
            "com.spotify.tv.android", "com.google.android.youtube.tvmusic", "org.videolan.vlc",
            "com.mxtech.videoplayer.ad", "com.alphainventor.filemanager")
        val order = (getList("order") + defaultOrder).distinct().withIndex().associate { it.value to it.index }
        return apps.sortedBy { order[it.key] ?: Int.MAX_VALUE }
    }

    private fun appTile(app: AppCatalog.Entry, row: String) = Tile(
        key = "$row:${app.key}", label = app.label, appCard = true,
        appArtwork = { appArtwork.load(app) },
        state = appArtworkRevision.toString(),
        options = { appOptions(app) },
        action = { openApp(app) }
    )

    private val appColumns: Int
        get() = ((resources.configuration.screenWidthDp - 46) / 145).coerceIn(3, 8)

    private fun appRows(): List<Pair<String, List<Tile>>> {
        val hidden = getList("hidden").toSet()
        val visible = orderedApps().filterNot { it.key in hidden }
        val byKey = visible.associateBy { it.key }
        val pinned = getList("favorites").toSet()
        val favorites = visible.filter { it.key in pinned }
        val recent = getList("recent").mapNotNull(byKey::get)
        val panel = AppsPanelBinding.inflate(layoutInflater, binding.rows, false)
        panel.appSummary.text = when {
            !loaded -> "Loading installed apps…"
            visible.size == 1 -> "1 visible app"
            else -> "${visible.size} visible apps"
        }
        panel.searchApps.tag = "search-apps"
        panel.manageApps.tag = "manage-apps"
        panel.searchApps.setOnClickListener { browseApps(true) }
        panel.manageApps.setOnClickListener { browseApps(false) }
        val featured = recent.firstOrNull() ?: favorites.firstOrNull() ?: visible.firstOrNull()
        if (featured != null) {
            panel.featuredApp.visibility = View.VISIBLE
            panel.featuredLabel.text = featured.label
            panel.featuredAction.text = if (recent.isEmpty()) "Open app" else "Last opened"
            panel.featuredIcon.setImageResource(R.drawable.symbol_apps)
            heroArtwork = scope.launch {
                val image = appArtwork.load(featured) ?: return@launch
                panel.featuredIcon.setImageBitmap(image.bitmap)
            }
            panel.featuredApp.tag = "featured-app"
            panel.featuredApp.contentDescription = "${panel.featuredAction.text} · ${featured.label}"
            panel.featuredApp.setOnClickListener { openApp(featured) }
            panel.featuredApp.setOnLongClickListener { appOptions(featured); true }
        }
        addPanel(panel.root, panel.searchApps, panel.manageApps, panel.featuredApp)
        return buildList {
            add("Favorites" to favorites.map { appTile(it, "favorite") })
            visible.chunked(appColumns).forEachIndexed { index, row ->
                add((if (index == 0) "Installed apps" else "") to row.map { appTile(it, "app") })
            }
            add("Recently opened" to recent.map { appTile(it, "recent") })
        }
    }

    private fun addPanel(panel: View, primary: View, vararg actions: View) {
        val tab = tabs[section.ordinal]
        tab.nextFocusDownId = primary.id
        (listOf(primary) + actions).forEach { action ->
            action.nextFocusUpId = tab.id
            action.tag = resources.getResourceEntryName(action.id)
            bindGlassFocus(action, effectsEnabled, 1.035f)
        }
        header = panel
    }

    private fun refreshChannels() {
        if (channelRefresh?.isActive == true) return
        channelRefresh = scope.launch {
            val found = withContext(Dispatchers.IO) {
                local.smarttv.launcher.iptv.VerifiedCatalog.sync(this@MainActivity, channels)
                channels.list()
            }
            if (channelList != found) {
                val organized = withContext(Dispatchers.Default) { ChannelShelves(found) }
                channelList = found
                channelShelves = organized
                if (section == Section.TV) render()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        idleHandler.removeCallbacks(idleTimer)
        if (hasFocus && binding.idleScreen.visibility != View.VISIBLE) {
            idleHandler.postDelayed(idleTimer, idleDelay)
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        idleHandler.removeCallbacks(idleTimer)
        if (hasWindowFocus() && binding.idleScreen.visibility != View.VISIBLE) {
            idleHandler.postDelayed(idleTimer, idleDelay)
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (binding.idleScreen.visibility == View.VISIBLE && event.action == android.view.KeyEvent.ACTION_DOWN) {
            swallowWakeKey = true
            hideIdleScreen()
            return true
        }
        if (swallowWakeKey) {
            if (event.action == android.view.KeyEvent.ACTION_UP) swallowWakeKey = false
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    internal fun showIdleScreen(previewHour: Int? = null) {
        if (!hasWindowFocus() || binding.idleScreen.visibility == View.VISIBLE) return
        idlePreviewHour = previewHour
        idleFocus = currentFocus
        binding.dashboard.visibility = View.INVISIBLE
        binding.idleScreen.visibility = View.VISIBLE
        applyIdleWallpaper()
    }

    private fun applyIdleWallpaper() {
        val isDay = (idlePreviewHour ?: java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) in 6..17
        val mode = when {
            isDay && effectsEnabled -> WallpaperController.Mode.IDLE_DAY
            isDay -> WallpaperController.Mode.IDLE_DAY_STILL
            effectsEnabled -> WallpaperController.Mode.IDLE_NIGHT
            else -> WallpaperController.Mode.IDLE_NIGHT_STILL
        }
        wallpaper.show(mode, null)
    }

    fun hideIdleScreen(): Boolean {
        if (binding.idleScreen.visibility != View.VISIBLE) return false
        binding.idleScreen.visibility = View.GONE
        binding.dashboard.visibility = View.VISIBLE
        updateWallpaper()
        idleFocus?.takeIf { it.isAttachedToWindow }?.requestFocus() ?: tabs[section.ordinal].requestFocus()
        idleFocus = null
        idlePreviewHour = null
        if (hasWindowFocus()) idleHandler.postDelayed(idleTimer, idleDelay)
        return true
    }

    private fun tvRows(): List<Pair<String, List<Tile>>> {
        val panel = TvPanelBinding.inflate(layoutInflater, binding.rows, false)
        panel.root.layoutParams.height = dp((resources.configuration.screenHeightDp * .34f).toInt().coerceIn(154, 235))
        val tamil = channelShelves.tamil
        val recent = channelShelves.recent
        val last = recent.firstOrNull()
        val spotlight = last ?: channelShelves.popular.firstOrNull()
            ?: channelList.firstOrNull { it.channel.guideId.substringBefore('@') == "GemTV.in" }
            ?: tamil.firstOrNull() ?: channelList.firstOrNull()
        panel.librarySummary.text = "Browse your channels or add a playlist"
        if (spotlight != null) {
            val channel = spotlight.channel
            panel.spotlightName.text = channel.name
            panel.spotlightAction.text = "LIVE TV   /   ${channelList.size} CHANNELS"
            panel.librarySummary.text = (ChannelBrowse.languages(channel) + ChannelBrowse.categories(channel)).joinToString("  ·  ")
            panel.resumeChannel.visibility = View.VISIBLE
            panel.resumeChannel.tag = "hero-channel"
            panel.resumeChannel.text = if (last == null) "Watch live" else "Continue watching"
            panel.resumeChannel.setOnClickListener { openChannel(spotlight, ChannelBrowse.ALL) }
            val logo = ChannelSources.logo(channel.guideId)
            panel.spotlightLogo.setImageResource(logo ?: R.drawable.live_icon)
            heroArtwork = scope.launch {
                if (logo == null && channel.logoUrl.isNotBlank()) {
                    val image = ChannelArtwork.load(channel.logoUrl)
                    if (image != null) {
                        panel.spotlightLogo.setImageBitmap(image)
                        revealArtwork(panel.spotlightLogo)
                    }
                }
                val now = System.currentTimeMillis()
                val programme = withContext(Dispatchers.IO) {
                    if (channel.guideId.isBlank()) null
                    else channels.programmes(channel.guideId).firstOrNull { now in it.start until it.stop }
                }
                if (programme != null) {
                    val elapsed = (now - programme.start) * 100 / (programme.stop - programme.start)
                    panel.programmeTitle.text = programme.title
                    panel.programmeTitle.visibility = View.VISIBLE
                    panel.programmeProgress.visibility = View.VISIBLE
                    panel.programmeProgress.progress = elapsed.toInt()
                    panel.programmeProgress.contentDescription = "$elapsed percent elapsed"
                }
            }
        } else panel.spotlightLogo.setImageResource(R.drawable.live_icon)
        panel.browseChannels.tag = "browse-channels"
        panel.addChannels.tag = "add-channels"
        panel.browseChannels.setOnClickListener { open(Intent(this, IptvActivity::class.java)) }
        panel.addChannels.setOnClickListener {
            open(Intent(this, IptvActivity::class.java).putExtra("show_sources", true))
        }
        val primary = if (spotlight == null) panel.browseChannels else panel.resumeChannel
        addPanel(panel.root, primary, panel.addChannels, if (spotlight == null) panel.resumeChannel else panel.browseChannels)
        return buildList {
            add("Popular channels" to channelShelves.popular.map { channelTile(it, ChannelBrowse.ALL) })
            add("Tamil channels" to tamil.take(24).map { channelTile(it, "Tamil") })
            add("Favorite channels" to channelShelves.favorites.take(24).map { channelTile(it, ChannelBrowse.FAVORITES) })
            add("Recently watched" to recent.take(12).map { channelTile(it, ChannelBrowse.RECENT) })

        }
    }

    private fun revealArtwork(view: View) {
        if (!effectsEnabled || !view.isAttachedToWindow) return
        view.alpha = .35f
        view.animate().alpha(1f).setDuration(180L).start()
    }



    private fun channelTile(item: ChannelStore.Entry, filter: String) = Tile(
        key = "channel:$filter:${item.id}",
        state = item.favorite.toString(),
        label = item.channel.name,
        icon = { ChannelSources.logo(item.channel.guideId)?.let(::getDrawable) },
        detail = item.channel.group.ifBlank { item.channel.language.ifBlank { "Live TV" } },
        banner = true,
        artworkUrl = item.channel.logoUrl,
        options = { channelOptions(item) }
    ) {
        openChannel(item, filter)
    }

    private fun openChannel(item: ChannelStore.Entry, filter: String) {
        open(Intent(this, PlayerActivity::class.java).putExtra("id", item.id).putExtra("group", filter))
    }

    private fun channelOptions(item: ChannelStore.Entry) {
        val favorite = !item.favorite
        AlertDialog.Builder(this).setTitle(item.channel.name)
            .setItems(arrayOf(if (favorite) "Add to favorites" else "Remove from favorites")) { _, _ ->
                scope.launch {
                    withContext(Dispatchers.IO) { channels.setFavorite(item.id, favorite) }
                    refreshChannels()
                }
            }.show()
    }

    private fun render(position: Position? = null) {
        val before = currentFocus
        val contentFocused = before != null && before !in tabs &&
            before !in listOf(binding.status, binding.quickSearch, binding.quickRemote, binding.quickBluetooth)
        val restore = position?.key ?: (before?.tag as? String) ?: focusedKey
        val switched = renderedSection != section
        if (switched) {
            shelves.values.forEach { (_, list) -> list.adapter = null }
            binding.rows.removeAllViews()
            shelves.clear()
            header = null
            settingsPanel = null
            renderedSection = section
            binding.wallpaperScrim.setBackgroundResource(if (section == Section.TV) R.drawable.live_wallpaper_scrim
                else R.drawable.wallpaper_scrim)
        }
        heroArtwork?.cancel()
        val oldHeader = header
        header = null
        tabs.forEachIndexed { index, tab ->
            tab.isSelected = index == section.ordinal
            tab.setTextColor(getColor(if (tab.isSelected) R.color.text_primary else R.color.lavender))
            tab.nextFocusDownId = View.NO_ID
            bindGlassFocus(tab, effectsEnabled, 1.035f)
        }
        listOf(binding.status, binding.quickSearch, binding.quickRemote, binding.quickBluetooth).forEach {
            bindGlassFocus(it, effectsEnabled, 1.035f)
        }
        val rows = when (section) {
            Section.TV -> tvRows()
            Section.APPS -> appRows()
            Section.INPUTS -> inputRows()
            Section.SETTINGS -> {
                header = settingsPanel ?: SettingsPanel(this, settingsPages(), settingsIndex, effectsEnabled) {
                    settingsIndex = it
                    binding.tabSettings.nextFocusDownId = settingsPanel?.firstControl?.id ?: View.NO_ID
                }.also { panel ->
                    panel.layoutParams = LinearLayout.LayoutParams(-1, dp((resources.configuration.screenHeightDp - 82).coerceAtLeast(240)))
                    settingsPanel = panel
                }
                binding.tabSettings.nextFocusDownId = settingsPanel!!.firstControl.id
                emptyList()
            }
        }.filter { it.second.isNotEmpty() }
        if (oldHeader !== header) {
            if (oldHeader != null) binding.rows.removeView(oldHeader)
            header?.let { binding.rows.addView(it, 0) }
        }
        val used = mutableSetOf<String>()
        val counts = mutableMapOf<String, Int>()
        var target: Pair<RecyclerView, Int>? = null
        rows.forEachIndexed { index, (title, tiles) ->
            val count = counts.getOrDefault(title, 0)
            counts[title] = count + 1
            val key = "$title:$count"
            val shelf = shelves.getOrPut(key) { createShelf(title, tiles) }
            val (container, list) = shelf
            val childIndex = index + if (header == null) 0 else 1
            if (binding.rows.indexOfChild(container) != childIndex) {
                binding.rows.removeView(container)
                binding.rows.addView(container, childIndex)
            }
            (list.adapter as TileAdapter).submit(tiles)
            position?.offsets?.get(key)?.let { list.layoutManager?.onRestoreInstanceState(it) }
            val item = tiles.indexOfFirst { it.key == restore }
            if (item >= 0) target = list to item
            used.add(key)
        }
        (shelves.keys - used).forEach { key -> shelves.remove(key)?.let { binding.rows.removeView(it.first) } }
        if (switched) {
            val desired = position?.scroll ?: 0
            val destination = section
            binding.scroll.post { if (section == destination) binding.scroll.scrollTo(0, desired) }
        }
        if (before != null && before.isAttachedToWindow && before.hasFocus() && !switched) return
        if (!(contentFocused || position?.key != null || before == null) || restore == null) return
        if (binding.rows.findViewWithTag<View>(restore)?.requestFocus() == true) return
        target?.let { (list, index) ->
            list.scrollToPosition(index)
            list.post {
                if (list.isAttachedToWindow) list.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
            }
        }
    }

    private fun createShelf(title: String, tiles: List<Tile>): Pair<LinearLayout, RecyclerView> {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
        }
        if (title.isNotEmpty()) container.addView(TextView(this).apply {
            text = title
            textSize = 19f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(getColor(R.color.text_primary))
            setPadding(dp(4), dp(12), 0, dp(5))
        })
        val first = tiles.first()
        val height = when {
            first.appCard -> 125
            first.banner -> 128
            first.deviceCard -> 131
            else -> 88
        }
        val list = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(height))
            layoutManager = LinearLayoutManager(this@MainActivity, RecyclerView.HORIZONTAL, false)
            clipChildren = false
            clipToPadding = false
            val appWidth = (resources.displayMetrics.widthPixels - dp(46)) / appColumns - 2 * dp(5)
            val deviceColumns = ((resources.configuration.screenWidthDp - 46) / 152).coerceIn(3, 7)
            val deviceWidth = (resources.displayMetrics.widthPixels - dp(46)) / deviceColumns - 2 * dp(5)
            adapter = TileAdapter(tiles, effectsEnabled, scope, appCardWidth = appWidth, deviceCardWidth = deviceWidth)
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            isFocusable = false
        }
        container.addView(list)
        return container to list
    }

    private fun inputRows(): List<Pair<String, List<Tile>>> {
        val native = inputs.nativeTvIntent()
        val sources = inputs.sources().filter {
            it.info.isPassthroughInput || (native != null &&
                it.info.serviceInfo.packageName == "com.droidlogic.tvinput" && it.info.id.endsWith("/HW16"))
        }
        val ports = sources.map { source ->
            val kind = when (source.info.type) {
                android.media.tv.TvInputInfo.TYPE_HDMI -> "HDMI"
                android.media.tv.TvInputInfo.TYPE_TUNER -> "Tuner"
                else -> if (source.label.startsWith("HDMI")) "HDMI" else "External input"
            }
            Tile("input:${source.info.id}", source.label, deviceCard = true, state = source.state,
                icon = { getDrawable(if (kind == "HDMI") R.drawable.symbol_hdmi else R.drawable.live_icon) },
                detail = if (kind == "Tuner") "Open antenna TV" else "Switch to $kind") {
                if (source.info.isPassthroughInput) {
                    open(Intent(this, InputActivity::class.java).putExtra("id", source.info.id))
                } else native?.let(::open)
            }
        }
        val media = listOf(
            Triple("com.xiaomi.mitv.mediaexplorer", "USB and local media", R.drawable.symbol_apps),
            Triple("com.xiaomi.mitv.smartshare", "Screen mirroring", R.drawable.symbol_cast)
        ).mapNotNull { (key, label, icon) ->
            apps.firstOrNull { it.key == key }?.let { app ->
                Tile("media:$key", label, icon = { getDrawable(icon) }, detail = "Open device app", deviceCard = true) { openApp(app) }
            }
        }
        val panel = local.smarttv.launcher.databinding.InputsPanelBinding.inflate(layoutInflater, binding.rows, false)
        val connected = sources.count { it.state == "Connected" }
        panel.inputSummary.text = if (ports.isEmpty()) "No external TV sources detected"
            else "${ports.size} TV inputs  ·  $connected connected"
        header = panel.root
        return listOf("TV connections" to ports, "Media and devices" to media)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun settingsPages(): List<SettingsPage> {
        fun platform(name: String, action: String): Pair<String, () -> Unit> = name to { openPlatformSettings(action) }
        return listOf(
            SettingsPage("Network and Internet", {
                val link = connection()
                listOf(link.title, if (link.internet) "Internet available" else "Internet not verified")
                    .plus(link.addresses).joinToString("\n")
            }, listOf(platform("Open network settings", Settings.ACTION_WIRELESS_SETTINGS),
                platform("Open Wi-Fi settings", Settings.ACTION_WIFI_SETTINGS))),
            SettingsPage("Bluetooth", { bluetoothState() },
                listOf(platform("Open Bluetooth settings", Settings.ACTION_BLUETOOTH_SETTINGS))),
            SettingsPage("Display", {
                val screen = resources.displayMetrics
                "${screen.widthPixels} × ${screen.heightPixels}  ·  ${screen.densityDpi} dpi"
            }, listOf(platform("Open display settings", Settings.ACTION_DISPLAY_SETTINGS))),
            SettingsPage("Sound", {
                val sound = getSystemService(android.media.AudioManager::class.java)
                val stream = android.media.AudioManager.STREAM_MUSIC
                "Media volume  ${sound.getStreamVolume(stream)} / ${sound.getStreamMaxVolume(stream)}"
            }, listOf(platform("Open sound settings", Settings.ACTION_SOUND_SETTINGS))),
            SettingsPage("Applications", { "${apps.size} installed apps" }, listOf(
                "Manage launcher apps" to { browseApps(false) },
                platform("Open Android app settings", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))),
            SettingsPage("Appearance", {
                val mode = when (wallpaperMode) {
                    WallpaperController.Mode.LIVE -> "Neon Waves Miami · Animated"
                    WallpaperController.Mode.STILL -> "Neon Waves Miami · Still"
                    WallpaperController.Mode.GRADIENT -> "Dark gradient"
                    WallpaperController.Mode.PHOTO -> "Custom photo"
                    else -> "Idle screen"
                }
                "$mode\n${if (effectsEnabled) "Motion enabled" else "Motion reduced"}"
            }, listOf("Change wallpaper and motion" to { appearance() })),
            SettingsPage("Phone remote", { "${remoteState()}\n${remote?.url.orEmpty()}" },
                listOf("Open pairing controls" to { phoneRemote() })),
            SettingsPage("Storage", {
                val space = StatFs(filesDir.path)
                "${Formatter.formatFileSize(this, space.availableBytes)} available"
            }, listOf(platform("Open storage settings", Settings.ACTION_INTERNAL_STORAGE_SETTINGS))),
            SettingsPage("Accessibility", { if (effectsEnabled) "Launcher effects enabled" else "Launcher effects reduced" },
                listOf(platform("Open accessibility settings", Settings.ACTION_ACCESSIBILITY_SETTINGS))),
            SettingsPage("Device information", { "${Build.MANUFACTURER} ${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE}" },
                listOf(platform("Open device information", Settings.ACTION_DEVICE_INFO_SETTINGS),
                    platform("Open Android settings", Settings.ACTION_SETTINGS))),
            SettingsPage("Diagnostics", { "${inputs.sources().size} registered TV inputs\n${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}" },
                listOf("View device diagnostics" to { diagnostics() }))
        )
    }

    private fun phoneRemote() {
        if (!connection().wifiConnected || PhoneServer.localEndpoint(this) == null) {
            pairDialog?.dismiss()
            updateStatus()
            AlertDialog.Builder(this).setTitle("Wi-Fi required")
                .setMessage("Connect the TV to Wi-Fi to use Phone remote.")
                .setPositiveButton("Wi-Fi settings") { _, _ -> openPlatformSettings(Settings.ACTION_WIFI_SETTINGS) }
                .setNegativeButton("Close", null).show()
            return
        }
        val launcher = application as LauncherApplication
        if (!launcher.phoneRemoteEnabled) launcher.startPhoneRemote()
        showRemoteState()
    }

    private fun showRemoteState() {
        pairDialog?.dismiss()
        updateStatus()
        val running = remote
        if (running?.canPair() == true) {
            showPairing(running)
            return
        }
        val dialog = AlertDialog.Builder(this).setTitle("Phone remote · ${remoteState()}")
            .setMessage(running?.url ?: "Waiting for a Wi-Fi or Ethernet address. Pairing will update automatically.")
            .setPositiveButton("Close", null)
            .setNeutralButton("Stop remote") { _, _ -> stopRemote() }
        if (running != null) dialog.setNegativeButton("New PIN") { _, _ -> startRemote() }
        showRemoteDialog(dialog.create())
    }

    private fun startRemote() {
        (application as LauncherApplication).startPhoneRemote()
        showRemoteState()
    }

    fun phoneAddressChanged() {
        updateStatus()
        if (pairDialog?.isShowing == true) {
            if ((application as LauncherApplication).phoneRemoteEnabled) showRemoteState()
            else pairDialog?.dismiss()
        }
    }

    private fun showPairing(server: PhoneServer) {
        pairDialog?.dismiss()
        val qr = QRCodeWriter().encode(server.url, BarcodeFormat.QR_CODE, 240, 240)
        val pixels = IntArray(qr.width * qr.height) { index ->
            if (qr[index % qr.width, index / qr.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        val panel = local.smarttv.launcher.databinding.PhonePairingBinding.inflate(layoutInflater)
        panel.pairQr.setImageBitmap(Bitmap.createBitmap(pixels, qr.width, qr.height, Bitmap.Config.ARGB_8888))
        panel.pairPin.text = server.pin
        panel.pairAddress.text = server.url
        panel.pairNetwork.text = "${server.endpoint.transport}  ·  ${remoteState()}"
        val dialog = AlertDialog.Builder(this).setView(panel.root)
            .setPositiveButton("Close", null)
            .setNegativeButton("New PIN") { _, _ -> startRemote() }
            .setNeutralButton("Stop remote") { _, _ -> stopRemote() }.create()
        showRemoteDialog(dialog)
        dialog.window?.setLayout(dp((resources.configuration.screenWidthDp * .72f).toInt().coerceAtMost(700)), -2)
    }

    private fun showRemoteDialog(dialog: AlertDialog) {
        pairDialog = dialog
        dialog.setOnDismissListener { if (pairDialog === dialog) pairDialog = null }
        showOverlay(dialog)
    }

    private fun showOverlay(dialog: AlertDialog) {
        if (effectsEnabled) dialog.window?.setWindowAnimations(R.style.LauncherOverlayMotion)
        dialog.show()
    }

    fun phonePaired() {
        pairDialog?.dismiss()
        updateStatus()
        Toast.makeText(this, "Phone remote connected", Toast.LENGTH_SHORT).show()
    }

    fun showTvFromRemote() = showSection(Section.TV)

    private fun stopRemote() {
        pairDialog?.dismiss()
        (application as LauncherApplication).stopPhoneRemote()
        updateStatus()
    }

    private fun diagnostics() {
        val memory = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val resolution = resources.displayMetrics
        val message = buildString {
            appendLine("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine(Build.SUPPORTED_ABIS.joinToString())
            appendLine("${resolution.widthPixels} × ${resolution.heightPixels} · ${apps.size} apps")
            appendLine("RAM available  ${Formatter.formatFileSize(this@MainActivity, memory.availMem)}")
            appendLine("Storage available  ${Formatter.formatFileSize(this@MainActivity, StatFs(filesDir.path).availableBytes)}")
            inputs.sources().forEach { appendLine("${it.label}  ·  ${it.state}\n${it.info.id}") }
        }
        AlertDialog.Builder(this).setTitle("Device diagnostics").setMessage(message)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun browseApps(search: Boolean) {
        if (!search) {
            showResults(orderedApps()); return
        }
        val field = EditText(this).apply { hint = "App name"; setSingleLine() }
        val dialog = AlertDialog.Builder(this).setTitle("Search apps").setView(field)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Search") { _, _ ->
                showResults(orderedApps().filter { it.label.contains(field.text.toString().trim(), ignoreCase = true) })
            }.create()
        field.requestFocus()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
    }

    private fun showResults(results: List<AppCatalog.Entry>) {
        val builder = AlertDialog.Builder(this).setTitle("Apps").setNegativeButton("Close", null)
        if (results.isEmpty()) builder.setMessage("No matching apps")
        else builder.setItems(results.map { it.label }.toTypedArray()) { _, which -> appOptions(results[which], true) }
        builder.show()
    }

    private fun appOptions(app: AppCatalog.Entry, includeOpen: Boolean = false) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (includeOpen) actions.add("Open" to { openApp(app) })
        actions.add((if (app.key in getList("favorites")) "Remove from favorites" else "Add to favorites") to
            { toggle("favorites", app.key) })
        actions.add((if (app.key in getList("hidden")) "Show on Home" else "Hide from Home") to
            { toggle("hidden", app.key) })
        actions.add("Move to front" to {
            saveList("order", listOf(app.key) + orderedApps().map { it.key }.filterNot { it == app.key })
            render()
        })
        actions.add("App information" to { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.key}"))) })
        actions.add("Uninstall" to { open(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.key}"))) })
        showOverlay(AlertDialog.Builder(this).setTitle(app.label)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .setNegativeButton("Close", null).create())
    }

    private fun openApp(app: AppCatalog.Entry) {
        if (open(app.intent())) {
            saveList("recent", (listOf(app.key) + getList("recent")).distinct().take(8))
            if (section == Section.APPS) render()
        }
    }

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (error: android.content.ActivityNotFoundException) {
        Toast.makeText(this, "This shortcut is unavailable", Toast.LENGTH_SHORT).show()
        false
    } catch (error: SecurityException) {
        Toast.makeText(this, "Android blocked this shortcut", Toast.LENGTH_SHORT).show()
        false
    }

    private companion object {
        const val PHOTO_REQUEST = 1
    }
}
