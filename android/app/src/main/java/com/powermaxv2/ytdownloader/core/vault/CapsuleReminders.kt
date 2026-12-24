package com.powermaxv2.ytdownloader.core.vault

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.GulpActivity
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The reminder of the day a capsule opens. It works with the vault shut, so it knows only a random id and a time, and
 * its words say nothing: no title, no "capsule", no "coffre". One inexact alarm, as for the warranties.
 */
@SuppressLint("MissingPermission") // notify() is guarded by allowed().
object CapsuleReminders {
    const val ACTION_REMIND = "com.powermaxv2.ytdownloader.vault.REMIND"
    private const val CHANNEL = "appointments"
    private const val ALARM_CODE = 60_001

    /** Next to the warranties' one, under those of Minuteur et chrono. */
    private const val NOTIFICATION = 2_401
    private const val PREFS = "appointments"
    private const val KEY_WAITING = "waiting"

    /** Notifications (and this channel) are on. */
    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannelCompat(CHANNEL) ?: return true
        return channel.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    @Synchronized
    fun set(context: Context, id: String, at: Long) = save(context, waiting(context) + (id to at))

    /** The capsule was opened or deleted. */
    @Synchronized
    fun cancel(context: Context, id: String) {
        val left = waiting(context) - id
        save(context, left)
        if (CapsulePlan.due(left, System.currentTimeMillis()).isEmpty()) {
            runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION) }
        }
    }

    @Synchronized
    fun clear(context: Context) {
        save(context, emptyMap())
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION) }
    }

    /** Shows the reminder when a day has come, and sets the alarm of the next one. Blocking (small preferences). */
    @Synchronized
    fun sync(context: Context) {
        val all = waiting(context)
        if (all.isEmpty()) return
        val due = CapsulePlan.due(all, System.currentTimeMillis())
        // Kept while the notifications are off: it shows at the next launch once they are back.
        save(context, if (due.isNotEmpty() && allowed(context) && show(context)) all - due else all)
    }

    private fun waiting(context: Context): Map<String, Long> =
        CapsulePlan.decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_WAITING, null))

    private fun save(context: Context, waiting: Map<String, Long>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_WAITING, CapsulePlan.encode(waiting)).apply()
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val alarm = PendingIntent.getBroadcast(
            context,
            ALARM_CODE,
            Intent(context, CapsuleReceiver::class.java).setAction(ACTION_REMIND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val next = CapsulePlan.next(waiting, System.currentTimeMillis())
        runCatching { if (next == null) alarms.cancel(alarm) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm) }
    }

    private fun show(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, tr("Rendez-vous"), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = tr("Les rappels que tu as demandés à Gulp.") },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            ALARM_CODE,
            Intent(context, GulpActivity::class.java)
                .setAction(GulpActivity.ACTION_OPEN_VAULT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(TITLE)
            .setContentText(TEXT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION, n) }.isSuccess
    }

    internal val TITLE = tr("C'est le grand jour")
    internal val TEXT = tr("Quelque chose t'attend dans Gulp.")
}

/** The reminder alarm, and the system events after which Android forgot it or its time is no longer right. */
class CapsuleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CapsuleReminders.ACTION_REMIND, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            -> Unit
            else -> return
        }
        val pending = goAsync()
        App.instance.scope.launch(Dispatchers.IO) {
            try {
                CapsuleReminders.sync(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
