package local.smarttv.launcher.remote

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import local.smarttv.launcher.MainActivity
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import java.lang.ref.WeakReference

class LauncherApplication : Application(), Application.ActivityLifecycleCallbacks {
    private var foreground = WeakReference<Activity>(null)
    private val handler = Handler(Looper.getMainLooper())
    private val expireRemote = Runnable {
        stopPhoneRemote()
        (foreground.get() as? MainActivity)?.phoneAddressChanged()
    }
    var phoneRemoteEnabled = false
        private set
    var phoneServer: PhoneServer? = null
        private set
    private val refreshRemote = Runnable { updatePhoneAddress() }
    private inner class LanUpdates : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) = scheduleRemoteRefresh()
        override fun onLost(network: android.net.Network) = scheduleRemoteRefresh()
        override fun onCapabilitiesChanged(network: android.net.Network, capabilities: android.net.NetworkCapabilities) =
            scheduleRemoteRefresh()
        override fun onLinkPropertiesChanged(network: android.net.Network, properties: android.net.LinkProperties) =
            scheduleRemoteRefresh()
    }

    fun startPhoneRemote() {
        stopPhoneRemote()
        phoneRemoteEnabled = true
        handler.postDelayed(expireRemote, 4 * 60 * 60 * 1000L)
        rebindPhoneRemote(PhoneServer.localEndpoint(this), notify = false)
    }

    private fun scheduleRemoteRefresh() {
        handler.removeCallbacks(refreshRemote)
        handler.postDelayed(refreshRemote, 250L)
    }

    private fun updatePhoneAddress() {
        val endpoint = PhoneServer.localEndpoint(this)
        if (endpoint == null && phoneRemoteEnabled) {
            stopPhoneRemote()
            (foreground.get() as? MainActivity)?.phoneAddressChanged()
            return
        }
        rebindPhoneRemote(endpoint)
    }

    internal fun rebindPhoneRemote(endpoint: PhoneServer.Endpoint?, notify: Boolean = true) {
        if (!phoneRemoteEnabled) return
        if (phoneServer?.endpoint == endpoint) return
        phoneServer?.close()
        phoneServer = null
        if (endpoint != null) {
            val server = PhoneServer(this, endpoint) { (foreground.get() as? MainActivity)?.phonePaired() }
            try {
                server.start(3500, true)
                phoneServer = server
            } catch (error: java.io.IOException) {
                server.close()
                android.util.Log.w("LauncherRemote", "Could not bind the remote to the LAN address", error)
                handler.postDelayed(refreshRemote, 2500L)
            }
        }
        if (notify) (foreground.get() as? MainActivity)?.phoneAddressChanged()
    }

    fun stopPhoneRemote() {
        phoneRemoteEnabled = false
        handler.removeCallbacks(expireRemote)
        handler.removeCallbacks(refreshRemote)
        phoneServer?.close()
        phoneServer = null
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(this)
        val networks = getSystemService(android.net.ConnectivityManager::class.java)
        networks.registerDefaultNetworkCallback(LanUpdates(), handler)
        networks.registerNetworkCallback(android.net.NetworkRequest.Builder()
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            .build(), LanUpdates(), handler)
    }

    fun command(name: String): Boolean {
        val activity = foreground.get()
        if (activity is MainActivity && activity.hideIdleScreen()) return true
        when (name) {
            "volumeUp", "volumeDown", "mute" -> {
                val level = when (name) {
                    "volumeUp" -> AudioManager.ADJUST_RAISE
                    "volumeDown" -> AudioManager.ADJUST_LOWER
                    else -> AudioManager.ADJUST_TOGGLE_MUTE
                }
                getSystemService(AudioManager::class.java)
                    .adjustStreamVolume(AudioManager.STREAM_MUSIC, level, AudioManager.FLAG_SHOW_UI)
            }
            "home" -> {
                val current = activity ?: return false
                if (current is MainActivity) {
                    current.showTvFromRemote()
                } else {
                    current.startActivity(Intent(current, MainActivity::class.java)
                        .putExtra("launch_tv_panel", true)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            }
            "back" -> {
                val current = activity ?: return false
                if (!current.hasWindowFocus()) return false
                current.onBackPressed()
            }
            else -> {
                val current = activity ?: return false
                if (!current.hasWindowFocus()) return false
                return dispatchRemoteKey(current, keys[name] ?: return false)
            }
        }
        return true
    }

    private fun dispatchRemoteKey(activity: Activity, key: Int): Boolean {
        val root = activity.window.decorView
        if (activity.currentFocus == null) {
            val candidates = ArrayList<View>()
            root.addFocusables(candidates, View.FOCUS_FORWARD, View.FOCUSABLES_ALL)
            candidates.firstOrNull { it.isFocusableInTouchMode }?.requestFocus()
        }
        val focused = activity.currentFocus
        val now = SystemClock.uptimeMillis()
        val handledDown = activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0))
        val handledUp = activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0))
        if (handledDown || handledUp || focused !== activity.currentFocus) return true

        // ViewRoot normally performs directional focus search after dispatch. The LAN remote
        // sends events within this Activity and therefore performs that final step itself.
        val direction = when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            else -> null
        }
        if (direction != null) {
            val next = focused?.focusSearch(direction)
            if (next != null) next.requestFocus(direction)
            return focused != null
        }
        return key == KeyEvent.KEYCODE_DPAD_CENTER && focused?.performClick() == true
    }

    override fun onActivityResumed(activity: Activity) { foreground = WeakReference(activity) }
    override fun onActivityPaused(activity: Activity) {
        if (foreground.get() === activity) foreground.clear()
    }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    companion object {
        private val keys = mapOf(
            "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN,
            "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
            "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "channelUp" to KeyEvent.KEYCODE_CHANNEL_UP,
            "channelDown" to KeyEvent.KEYCODE_CHANNEL_DOWN, "playPause" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        )
        val commands = keys.keys + setOf("home", "back", "volumeUp", "volumeDown", "mute")
    }
}
