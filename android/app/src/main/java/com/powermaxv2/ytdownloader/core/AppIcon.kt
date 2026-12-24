package com.powermaxv2.ytdownloader.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** The icon on the launcher: one activity-alias per icon in the manifest, exactly one of them enabled. */
object AppIcon {
    private const val DEFAULT = "com.powermaxv2.ytdownloader.MainActivity"

    internal fun alias(look: Look): String = when (look) {
        Look.PIXEL -> "com.powermaxv2.ytdownloader.IconPixel"
        Look.NOTEBOOK -> "com.powermaxv2.ytdownloader.IconNotebook"
        Look.NEON -> "com.powermaxv2.ytdownloader.IconNeon"
        else -> DEFAULT
    }

    /** Shows the icon of [settings]; does nothing when it is already there. The launcher may take a few seconds. */
    fun apply(context: Context, settings: Settings) {
        val wanted = if (settings.matchIcon) alias(settings.look) else DEFAULT
        val pm = context.packageManager
        val all = Look.entries.map(::alias).distinct()
        fun set(name: String, on: Boolean) {
            val component = ComponentName(context.packageName, name)
            // "Default" is enabled for the first alias only (see the manifest).
            val target = when {
                on == (name == DEFAULT) -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                on -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            if (pm.getComponentEnabledSetting(component) != target) pm.setComponentEnabledSetting(component, target, PackageManager.DONT_KILL_APP)
        }
        runCatching {
            // The new one first: there is always a way into the app.
            set(wanted, true)
            all.filter { it != wanted }.forEach { set(it, false) }
        }
    }
}
