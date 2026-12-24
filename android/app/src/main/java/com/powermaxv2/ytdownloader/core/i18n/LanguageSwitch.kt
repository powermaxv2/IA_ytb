package com.powermaxv2.ytdownloader.core.i18n

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.powermaxv2.ytdownloader.GulpActivity
import com.powermaxv2.ytdownloader.core.widget.ToolsWidget
import java.util.Locale

/** The language chosen in Réglages → Langue: kept apart from the other settings, because it is read before them. */
object LanguageSwitch {
    private const val FILE = "language"
    private const val KEY = "language"
    private const val RESTARTED = "language_restarted"

    /** The language chosen by the user; null: the phone's. */
    fun chosen(context: Context): Language? =
        Language.byName(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null))

    /** The language Gulp should be in now. */
    fun wanted(context: Context): Language = Lang.forced ?: chosen(context) ?: Language.forPhone(Locale.getDefault())

    /** Called by the App before anything else. */
    fun start(context: Context) = Lang.use(wanted(context)) { context.assets.open(it) }

    /** Saves the choice; Gulp restarts when it changes what is on screen. */
    fun choose(activity: Activity, language: Language?) {
        // Written at once: the process stops right after.
        activity.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, language?.name).commit()
        if (wanted(activity) != Lang.current) restart(activity)
    }

    /** The phone changed language while Gulp was in memory: true when it is restarting to follow it. */
    fun follow(activity: Activity): Boolean {
        if (activity.intent?.getBooleanExtra(RESTARTED, false) == true) {
            // Once: a second restart in a row would never end.
            ToolsWidget.updateAll(activity)
            return false
        }
        if (wanted(activity) == Lang.current) return false
        restart(activity)
        return true
    }

    private fun restart(activity: Activity) {
        val intent = Intent.makeRestartActivityTask(ComponentName(activity, GulpActivity::class.java)).putExtra(RESTARTED, true)
        activity.startActivity(intent)
        activity.finishAffinity()
        Runtime.getRuntime().exit(0)
    }
}
