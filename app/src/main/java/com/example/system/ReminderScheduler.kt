package com.example.system

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.PunchType
import com.example.data.UserWorkSettings
import com.example.domain.BrazilianHolidays
import com.example.domain.CltCalculationEngine
import com.example.domain.LocalYmd
import java.util.Calendar

/**
 * Reliable AlarmManager-based notification scheduler for PontoCert.
 *
 * Features:
 * - Exact-time reminders (setExactAndAllowWhileIdle when permitted, setAndAllowWhileIdle fallback)
 * - Automatic +10 minute missed-punch follow-up alert if the punch was not logged yet
 * - Automatic cancellation of +10 min follow-up when the user logs that punch
 * - Skips Sundays and Brazilian national holidays automatically
 * - Survives reboot, time/timezone changes, and app updates via BootReminderReceiver
 */
object ReminderScheduler {

    const val CHANNEL_ID = "pontocert_reminders_v2"
    private const val PREFS_NAME = "pontocert_reminders_prefs"

    private const val KEY_ENABLED = "reminders_enabled"
    private const val KEY_ENTRY_MIN = "min_clock_in"
    private const val KEY_BREAK_START_MIN = "min_break_start"
    private const val KEY_BREAK_END_MIN = "min_break_end"
    private const val KEY_EXIT_MIN = "min_clock_out"

    internal const val EXTRA_SLOT = "extra_slot"
    internal const val EXTRA_IS_MISSED = "extra_is_missed"
    internal const val EXTRA_IS_TEST = "extra_is_test"
    internal const val EXTRA_SCHEDULED_MIN = "extra_scheduled_min"

