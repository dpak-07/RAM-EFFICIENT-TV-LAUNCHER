package local.smarttv.launcher

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.graphics.Bitmap
import local.smarttv.launcher.iptv.ChannelStore
import local.smarttv.launcher.iptv.PlayerActivity
import local.smarttv.launcher.iptv.VerifiedCatalog
import android.content.res.Configuration
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import local.smarttv.launcher.databinding.ActivityMainBinding
import local.smarttv.launcher.databinding.AppCardBinding
import local.smarttv.launcher.databinding.AppsPanelBinding
import local.smarttv.launcher.databinding.InputsPanelBinding
import local.smarttv.launcher.databinding.TvPanelBinding
import local.smarttv.launcher.remote.LauncherApplication
import local.smarttv.launcher.remote.PhoneServer

class ViewportInstrumentation : Instrumentation() {
    private var playback = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        playback = arguments?.getString("playback") == "true"
        start()
    }

    override fun onStart() {
        val report = Bundle()
        val results = ArrayList<String>()
        if (playback) {
            smokePlayback(report, results)
            return
        }
        val result = runCatching {
            runOnMainSync {
                for ((width, height, density) in listOf(Triple(1920, 1080, 320), Triple(3840, 2160, 640),
                    Triple(3840, 2160, 320))) {
                    val config = Configuration(targetContext.resources.configuration).apply {
                        densityDpi = density
                        screenWidthDp = width * 160 / density
                        screenHeightDp = height * 160 / density
                        smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
                    }
                    try {
                        validate(targetContext.createConfigurationContext(config), width, height, density)
                        results.add("${width}x$height @ $density dpi passed")
                    } catch (error: Throwable) {
                        results.add("${width}x$height @ $density dpi failed: ${error.message}")
                    }
                }
            }
            check(results.size == 3 && results.all { it.endsWith("passed") })
            runOnMainSync { verifyRemoteRebinding() }
            results.add("Remote listener rebind and link loss passed")
        }
        report.putString("stream", "\n" + results.joinToString("\n") + "\n" +
            (result.exceptionOrNull()?.stackTraceToString() ?: ""))
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
    }

    private fun smokePlayback(report: Bundle, results: MutableList<String>) {
        val failure = runCatching {
            val store = ChannelStore(targetContext)
            VerifiedCatalog.sync(targetContext, store)
            val entries = store.list()
            check(entries.isNotEmpty())
            for ((index, channel) in entries.withIndex()) {
                val activity = startActivitySync(Intent(targetContext, PlayerActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("id", channel.id)
                    .putExtra("validation", true)) as PlayerActivity
                try {
                    val deadline = SystemClock.elapsedRealtime() + 42_000L
                    var first: Triple<Boolean, Long, Int>? = null
                    var startedAt = 0L
                    var snapshot: Triple<Boolean, Long, Int>? = null
                    while (SystemClock.elapsedRealtime() < deadline) {
                        runOnMainSync { snapshot = activity.validationSample() }
                        val current = requireNotNull(snapshot)
                        if (current.first && current.third > 0) {
                            val start = first ?: current.also { first = it; startedAt = SystemClock.elapsedRealtime() }
                            if (SystemClock.elapsedRealtime() - startedAt >= 15_000L && current.third - start.third >= 120) {
                                results += "${channel.channel.name}: Media3 passed 15 seconds (${current.third - start.third} advancing frames)"
                                saveScreenshot("verified_tv_${index + 1}.png")
                                break
                            }
                        } else first = null
                        SystemClock.sleep(450)
                    }
                    if (results.none { it.startsWith("${channel.channel.name}:") }) {
                        results += "${channel.channel.name}: Media3 failed to sustain 15 seconds"
                    }
                } finally {
                    runOnMainSync { activity.finish() }
                    SystemClock.sleep(700)
                }
            }
            val home = startActivitySync(Intent(targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            SystemClock.sleep(1600)
            for ((hour, name) in listOf(12 to "day", 0 to "night")) {
                runOnMainSync { home.showIdleScreen(hour) }
                SystemClock.sleep(3500)
                runOnMainSync {
                    check(home.findViewById<View>(R.id.idle_screen).isShown)
                    check(home.findViewById<View>(R.id.wallpaper).visibility == View.INVISIBLE)
                }
                saveScreenshot("screensaver_$name.png")
                runOnMainSync {
                    home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
                    home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
                    check(!home.findViewById<View>(R.id.idle_screen).isShown)
                }
                results += "Screensaver $name: video displayed and D-pad restored launcher"
            }
        }.exceptionOrNull()
        report.putString("stream", "\n" + results.joinToString("\n") + "\n" + (failure?.stackTraceToString() ?: ""))
        finish(if (failure == null && results.none { "failed" in it }) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
    }

    private fun saveScreenshot(name: String) {
        uiAutomation.takeScreenshot()?.let { bitmap ->
            targetContext.openFileOutput(name, Context.MODE_PRIVATE).use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, it)
            }
            bitmap.recycle()
        }
    }

    private fun verifyRemoteRebinding() {
        val app = targetContext.applicationContext as LauncherApplication
        try {
            app.startPhoneRemote()
            // Simulated addresses exercise the listener lifecycle without touching the TV's network.
            app.rebindPhoneRemote(PhoneServer.Endpoint("127.0.0.1", "Wi-Fi"))
            val previous = requireNotNull(app.phoneServer)
            check(previous.isAlive)
            app.rebindPhoneRemote(PhoneServer.Endpoint("127.0.0.2", "Ethernet"))
            val current = requireNotNull(app.phoneServer)
            check(!previous.isAlive && current.isAlive && current.url == "http://127.0.0.2:8765")
            check(!current.isPaired())
            app.rebindPhoneRemote(null)
            check(app.phoneRemoteEnabled && app.phoneServer == null && !current.isAlive)
            app.rebindPhoneRemote(PhoneServer.Endpoint("127.0.0.1", "Wi-Fi"))
            check(app.phoneServer?.isAlive == true)
        } finally {
            app.stopPhoneRemote()
        }
    }

    private fun validate(display: Context, width: Int, height: Int, density: Int) {
        val context = ContextThemeWrapper(display, R.style.LauncherTheme)
        val resources = context.resources
        check(resources.displayMetrics.densityDpi == density)
        val inflater = LayoutInflater.from(context)
        val home = ActivityMainBinding.inflate(inflater)
        val tv = TvPanelBinding.inflate(inflater, home.rows, false)
        tv.root.layoutParams.height = (resources.configuration.screenHeightDp * .34f).toInt()
            .coerceIn(154, 235).let { (it * resources.displayMetrics.density + .5f).toInt() }
        tv.spotlightName.text = "DD Tamil HD"
        tv.librarySummary.text = "Tamil  ·  News"
        tv.resumeChannel.text = "Continue watching"
        tv.resumeChannel.visibility = View.VISIBLE
        val apps = AppsPanelBinding.inflate(inflater, home.rows, false)
        apps.featuredApp.visibility = View.VISIBLE
        apps.featuredLabel.text = "Sample app"
        val inputs = InputsPanelBinding.inflate(inflater, home.rows, false)
        home.status.text = "Ethernet  12:00 AM"
        home.rows.addView(tv.root)
        home.rows.addView(apps.root)
        home.rows.addView(inputs.root)
        val cards = LinearLayout(context)
        repeat(5) { index ->
            val card = AppCardBinding.inflate(inflater, cards, false)
            card.label.text = "App ${index + 1}"
            cards.addView(card.root)
        }
        home.rows.addView(cards)
        measure(home.root, width, height)
        listOf(home.tabTv, home.tabApps, home.tabInputs, home.tabSettings, home.quickSearch,
            home.quickRemote, home.quickBluetooth, home.status).forEach { checkChild(home.navigation, it) }
        checkChild(home.rows, tv.root)
        checkChild(home.rows, apps.root)
        checkChild(home.rows, inputs.root)
        checkChild(tv.resumeChannel.parent as ViewGroup, tv.resumeChannel)
        checkChild(tv.addChannels.parent as ViewGroup, tv.addChannels)
        checkChild(apps.root, apps.featuredApp)
        repeat(cards.childCount) { checkChild(cards, cards.getChildAt(it)) }
        val settings = SettingsPanel(context, listOf(SettingsPage("Display", { "${width} × $height" },
            listOf("Open display settings" to {}))), 0, false) {}
        measure(settings, home.rows.width, home.scroll.height)
        check(settings.firstControl.width > 0 && settings.firstControl.height > 0)
    }

    private fun measure(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    private fun checkChild(parent: ViewGroup, child: View) {
        check(child.width > 0 && child.left >= 0 && child.right <= parent.width) {
            "${child.javaClass.simpleName} exceeds the parent width ${parent.width}: ${child.left}..${child.right}"
        }
    }
}
