package dev.finall.hyperremind.util

import android.content.Context
import android.os.Build
import android.provider.Settings
import dev.finall.hyperremind.model.IslandProtocolMode

object HyperOsDetector {

    fun isHyperOs(context: Context): Boolean {
        val protocol = runCatching {
            Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
        }.getOrDefault(0)
        if (protocol > 0) return true

        val miOsName = getSystemProperty("ro.mi.os.version.name")
        if (miOsName.isNotBlank()) return true

        val miuiVersion = getSystemProperty("ro.miui.ui.version.name")
        if (miuiVersion.isNotBlank()) return true

        return Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) &&
            Build.VERSION.SDK_INT >= 34
    }

    fun hyperOsVersionLabel(): String {
        val miOs = getSystemProperty("ro.mi.os.version.name")
        if (miOs.isNotBlank()) {
            val inc = getSystemProperty("ro.build.version.incremental")
            return if (inc.isNotBlank()) "HyperOS $miOs ($inc)" else "HyperOS $miOs"
        }
        val miui = getSystemProperty("ro.miui.ui.version.name")
        if (miui.isNotBlank()) return "MIUI $miui"
        return "Android ${Build.VERSION.RELEASE}"
    }

    fun shouldUseFocusCountdown(context: Context, mode: IslandProtocolMode): Boolean = when (mode) {
        IslandProtocolMode.AUTO_HYPEROS -> isHyperOs(context)
        IslandProtocolMode.FOCUS_PRIORITY -> true
        IslandProtocolMode.NATIVE_PROMOTED_ONLY -> false
    }

    private fun getSystemProperty(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val method = cls.getMethod("get", String::class.java, String::class.java)
        (method.invoke(null, key, "") as? String).orEmpty().trim()
    }.getOrDefault("")
}
