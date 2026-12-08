package com.example.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.PunchType
import com.example.data.UserWorkSettings
import com.example.domain.BrazilianHolidays
import com.example.domain.LocalYmd
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val CHANNEL_ID = "pontocert_reminders"
private const val PREFS_NAME = "pontocert_smart_reminders"

object ReminderScheduler {

    private val slots = listOf(
        PunchType.CLOCK_IN to "reminder_clock_in",
        PunchType.BREAK_START to "reminder_break_start",
        PunchType.BREAK_END to "reminder_break_end",
        PunchType.CLOCK_OUT to "reminder_clock_out"
    )

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Lembretes de Ponto",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificações inteligentes diárias para lembrar de bater o ponto."
            }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    fun markPunchLoggedToday(context: Context, punchType: PunchType) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayKey = LocalYmd.today().toDateKey()
        prefs.edit().putString("last_${punchType.name}", todayKey).apply()
    }

    fun syncReminders(context: Context, settings: UserWorkSettings) {
        ensureChannel(context)
        val workManager = WorkManager.getInstance(context.applicationContext)

        if (!settings.remindersEnabled) {
            slots.forEach { (_, workName) -> workManager.cancelUniqueWork(workName) }
            return
        }

        scheduleSlot(workManager, PunchType.CLOCK_IN, "reminder_clock_in", settings.reminderEntryMinute)
        scheduleSlot(workManager, PunchType.BREAK_START, "reminder_break_start", settings.reminderBreakStartMinute)
        scheduleSlot(workManager, PunchType.BREAK_END, "reminder_break_end", settings.reminderBreakEndMinute)
        scheduleSlot(workManager, PunchType.CLOCK_OUT, "reminder_clock_out", settings.reminderExitMinute)
    }

    private fun scheduleSlot(
        workManager: WorkManager,
        type: PunchType,
        uniqueName: String,
        targetMinuteOfDay: Int
    ) {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, targetMinuteOfDay / 60)
            set(Calendar.MINUTE, targetMinuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        val initialDelayMs = (target.timeInMillis - now.timeInMillis).coerceAtLeast(60_000L)

        val input = Data.Builder()
            .putString(PontoReminderWorker.KEY_PUNCH_TYPE, type.name)
            .build()

        val request = PeriodicWorkRequestBuilder<PontoReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .setInputData(input)
            .build()

        workManager.enqueueUniquePeriodicWork(
            uniqueName,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun sendTestNotification(context: Context) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            9001,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("PontoCert • Lembrete Inteligente Ativo")
            .setContentText("Você será avisado automaticamente nos horários do seu turno.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(context).notify(9001, notification)
    }
}

class PontoReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val today = LocalYmd.today()
        // Smart skip on Sundays and official Brazilian National Holidays
        if (today.isSunday() || BrazilianHolidays.isNationalHoliday(today)) {
            return Result.success()
        }

        val typeRaw = inputData.getString(KEY_PUNCH_TYPE) ?: PunchType.CLOCK_IN.name
        val punchType = PunchType.fromRaw(typeRaw)

        // Smart skip if the user already logged this punch today
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString("last_${punchType.name}", null) == today.toDateKey()) {
            return Result.success()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return Result.success()
        }

        ReminderScheduler.ensureChannel(applicationContext)

        val (title, body) = when (punchType) {
            PunchType.CLOCK_IN -> "Hora de iniciar o turno" to "Registre sua Entrada no PontoCert com biometria."
            PunchType.BREAK_START -> "Intervalo de refeição" to "Lembre-se de registrar sua Saída para Intervalo."
            PunchType.BREAK_END -> "Retorno do intervalo" to "Registre a Volta do Intervalo para manter seu saldo exato."
            PunchType.CLOCK_OUT -> "Fim do expediente" to "Não esqueça de registrar sua Saída no PontoCert."
        }

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            punchType.ordinal + 100,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(punchType.ordinal + 100, notification)
        return Result.success()
    }

    companion object {
        const val KEY_PUNCH_TYPE = "punch_type"
    }
}
