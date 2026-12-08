package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.OvertimeMode
import com.example.data.PontoRepository
import com.example.data.PunchRecord
import com.example.data.PunchType
import com.example.data.PunchesSnapshotState
import com.example.data.ThemeMode
import com.example.data.UiState
import com.example.data.UserWorkSettings
import com.example.domain.CltCalculationEngine
import com.example.domain.CycleSummary
import com.example.domain.DailyCalculation
import com.example.domain.LocalYmd
import com.example.system.CapturedLocation
import com.example.system.NetworkMonitor
import com.example.system.ReminderScheduler
import com.google.firebase.firestore.FirebaseFirestoreException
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

data class PontoDashboardData(
    val settings: UserWorkSettings,
    val allRecords: List<PunchRecord>,
    val todayCalc: DailyCalculation,
    val suggestedNextPunch: PunchType,
    val cycleSummary: CycleSummary,
    val cycleOffset: Int,
    val isOnline: Boolean,
    val isFromCache: Boolean,
    val hasPendingWrites: Boolean,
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

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val clockTicker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1000L)
        }
    }

    private val onlineFlow = NetworkMonitor.observeOnlineStatus(appContext)

    private val settingsFlow = repository.observeSettings()
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            throw error
        }

    private val punchesFlow = repository.observePunches()
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            throw error
        }

    val uiState: StateFlow<UiState<PontoDashboardData>> = combine(
        settingsFlow,
        punchesFlow,
        _cycleOffset,
        onlineFlow,
        clockTicker
    ) { settings, snapshot: PunchesSnapshotState, offset, isOnline, nowMillis ->
        val today = LocalYmd.today()
        val todayKey = today.toDateKey()
        val todayRecords = snapshot.records.filter { it.punch.dateKey == todayKey }
        val todayCalc = CltCalculationEngine.calculateDay(
            date = today,
            dayRecords = todayRecords,
            settings = settings,
            nowMillis = nowMillis
        )
        val suggestedNext = CltCalculationEngine.suggestNextPunchType(todayRecords)
        val summary = CltCalculationEngine.calculateCycleSummary(
            allRecords = snapshot.records,
            settings = settings,
            cycleOffset = offset,
            referenceDate = today,
            nowMillis = nowMillis
        )
        PontoDashboardData(
            settings = settings,
            allRecords = snapshot.records,
            todayCalc = todayCalc,
            suggestedNextPunch = suggestedNext,
            cycleSummary = summary,
            cycleOffset = offset,
            isOnline = isOnline,
            isFromCache = snapshot.isFromCache,
            hasPendingWrites = snapshot.hasPendingWrites,
            nowMillis = nowMillis
        )
    }
        .map<PontoDashboardData, UiState<PontoDashboardData>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Erro ao carregar registros do PontoCert."))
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
            val result = repository.addPunch(
                epochMillis = now,
                dateKey = dateKey,
                punchType = punchType,
                latitude = location.latitude,
                longitude = location.longitude,
                addressLabel = location.addressLabel,
                biometricVerified = biometricVerified,
                manualEntry = false,
                note = note
            )
            _isBusy.value = false
            if (result.isSuccess) {
                ReminderScheduler.markPunchLoggedToday(appContext, punchType)
                val timeStr = CltCalculationEngine.formatTimeOfDay(now)
                _messages.tryEmit("${punchType.labelPt} registrada às $timeStr")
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
            val result = repository.addPunch(
                epochMillis = epoch,
                dateKey = date.toDateKey(),
                punchType = punchType,
                latitude = null,
                longitude = null,
                addressLabel = "Registro manual",
                biometricVerified = false,
                manualEntry = true,
                note = note
            )
            _isBusy.value = false
            if (result.isSuccess) {
                if (date == LocalYmd.today()) {
                    ReminderScheduler.markPunchLoggedToday(appContext, punchType)
                }
                _messages.tryEmit("Ponto manual salvo (${date.toShortBr()} ${String.format("%02d:%02d", hour, minute)})")
            } else {
                _messages.tryEmit(
                    result.exceptionOrNull()?.localizedMessage ?: "Falha ao salvar registro manual."
                )
            }
        }
    }

    fun updatePunch(
        punchId: String,
        date: LocalYmd,
        hour: Int,
        minute: Int,
        punchType: PunchType,
        note: String?
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val epoch = date.toCalendar(hour, minute).timeInMillis
            val result = repository.updatePunch(
                punchId = punchId,
                epochMillis = epoch,
                dateKey = date.toDateKey(),
                punchType = punchType,
                note = note
            )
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
                ReminderScheduler.syncReminders(appContext, updated)
                if (showToast) {
                    _messages.tryEmit("Configurações salvas.")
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
}
