package com.example.data

import android.content.Context
import android.net.Uri
import com.example.data.local.PontoDatabase
import com.example.data.local.TimePunchEntity
import com.example.data.local.UserWorkSettingsEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 100% local repository powered by Room SQLite + automatic rolling JSON reserve
 * in app-private storage (filesDir + cache mirror).
 */
class PontoRepository(private val appContext: Context) {

    private val dao = PontoDatabase.getInstance(appContext).pontoDao()

    private val _lastReserveMillis = MutableStateFlow(
        LocalBackupManager.getLastAutoReserveMillis(appContext)
    )
    val lastReserveMillis: StateFlow<Long?> = _lastReserveMillis.asStateFlow()

    /**
     * Ensures Room is initialized; if Room is empty and an automatic local reserve
     * exists from prior usage, seamlessly restores it.
     */
    suspend fun ensureInitializedFromReserveIfEmpty() {
        val existingSettings = dao.getSettingsOnce()
        val existingPunches = dao.getAllPunchesOnce()
        if (existingSettings == null && existingPunches.isEmpty()) {
            val reserve = LocalBackupManager.readAutoReserveIfAvailable(appContext)
            if (reserve != null) {
                dao.replaceAllData(
                    settings = UserWorkSettingsEntity.fromDomain(reserve.settings),
                    punches = reserve.punches.map { TimePunchEntity.fromDomain(it) }
                )
                _lastReserveMillis.value = reserve.exportedAtMillis
            }
        }
    }

    fun observeSettings(): Flow<UserWorkSettings> =
        dao.observeSettings().map { entity ->
            entity?.toDomain() ?: UserWorkSettings()
        }

    fun observePunches(): Flow<List<PunchRecord>> =
        dao.observePunches().map { list ->
            list.map { PunchRecord(punch = it.toDomain()) }
        }

    suspend fun saveSettings(settings: UserWorkSettings): Result<Unit> = runCatching {
        val sanitized = settings.copy(
            employeeName = settings.employeeName?.trim()?.take(80)?.ifEmpty { null },
            dailyShiftMinutes = settings.dailyShiftMinutes.coerceIn(240, 720),
            mealBreakMinutes = settings.mealBreakMinutes.coerceIn(15, 180),
            cycleResetDay = settings.cycleResetDay.coerceIn(1, 28),
            overtimeMode = OvertimeMode.fromRaw(settings.overtimeMode).name,
            themeMode = ThemeMode.fromRaw(settings.themeMode).name,
            reminderEntryMinute = settings.reminderEntryMinute.coerceIn(0, 1439),
            reminderBreakStartMinute = settings.reminderBreakStartMinute.coerceIn(0, 1439),
            reminderBreakEndMinute = settings.reminderBreakEndMinute.coerceIn(0, 1439),
            reminderExitMinute = settings.reminderExitMinute.coerceIn(0, 1439),
            scheduledStartMinute = settings.scheduledStartMinute.coerceIn(0, 1439),
            scheduledEndMinute = settings.scheduledEndMinute.coerceIn(0, 1439)
        )
        dao.upsertSettings(UserWorkSettingsEntity.fromDomain(sanitized))
        refreshAutoReserve()
    }

    suspend fun addPunch(punch: TimePunch): Result<TimePunch> = runCatching {
        val clean = punch.copy(
            id = punch.id.ifBlank { UUID.randomUUID().toString() },
            addressLabel = punch.addressLabel.trim().take(180),
            note = punch.note?.trim()?.take(200)?.ifEmpty { null }
        )
        dao.upsertPunch(TimePunchEntity.fromDomain(clean))
        refreshAutoReserve()
        clean
    }

    suspend fun updatePunch(punch: TimePunch): Result<Unit> = runCatching {
        require(punch.id.isNotBlank()) { "ID da batida inválido." }
        val clean = punch.copy(
            addressLabel = punch.addressLabel.trim().take(180),
            note = punch.note?.trim()?.take(200)?.ifEmpty { null }
        )
        dao.upsertPunch(TimePunchEntity.fromDomain(clean))
        refreshAutoReserve()
    }

    suspend fun deletePunch(punchId: String): Result<Unit> = runCatching {
        require(punchId.isNotBlank()) { "ID da batida inválido." }
        dao.deletePunchById(punchId)
        refreshAutoReserve()
    }

    suspend fun exportBackupToUri(uri: Uri): Result<Int> {
        val settings = dao.getSettingsOnce()?.toDomain() ?: UserWorkSettings()
        val punches = dao.getAllPunchesOnce().map { it.toDomain() }
        return LocalBackupManager.exportToUri(appContext, uri, settings, punches)
    }

    suspend fun restoreBackupFromUri(uri: Uri): Result<Pair<UserWorkSettings, Int>> {
        val imported = LocalBackupManager.importFromUri(appContext, uri)
            .getOrElse { return Result.failure(it) }
        return runCatching {
            val restoredSettings = imported.settings.copy(onboardingCompleted = true)
            dao.replaceAllData(
                settings = UserWorkSettingsEntity.fromDomain(restoredSettings),
                punches = imported.punches.map { TimePunchEntity.fromDomain(it) }
            )
            refreshAutoReserve()
            restoredSettings to imported.punches.size
        }
    }

    private suspend fun refreshAutoReserve() {
        val settings = dao.getSettingsOnce()?.toDomain() ?: UserWorkSettings()
        val punches = dao.getAllPunchesOnce().map { it.toDomain() }
        val ts = LocalBackupManager.writeAutoReserve(appContext, settings, punches)
        _lastReserveMillis.value = ts
    }
}
