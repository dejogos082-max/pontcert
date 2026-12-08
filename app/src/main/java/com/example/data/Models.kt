package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class OvertimeMode(val labelPt: String, val shortLabel: String) {
    OVERTIME_PAY("Horas Extras (50% / 100%)", "Horas Extras"),
    TIME_BANK("Banco de Horas (Compensação)", "Banco de Horas");

    companion object {
        fun fromRaw(raw: String?): OvertimeMode =
            entries.firstOrNull { it.name == raw } ?: OVERTIME_PAY
    }
}

enum class ThemeMode(val labelPt: String) {
    SYSTEM("Automático (Sistema)"),
    LIGHT("Claro"),
    DARK("Escuro");

    companion object {
        fun fromRaw(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

enum class PunchType(val labelPt: String, val shortLabel: String, val opensWorkInterval: Boolean) {
    CLOCK_IN("Entrada", "Entrada", true),
    BREAK_START("Saída Intervalo", "Saída Int.", false),
    BREAK_END("Volta Intervalo", "Volta Int.", true),
    CLOCK_OUT("Saída", "Saída", false);

    companion object {
        fun fromRaw(raw: String?): PunchType =
            entries.firstOrNull { it.name == raw } ?: CLOCK_IN
    }
}

@Keep
@IgnoreExtraProperties
data class UserWorkSettings(
    @DocumentId val id: String = "profile",
    val userId: String = "",
    val employeeName: String? = null,
    val username: String? = null,
    val dailyShiftMinutes: Int = 480,
    val mealBreakMinutes: Int = 60,
    val cycleResetDay: Int = 10,
    val overtimeMode: String = OvertimeMode.OVERTIME_PAY.name,
    val requireBiometrics: Boolean = true,
    val themeMode: String = ThemeMode.SYSTEM.name,
    val remindersEnabled: Boolean = true,
    val reminderEntryMinute: Int = 480,
    val reminderBreakStartMinute: Int = 720,
    val reminderBreakEndMinute: Int = 780,
    val reminderExitMinute: Int = 1020,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedOvertimeMode(): OvertimeMode = OvertimeMode.fromRaw(overtimeMode)
    fun parsedThemeMode(): ThemeMode = ThemeMode.fromRaw(themeMode)
}

@Keep
@IgnoreExtraProperties
data class TimePunch(
    @DocumentId val id: String = "",
    val userId: String = "",
    val epochMillis: Long = 0L,
    val dateKey: String = "",
    val punchType: String = PunchType.CLOCK_IN.name,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val addressLabel: String = "",
    val biometricVerified: Boolean = false,
    val manualEntry: Boolean = false,
    val note: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedPunchType(): PunchType = PunchType.fromRaw(punchType)
}

data class PunchRecord(
    val punch: TimePunch,
    val pendingSync: Boolean = false
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
