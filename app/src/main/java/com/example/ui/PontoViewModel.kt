package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.OvertimeMode
import com.example.data.PontoRepository
import com.example.data.PunchRecord
import com.example.data.PunchType
import com.example.data.ThemeMode
import com.example.data.TimePunch
import com.example.data.UiState
import com.example.data.UserWorkSettings
import com.example.domain.CltCalculationEngine
import com.example.domain.CycleSummary
import com.example.domain.DailyCalculation
import com.example.domain.LocalYmd
import com.example.system.CapturedLocation
import com.example.system.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

data class PontoDashboardData(
    val settings: UserWorkSettings,
    val allRecords: List<PunchRecord>,
    val todayCalc: DailyCalculation,
    val suggestedNextPunch: PunchType,
    val cycleSummary: CycleSummary,
    val cycleOffset: Int,
    val lastReserveMillis: Long?,
    val nowMillis: Long
)

class PontoViewModel(
    private val repository: PontoRepository,
    private val appContext: Context
) : ViewModel() {

    private val _cycleOffset = MutableStateFlow(0)
    val cycleOffset: StateFlow<Int> = _cycleOffset.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val clockTicker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1000L)
        }
    }

    init {
        viewModelScope.launch {
            runCatching { repository.ensureInitializedFromReserveIfEmpty() }
        }
    }

    val uiState: StateFlow<UiState<PontoDashboardData>> = combine(
        repository.observeSettings(),
        repository.observePunches(),
        _cycleOffset,
        repository.lastReserveMillis,
        clockTicker
    ) { settings, records, offset, lastReserve, nowMillis ->
        val today = LocalYmd.today()
        val todayKey = today.toDateKey()
        val todayRecords = records.filter { it.punch.dateKey == todayKey }
        val todayCalc = CltCalculationEngine.calculateDay(
            date = today,
            dayRecords = todayRecords,
            settings = settings,
            nowMillis = nowMillis
        )
        val suggestedNext = CltCalculationEngine.suggestNextPunchType(todayRecords)
        val summary = CltCalculationEngine.calculateCycleSummary(
            allRecords = records,
            settings = settings,
            cycleOffset = offset,
            referenceDate = today,
            nowMillis = nowMillis
        )
        PontoDashboardData(
            settings = settings,
            allRecords = records,
            todayCalc = todayCalc,
            suggestedNextPunch = suggestedNext,
            cycleSummary = summary,
            cycleOffset = offset,
            lastReserveMillis = lastReserve,
            nowMillis = nowMillis
        )
    }
        .map<PontoDashboardData, UiState<PontoDashboardData>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            emit(UiState.Error(error.message ?: "Erro ao carregar dados locais do PontoCert."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    fun shiftCycle(delta: Int) {
        _cycleOffset.value += delta
    }

    fun resetCycleToCurrent() {
        _cycleOffset.value = 0
    }

    fun completeOnboarding(configuredSettings: UserWorkSettings) {
        viewModelScope.launch {
            val finalSettings = configuredSettings.copy(onboardingCompleted = true)
            val result = repository.saveSettings(finalSettings)
            if (result.isSuccess) {
                ReminderScheduler.syncFromSettings(appContext, finalSettings)
                _messages.tryEmit("Configuração inicial concluída! Tudo pronto no PontoCert.")
            } else {
                _messages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Erro ao salvar configuração inicial."
                )
            }
        }
    }

    fun registerPunch(
        punchType: PunchType,
        location: CapturedLocation,
        biometricVerified: Boolean,
        note: String? = null
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val now = System.currentTimeMillis()
            val dateKey = LocalYmd.fromEpochMillis(now).toDateKey()
            val punch = TimePunch(
                id = UUID.randomUUID().toString(),
                epochMillis = now,
                dateKey = dateKey,
                punchType = punchType.name,
                latitude = location.latitude,
                longitude = location.longitude,
                addressLabel = location.addressLabel,
                biometricVerified = biometricVerified,
                manualEntry = false,
                note = note
            )
            val result = repository.addPunch(punch)
            _isBusy.value = false
            if (result.isSuccess) {
                ReminderScheduler.markPunchLoggedToday(appContext, punchType)
                val timeStr = CltCalculationEngine.formatTimeOfDay(now)
                _messages.tryEmit("${punchType.labelPt} registrada às $timeStr (salva localmente)")
            } else {
                _messages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage
                        ?: "Não foi possível salvar o ponto."
                )
            }
        }
    }

    fun addManualPunch(
        date: LocalYmd,
        hour: Int,
        minute: Int,
        punchType: PunchType,
        note: String?
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val epoch = date.toCalendar(hour, minute).timeInMillis
            val punch = TimePunch(
                id = UUID.randomUUID().toString(),
                epochMillis = epoch,
                dateKey = date.toDateKey(),
                punchType = punchType.name,
                latitude = null,
                longitude = null,
                addressLabel = "Registro manual",
                biometricVerified = false,
                manualEntry = true,
                note = note
            )
            val result = repository.addPunch(punch)
            _isBusy.value = false
            if (result.isSuccess) {
                if (date == LocalYmd.today()) {
                    ReminderScheduler.markPunchLoggedToday(appContext, punchType)
                }
                _messages.tryEmit(
                    String.format(
                        Locale.US,
                        "Ponto manual salvo (%s %02d:%02d)",
                        date.toShortBr(),
                        hour,
                        minute
                    )
                )
            } else {
                _messages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Falha ao salvar registro manual."
                )
            }
        }
    }

    fun updatePunch(
        existing: TimePunch,
        date: LocalYmd,
        hour: Int,
        minute: Int,
        punchType: PunchType,
        note: String?
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val epoch = date.toCalendar(hour, minute).timeInMillis
            val updated = existing.copy(
                epochMillis = epoch,
                dateKey = date.toDateKey(),
                punchType = punchType.name,
                note = note
            )
            val result = repository.updatePunch(updated)
            _isBusy.value = false
            if (result.isSuccess) {
                _messages.tryEmit("Registro atualizado com sucesso.")
            } else {
                _messages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Falha ao atualizar registro."
                )
            }
        }
    }

    fun deletePunch(punchId: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.deletePunch(punchId)
            _isBusy.value = false
            if (result.isSuccess) {
                _messages.tryEmit("Registro removido.")
            } else {
                _messages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Falha ao remover registro."
                )
            }
        }
    }

    fun updateSettings(updated: UserWorkSettings, showToast: Boolean = true) {
        viewModelScope.launch {
            val result = repository.saveSettings(updated)
            if (result.isSuccess) {
                ReminderScheduler.syncFromSettings(appContext, updated)
                if (showToast) {
                    _messages.tryEmit("Configurações e alertas salvos localmente.")
                }
            } else {
                _messages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Erro ao salvar configurações."
                )
            }
        }
    }

    fun toggleOvertimeMode(current: UserWorkSettings, mode: OvertimeMode) {
        updateSettings(current.copy(overtimeMode = mode.name), showToast = true)
    }

    fun updateThemeMode(current: UserWorkSettings, themeMode: ThemeMode) {
        updateSettings(current.copy(themeMode = themeMode.name), showToast = false)
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.exportBackupToUri(uri)
            _isBusy.value = false
            result.onSuccess { count ->
                _messages.tryEmit("Backup JSON exportado com $count batidas registradas.")
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "Erro ao exportar backup JSON.")
            }
        }
    }

    fun restoreBackup(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.restoreBackupFromUri(uri)
            _isBusy.value = false
            result.onSuccess { (restoredSettings, count) ->
                ReminderScheduler.syncFromSettings(appContext, restoredSettings)
                _messages.tryEmit("Backup restaurado com sucesso ($count batidas recuperadas).")
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "Arquivo de backup inválido ou corrompido.")
            }
        }
    }
}
