package app.aks.journal

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

object ReminderScheduler {
    private const val PREFS = "aks-private-settings"
    private const val CHANNEL_ID = "aks-export-reminders"
    private const val ALARM_REQUEST = 6201

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun reminderJson(context: Context): org.json.JSONObject {
        val p = prefs(context)
        return org.json.JSONObject().apply {
            put("enabled", p.getBoolean("reminder_enabled", false))
            put("frequency", p.getString("reminder_frequency", "weekly"))
            put("weekday", p.getInt("reminder_weekday", Calendar.MONDAY))
            put("hour", p.getInt("reminder_hour", 18))
            put("minute", p.getInt("reminder_minute", 0))
            put("nextAt", p.getLong("reminder_next_at", 0L))
        }
    }

    fun save(context: Context, enabled: Boolean, frequency: String, weekday: Int, hour: Int, minute: Int) {
        require(frequency in setOf("daily", "weekly", "biweekly")) { "Reminder frequency is invalid." }
        require(weekday in Calendar.SUNDAY..Calendar.SATURDAY) { "Reminder day is invalid." }
        require(hour in 0..23 && minute in 0..59) { "Reminder time is invalid." }
        val p = prefs(context).edit()
            .putBoolean("reminder_enabled", enabled)
            .putString("reminder_frequency", frequency)
            .putInt("reminder_weekday", weekday)
            .putInt("reminder_hour", hour)
            .putInt("reminder_minute", minute)
        if (enabled) p.putLong("reminder_next_at", nextOccurrence(frequency, weekday, hour, minute, System.currentTimeMillis()))
        else p.remove("reminder_next_at")
        p.apply()
        if (enabled) scheduleStored(context) else cancel(context)
    }

    fun restore(context: Context, settings: org.json.JSONObject) {
        val reminder = settings.optJSONObject("reminder") ?: org.json.JSONObject()
        save(
            context,
            reminder.optBoolean("enabled", false),
            reminder.optString("frequency", "weekly"),
            reminder.optInt("weekday", Calendar.MONDAY),
            reminder.optInt("hour", 18),
            reminder.optInt("minute", 0)
        )
        // App lock is intentionally never imported from a backup. A backup must not
        // silently change the protection policy of the device receiving the restore.
        if (settings.has("screenProtectionEnabled")) {
            val enabled = settings.optBoolean("screenProtectionEnabled", false)
            prefs(context).edit().putBoolean("screen_protection_enabled", enabled).apply()
        }
    }

    fun scheduleStored(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean("reminder_enabled", false)) return
        val frequency = p.getString("reminder_frequency", "weekly") ?: "weekly"
        val weekday = p.getInt("reminder_weekday", Calendar.MONDAY)
        val hour = p.getInt("reminder_hour", 18)
        val minute = p.getInt("reminder_minute", 0)
        var next = p.getLong("reminder_next_at", 0L)
        val now = System.currentTimeMillis()
        if (next <= 0L) next = nextOccurrence(frequency, weekday, hour, minute, now)
        else while (next <= now) next = nextAfter(frequency, weekday, hour, minute, next)
        p.edit().putLong("reminder_next_at", next).apply()
        val intent = Intent(context, ExportReminderReceiver::class.java).setAction(ExportReminderReceiver.ACTION_REMIND)
        val pending = PendingIntent.getBroadcast(
            context, ALARM_REQUEST, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Inexact alarms avoid requiring the special exact-alarm access grant.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
    }

    fun onReminderFired(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean("reminder_enabled", false)) return
        createChannel(context)
        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = "app.aks.journal.OPEN_EXPORTS"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPending = PendingIntent.getActivity(
                context, 6202, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_save)
                .setContentTitle("A quiet moment to save your journal")
                .setContentText("Your AKS entries are still on this device. Save a copy whenever you’re ready.")
                .setStyle(NotificationCompat.BigTextStyle().bigText("Your AKS entries are still on this device. Open your journal to export a TXT, Word or PDF copy, or create an encrypted backup. Nothing is exported until you choose."))
                .setContentIntent(openPending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(6203, notification) }
        }
        val frequency = p.getString("reminder_frequency", "weekly") ?: "weekly"
        val weekday = p.getInt("reminder_weekday", Calendar.MONDAY)
        val hour = p.getInt("reminder_hour", 18)
        val minute = p.getInt("reminder_minute", 0)
        val currentNext = p.getLong("reminder_next_at", System.currentTimeMillis())
        val next = nextAfter(frequency, weekday, hour, minute, currentNext)
        p.edit().putLong("reminder_next_at", next).apply()
        scheduleStored(context)
    }

    fun cancel(context: Context) {
        val intent = Intent(context, ExportReminderReceiver::class.java).setAction(ExportReminderReceiver.ACTION_REMIND)
        val pending = PendingIntent.getBroadcast(
            context, ALARM_REQUEST, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
    }

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Journal export reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "A gentle reminder to save a local copy of your journal."
                setShowBadge(false)
            }
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun nextOccurrence(frequency: String, weekday: Int, hour: Int, minute: Int, after: Long): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = after
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        when (frequency) {
            "weekly", "biweekly" -> {
                val days = (weekday - calendar.get(Calendar.DAY_OF_WEEK) + 7) % 7
                if (days > 0) calendar.add(Calendar.DAY_OF_YEAR, days)
                else if (calendar.timeInMillis <= after) calendar.add(Calendar.DAY_OF_YEAR, 7)
            }
            else -> if (calendar.timeInMillis <= after) calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }

    private fun nextAfter(frequency: String, weekday: Int, hour: Int, minute: Int, previous: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = previous }
        when (frequency) {
            "daily" -> cal.add(Calendar.DAY_OF_YEAR, 1)
            "biweekly" -> cal.add(Calendar.DAY_OF_YEAR, 14)
            else -> cal.add(Calendar.DAY_OF_YEAR, 7)
        }
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}

class ExportReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_REMIND -> ReminderScheduler.onReminderFired(context)
            Daily.ACTION -> Daily.onFired(context)
        }
    }

    companion object { const val ACTION_REMIND = "app.aks.journal.EXPORT_REMINDER" }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> { ReminderScheduler.scheduleStored(context); Daily.schedule(context) }
        }
    }
}

/**
 * The daily journaling reminder: one gentle notification at a time you choose. It never shows
 * anything you wrote, and it stays quiet on days you have already written.
 */
object Daily {
    private const val CHANNEL_ID = "aks-daily-reminder"
    private const val ALARM_REQUEST = 6211
    const val ACTION = "app.aks.journal.DAILY_REMINDER"

    private fun prefs(context: Context) = ReminderScheduler.prefs(context)

    fun json(context: Context): org.json.JSONObject = prefs(context).let { p ->
        org.json.JSONObject().put("enabled", p.getBoolean("daily_enabled", false))
            .put("hour", p.getInt("daily_hour", 21)).put("minute", p.getInt("daily_minute", 30))
    }

    fun save(context: Context, enabled: Boolean, hour: Int, minute: Int) {
        require(hour in 0..23 && minute in 0..59) { "Reminder time is invalid." }
        prefs(context).edit().putBoolean("daily_enabled", enabled).putInt("daily_hour", hour).putInt("daily_minute", minute).apply()
        if (enabled) schedule(context) else cancel(context)
    }

    fun restore(context: Context, settings: org.json.JSONObject) {
        val d = settings.optJSONObject("daily") ?: return
        save(context, d.optBoolean("enabled", false), d.optInt("hour", 21).coerceIn(0, 23), d.optInt("minute", 30).coerceIn(0, 59))
    }

    /** Remembers only the date of your latest entry (never its content), so a written day stays quiet. */
    fun markWritten(context: Context, entries: List<Entry>) {
        val latest = entries.maxOfOrNull { it.createdAt } ?: return
        val p = prefs(context)
        if (p.getLong("daily_last_entry", 0L) != latest) p.edit().putLong("daily_last_entry", latest).apply()
    }

    fun nextAt(hour: Int, minute: Int, now: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
        timeInMillis = now; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis

    fun schedule(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean("daily_enabled", false)) return
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Inexact, like the backup reminder: no special alarm permission, may arrive a few minutes late.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt(p.getInt("daily_hour", 21), p.getInt("daily_minute", 30)), pending(context))
    }

    fun cancel(context: Context) = (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(context))

    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, ALARM_REQUEST, Intent(context, ExportReminderReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun onFired(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean("daily_enabled", false)) return
        val last = p.getLong("daily_last_entry", 0L)
        val today = Calendar.getInstance()
        val wroteToday = last > 0 && Calendar.getInstance().apply { timeInMillis = last }.let {
            it.get(Calendar.YEAR) == today.get(Calendar.YEAR) && it.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
        }
        if (!wroteToday && (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
            if (Build.VERSION.SDK_INT >= 26) {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Daily journaling reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "One quiet nudge a day, at the time you chose."; setShowBadge(false)
                    })
            }
            val open = PendingIntent.getActivity(
                context, 6212,
                Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle("A few quiet minutes for AKS?")
                .setContentText("Write or speak what's on your mind today. It stays on this phone.")
                .setContentIntent(open).setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT).build()
            runCatching { NotificationManagerCompat.from(context).notify(6213, n) }
        }
        schedule(context)
    }
}
