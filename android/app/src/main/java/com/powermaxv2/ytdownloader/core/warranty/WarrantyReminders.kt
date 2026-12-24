package com.powermaxv2.ytdownloader.core.warranty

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
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.GulpActivity
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.i18n.tr
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId

/**
 * The end-of-warranty reminders: one inexact alarm for the next one (no special permission), set again after each
 * change, at launch, after a reboot, an update of Gulp, or a change of clock or time zone.
 */
@SuppressLint("MissingPermission") // notify() is guarded by allowed().
object WarrantyReminders {
    const val ACTION_REMIND = "com.powermaxv2.ytdownloader.warranty.REMIND"
    private const val CHANNEL = "warranties"
    private const val ALARM_CODE = 60_000

    /** Shared by all: the card's id is the tag. Under 3000, which Minuteur et chrono cleans up as its own. */
    private const val NOTIFICATION = 2_400
    private const val PREFS = "warranties"
    private const val KEY_MARKS = "marks"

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

    /** Shows the reminders whose time has come, then sets the alarm of the next one. Blocking (small preferences). */
    fun sync(context: Context, items: List<Warranty>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()) {
        var marks = ReminderPlan.prune(marks(context), items)
        val due = ReminderPlan.due(items, marks, now, zone)
        if (due.isNotEmpty() && allowed(context)) {
            createChannel(context)
            val today = now.atZone(zone).toLocalDate()
            due.forEach { reminder ->
                if (show(context, reminder.warranty, WarrantyDates.remaining(reminder.warranty.end, today))) {
                    marks = marks + reminder.leads.map { ReminderMark(reminder.warranty.id, reminder.warranty.end, it, today) }
                }
            }
        }
        saveMarks(context, marks)
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val alarm = PendingIntent.getBroadcast(
            context,
            ALARM_CODE,
            Intent(context, WarrantyReceiver::class.java).setAction(ACTION_REMIND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val next = ReminderPlan.next(items, marks, now, zone)
        runCatching {
            if (next == null) alarms.cancel(alarm) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), alarm)
        }
    }

    /** [w] was just written: its reminders already past are not sent. */
    fun skipPast(context: Context, w: Warranty, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()) =
        saveMarks(context, marks(context) + ReminderPlan.past(w, now, zone))

    fun cancel(context: Context, id: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(id, NOTIFICATION) }
    }

    private fun marks(context: Context): List<ReminderMark> =
        ReminderPlan.decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MARKS, null))

    private fun saveMarks(context: Context, marks: List<ReminderMark>) {
        val text = ReminderPlan.encode(marks.distinct())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MARKS, text).apply()
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, tr("Fins de garantie"), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = tr("Un rappel avant la fin de chaque garantie.") },
        )
    }

    private fun show(context: Context, w: Warranty, remaining: String): Boolean {
        val open = PendingIntent.getActivity(
            context,
            w.id.hashCode(),
            Intent().setClassName(context, GulpActivity.WARRANTY_ENTRY)
                .setAction(GulpActivity.ACTION_OPEN_WARRANTY)
                // In the data, not the extras: each card gets its own PendingIntent.
                .setData(Uri.fromParts("gulp-warranty", w.id, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = tr("La garantie {0} ({1}). Un souci avec cet objet ? C'est le moment de le signaler.", remaining, WarrantyDates.long(w.end))
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(w.name)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return runCatching { NotificationManagerCompat.from(context).notify(w.id, NOTIFICATION, n) }.isSuccess
    }
}

/** The reminder alarm, and the system events after which Android forgot it or its time is no longer right. */
class WarrantyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WarrantyReminders.ACTION_REMIND, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            -> Unit
            else -> return
        }
        val pending = goAsync()
        App.instance.scope.launch {
            try {
                withTimeoutOrNull(8_000) { App.instance.refreshWarrantyReminders() }
            } finally {
                pending.finish()
            }
        }
    }
}