    private const val MISSED_DELAY_MINUTES = 10
    private const val REQ_EXACT_BASE = 2100
    private const val REQ_MISSED_BASE = 3100
    private const val REQ_TEST_10S = 4999

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val audioAttrs = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .build()

                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Alertas de Ponto (Exato e Atraso)",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Lembretes no horário exato da batida e aviso 10 minutos depois se esquecer."
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 280L, 140L, 280L)
                    setSound(soundUri, audioAttrs)
                    enableLights(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun openExactAlarmSettings(context: Context) {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        }
        for (intent in intents) {
            val ok = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return
        }
    }

    fun openNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        }
        runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun syncFromSettings(context: Context, settings: UserWorkSettings) {
        ensureChannel(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, settings.remindersEnabled)
            .putInt(KEY_ENTRY_MIN, settings.reminderEntryMinute.coerceIn(0, 1439))
            .putInt(KEY_BREAK_START_MIN, settings.reminderBreakStartMinute.coerceIn(0, 1439))
            .putInt(KEY_BREAK_END_MIN, settings.reminderBreakEndMinute.coerceIn(0, 1439))
            .putInt(KEY_EXIT_MIN, settings.reminderExitMinute.coerceIn(0, 1439))
            .apply()

        rescheduleAllFromPrefs(context)
    }

    fun rescheduleAllFromPrefs(context: Context) {
        ensureChannel(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        if (!enabled) {
            cancelAllSlotAlarms(context)
            return
        }

        val slots = listOf(
            PunchType.CLOCK_IN to prefs.getInt(KEY_ENTRY_MIN, 480),
            PunchType.BREAK_START to prefs.getInt(KEY_BREAK_START_MIN, 720),
            PunchType.BREAK_END to prefs.getInt(KEY_BREAK_END_MIN, 780),
            PunchType.CLOCK_OUT to prefs.getInt(KEY_EXIT_MIN, 1020)
        )

        for ((type, minuteOfDay) in slots) {
            scheduleSlot(context, type, minuteOfDay, isMissedFollowUp = false, forceNextDay = false)
            scheduleSlot(context, type, minuteOfDay, isMissedFollowUp = true, forceNextDay = false)
        }
    }

    fun markPunchLoggedToday(context: Context, punchType: PunchType) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayKey = LocalYmd.today().toDateKey()
        prefs.edit().putString("logged_${punchType.name}", todayKey).apply()

        // Cancel any pending +10 min follow-up for today and push it to the next workday
        cancelSingleAlarm(context, punchType, isMissedFollowUp = true)
        if (prefs.getBoolean(KEY_ENABLED, true)) {
            val minuteOfDay = minuteForSlot(prefs, punchType)
            scheduleSlot(context, punchType, minuteOfDay, isMissedFollowUp = true, forceNextDay = true)
        }
    }

    internal fun wasPunchLoggedToday(context: Context, punchType: PunchType): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayKey = LocalYmd.today().toDateKey()
        return prefs.getString("logged_${punchType.name}", null) == todayKey
    }

    internal fun isEnabledInPrefs(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, true)
    }

    internal fun rescheduleSingleSlotForNextWorkday(
        context: Context,
        punchType: PunchType,
        isMissedFollowUp: Boolean
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, true)) return
        val minuteOfDay = minuteForSlot(prefs, punchType)
        scheduleSlot(context, punchType, minuteOfDay, isMissedFollowUp, forceNextDay = true)
    }

    fun sendTestNotificationNow(context: Context): Boolean {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return false
        postNotification(
            context = context,
            notificationId = 9001,
            title = "PontoCert • Notificação ativa",
            body = "Os alertas de horário exato e aviso de esquecimento (+10 min) estão prontos."
        )
        return true
    }

    fun scheduleTestAlarmIn10Seconds(context: Context): Boolean {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return false
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val intent = Intent(context, PontoAlarmReceiver::class.java).apply {
            putExtra(EXTRA_IS_TEST, true)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_TEST_10S,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + 10_000L
        scheduleAlarmAt(context, alarmManager, triggerAt, pi)
        return true
    }

    private fun cancelAllSlotAlarms(context: Context) {
        for (type in PunchType.entries) {
            cancelSingleAlarm(context, type, isMissedFollowUp = false)
            cancelSingleAlarm(context, type, isMissedFollowUp = true)
        }
    }

    private fun cancelSingleAlarm(context: Context, type: PunchType, isMissedFollowUp: Boolean) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildSlotPendingIntent(context, type, 0, isMissedFollowUp)
        alarmManager.cancel(pi)
    }

    private fun scheduleSlot(
        context: Context,
        type: PunchType,
        scheduledMinuteOfDay: Int,
        isMissedFollowUp: Boolean,
        forceNextDay: Boolean
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val effectiveMinute = scheduledMinuteOfDay + if (isMissedFollowUp) MISSED_DELAY_MINUTES else 0
        val triggerAt = computeNextWorkdayTriggerMillis(
            minuteOffsetFromMidnight = effectiveMinute,
            forceNextDay = forceNextDay
        )
        val pi = buildSlotPendingIntent(context, type, scheduledMinuteOfDay, isMissedFollowUp)
        scheduleAlarmAt(context, alarmManager, triggerAt, pi)
    }

    private fun scheduleAlarmAt(
        context: Context,
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        val exactAllowed = canScheduleExactAlarms(context)
        val scheduledExact = if (exactAllowed) {
            runCatching {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                true
            }.getOrDefault(false)
        } else {
            false
        }

        if (!scheduledExact) {
            runCatching {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        }
    }

    private fun computeNextWorkdayTriggerMillis(
        minuteOffsetFromMidnight: Int,
        forceNextDay: Boolean
    ): Long {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MINUTE, minuteOffsetFromMidnight)
        }

        if (forceNextDay || cal.timeInMillis <= now + 5_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }

        // Skip Sundays and mandatory Brazilian national holidays (max 14-day guard)
        var guard = 0
        while (guard < 14) {
            val ymd = LocalYmd.fromCalendar(cal)
            val isHoliday = BrazilianHolidays.getHoliday(ymd)?.mandatoryNational == true
            if (!ymd.isSunday() && !isHoliday) break
            cal.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return cal.timeInMillis
    }

    private fun buildSlotPendingIntent(
        context: Context,
        type: PunchType,
        scheduledMinuteOfDay: Int,
        isMissedFollowUp: Boolean
    ): PendingIntent {
        val requestCode = (if (isMissedFollowUp) REQ_MISSED_BASE else REQ_EXACT_BASE) + type.ordinal
        val intent = Intent(context, PontoAlarmReceiver::class.java).apply {
            putExtra(EXTRA_SLOT, type.name)
            putExtra(EXTRA_IS_MISSED, isMissedFollowUp)
            putExtra(EXTRA_SCHEDULED_MIN, scheduledMinuteOfDay)
            putExtra(EXTRA_IS_TEST, false)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun minuteForSlot(prefs: android.content.SharedPreferences, type: PunchType): Int {
        return when (type) {
            PunchType.CLOCK_IN -> prefs.getInt(KEY_ENTRY_MIN, 480)
            PunchType.BREAK_START -> prefs.getInt(KEY_BREAK_START_MIN, 720)
            PunchType.BREAK_END -> prefs.getInt(KEY_BREAK_END_MIN, 780)
            PunchType.CLOCK_OUT -> prefs.getInt(KEY_EXIT_MIN, 1020)
        }
    }

    internal fun postNotification(
        context: Context,
        notificationId: Int,
        title: String,
        body: String
    ) {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ponto)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}

class PontoAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val isTest = intent.getBooleanExtra(ReminderScheduler.EXTRA_IS_TEST, false)
        if (isTest) {
            ReminderScheduler.postNotification(
                context = context,
                notificationId = 9010,
                title = "PontoCert • Alarme de Teste Disparado!",
                body = "O alarme em segundo plano funcionou perfeitamente. Seus lembretes estão garantidos."
            )
            return
        }

        val slotName = intent.getStringExtra(ReminderScheduler.EXTRA_SLOT) ?: return
        val punchType = PunchType.fromRaw(slotName)
        val isMissed = intent.getBooleanExtra(ReminderScheduler.EXTRA_IS_MISSED, false)
        val scheduledMinute = intent.getIntExtra(ReminderScheduler.EXTRA_SCHEDULED_MIN, 480)

        if (!ReminderScheduler.isEnabledInPrefs(context)) return

        val today = LocalYmd.today()
        val isNationalHoliday = BrazilianHolidays.getHoliday(today)?.mandatoryNational == true

        if (!today.isSunday() && !isNationalHoliday && !ReminderScheduler.wasPunchLoggedToday(context, punchType)) {
            val formattedTime = CltCalculationEngine.formatMinuteOfDay(scheduledMinute)
            val title: String
            val body: String
            if (isMissed) {
                title = "Esqueceu de bater o ponto? (${punchType.labelPt})"
                body = "Já se passaram 10 minutos das $formattedTime sem registro de ${punchType.labelPt.lowercase()}. Toque para registrar."
            } else {
                title = "Hora de registrar: ${punchType.labelPt}"
                body = "Horário programado ($formattedTime). Toque para abrir o PontoCert e bater seu ponto."
            }

            val notifId = (if (isMissed) 8200 else 8100) + punchType.ordinal
            ReminderScheduler.postNotification(context, notifId, title, body)
        }

        // Always re-schedule the next workday alarm for continuous reliability
        ReminderScheduler.rescheduleSingleSlotForNextWorkday(context, punchType, isMissed)
    }
}

class BootReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                ReminderScheduler.rescheduleAllFromPrefs(context)
            }
        }
    }
}
