package local.smarttv.launcher.inputs

import android.app.Activity
import android.media.tv.TvContract
import android.media.tv.TvView
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import android.graphics.Color
import android.util.Log

class InputActivity : Activity() {
    private lateinit var tv: TvView
    private lateinit var message: TextView
    private lateinit var source: InputSourceManager.Source
    private val timeout = Runnable { report("Waiting for signal") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = InputSourceManager(this).sources()
            .firstOrNull { it.info.id == intent.getStringExtra("id") && it.info.isPassthroughInput }
            ?: run { finish(); return }
        tv = TvView(this)
        message = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(0xcc101820.toInt())
            textSize = 20f
            setPadding(24, 14, 24, 14)
        }
        setContentView(FrameLayout(this).apply {
            addView(tv, FrameLayout.LayoutParams(-1, -1))
            addView(message, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        })
        tv.setCallback(object : TvView.TvInputCallback() {
            override fun onVideoAvailable(inputId: String) {
                message.removeCallbacks(timeout)
                message.text = ""
                message.visibility = android.view.View.GONE
                Log.i("LauncherInput", "${source.label}: video available")
            }
            override fun onVideoUnavailable(inputId: String, reason: Int) {
                Log.i("LauncherInput", "${source.label}: video unavailable (reason $reason)")
                report(if (reason == 1 || reason == 2) "Waiting for signal" else "No video signal")
            }
            override fun onConnectionFailed(inputId: String) = report("Input unavailable")
            override fun onDisconnected(inputId: String) = report("Input disconnected")
        })
    }

    override fun onStart() {
        super.onStart()
        if (!::tv.isInitialized) return
        report("Connecting")
        Log.i("LauncherInput", "Tuning ${source.info.id}")
        try {
            tv.tune(source.info.id, TvContract.buildChannelUriForPassthroughInput(source.info.id))
            message.postDelayed(timeout, 6000)
        } catch (error: RuntimeException) {
            Log.w("LauncherInput", "Could not tune", error)
            report("Input unavailable")
        }
    }

    override fun onStop() {
        if (::tv.isInitialized) {
            message.removeCallbacks(timeout)
            tv.reset()
        }
        super.onStop()
    }

    private fun report(status: String) {
        message.visibility = android.view.View.VISIBLE
        message.text = "${source.label}  •  $status\nPress Back to return"
    }
}
