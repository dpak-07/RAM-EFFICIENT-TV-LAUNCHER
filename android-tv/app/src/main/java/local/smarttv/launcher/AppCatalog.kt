package local.smarttv.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo

class AppCatalog(private val context: Context) {
    data class Entry(val label: String, val component: ComponentName, val result: ResolveInfo) {
        val key: String get() = component.packageName
        fun intent() = Intent(Intent.ACTION_MAIN).setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }

    fun discover(): List<Entry> {
        val manager = context.packageManager
        return listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
            .flatMap { category -> manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0) }
            .filter { it.activityInfo.exported && it.activityInfo.packageName != context.packageName }
            .map {
                Entry(it.loadLabel(manager).toString(),
                    ComponentName(it.activityInfo.packageName, it.activityInfo.name), it)
            }.distinctBy { it.key }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }
}
