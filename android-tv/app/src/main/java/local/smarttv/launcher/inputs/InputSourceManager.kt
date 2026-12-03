package local.smarttv.launcher.inputs

import android.content.Context
import android.content.Intent
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager

class InputSourceManager(private val context: Context) {
    private val manager = context.getSystemService(TvInputManager::class.java)

    data class Source(val info: TvInputInfo, val label: String, val state: String)

    fun sources(): List<Source> = manager?.tvInputList.orEmpty()
        .filter { it.parentId == null }
        .map { info ->
            val label = if (info.serviceInfo.packageName == "com.droidlogic.tvinput") {
                when (info.id.substringAfterLast('/')) {
                    "HW5" -> "HDMI 1"
                    "HW6" -> "HDMI 2"
                    "HW7" -> "HDMI 3"
                    "HW1" -> "AV"
                    "HW16" -> "Antenna TV"
                    else -> null
                }
            } else null
            val state = when (runCatching { manager?.getInputState(info.id) }.getOrNull()) {
                TvInputManager.INPUT_STATE_CONNECTED -> "Connected"
                TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "Standby"
                TvInputManager.INPUT_STATE_DISCONNECTED -> "Disconnected"
                else -> "Unknown"
            }
            Source(info, label ?: info.loadLabel(context).toString(), state)
        }.sortedWith(compareBy({ !it.label.startsWith("HDMI") }, { it.label }))

    fun nativeTvIntent(): Intent? = context.packageManager.getLeanbackLaunchIntentForPackage("com.android.tv")
}
