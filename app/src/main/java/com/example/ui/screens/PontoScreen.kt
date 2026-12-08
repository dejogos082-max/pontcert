package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.data.OvertimeMode
import com.example.data.PunchRecord
import com.example.data.PunchType
import com.example.data.TimePunch
import com.example.domain.CltCalculationEngine
import com.example.domain.LocalYmd
import com.example.system.BiometricCheckResult
import com.example.system.BiometricHelper
import com.example.system.LocationHelper
import com.example.ui.PontoDashboardData
import com.example.ui.components.ManualPunchDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalPontoColors
import com.example.ui.theme.PetroleumDeep
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PontoScreen(
    data: PontoDashboardData,
    isBusy: Boolean,
    onRegisterPunch: (PunchType, com.example.system.CapturedLocation, Boolean) -> Unit,
    onAddManualPunch: (LocalYmd, Int, Int, PunchType, String) -> Unit,
    onUpdatePunch: (String, LocalYmd, Int, Int, PunchType, String) -> Unit,
    onDeletePunch: (String) -> Unit,
    onShowSnackbar: (String) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pontoColors = LocalPontoColors.current

    var selectedType by remember(data.suggestedNextPunch) { mutableStateOf(data.suggestedNextPunch) }
    var isLocating by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var editingPunch by remember { mutableStateOf<TimePunch?>(null) }
    var deletingPunch by remember { mutableStateOf<TimePunch?>(null) }
    var pendingFallbackPunchType by remember { mutableStateOf<PunchType?>(null) }
    var pendingBiometricReason by remember { mutableStateOf<String?>(null) }

    fun executeLocationAndSave(type: PunchType, bioVerified: Boolean) {
        scope.launch {
            isLocating = true
            val captured = LocationHelper.captureCurrentLocation(context)
            isLocating = false
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onRegisterPunch(type, captured, bioVerified)
        }
    }

    fun startBiometricOrSave(type: PunchType) {
        if (!data.settings.requireBiometrics) {
            executeLocationAndSave(type, bioVerified = false)
            return
        }
        val activity = context as? FragmentActivity
        if (activity == null) {
            executeLocationAndSave(type, bioVerified = false)
            return
        }
        BiometricHelper.authenticateForPunch(
            activity = activity,
            title = "PontoCert • ${type.labelPt}",
            subtitle = "Use sua digital ou biometria facial para confirmar",
            onResult = { result ->
                when (result) {
                    is BiometricCheckResult.Authenticated -> {
                        executeLocationAndSave(type, bioVerified = result.usedBiometrics)
                    }
                    is BiometricCheckResult.Cancelled -> {
                        onShowSnackbar(result.reason)
                    }
                    is BiometricCheckResult.Unavailable -> {
                        pendingBiometricReason = result.reason
                        pendingFallbackPunchType = type
                    }
                }
            }
        )
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // Proceed regardless of grant so user is never blocked from clocking in
        startBiometricOrSave(selectedType)
    }

    val liveClockText = remember(data.nowMillis) {
        SimpleDateFormat("HH:mm:ss", Locale("pt", "BR")).format(Date(data.nowMillis))
    }
    val liveDateText = remember(data.nowMillis) {
        val raw = SimpleDateFormat("EEEE, dd 'de' MMMM 'de' yyyy", Locale("pt", "BR")).format(Date(data.nowMillis))
        raw.replaceFirstChar { it.titlecase(Locale("pt", "BR")) }
    }
    val currentHour = remember(data.nowMillis) {
        Calendar.getInstance().apply { timeInMillis = data.nowMillis }.get(Calendar.HOUR_OF_DAY)
    }
    val isNightHourNow = currentHour >= 22 || currentHour < 5

    LaunchedEffect(data.suggestedNextPunch) {
        selectedType = data.suggestedNextPunch
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Sync & Offline Status Bar
            item {
                SyncStatusBanner(
                    isOnline = data.isOnline,
                    hasPendingWrites = data.hasPendingWrites,
                    pendingCount = data.cycleSummary.pendingSyncCount,
                    cycleLabel = "Ciclo dia ${data.settings.cycleResetDay}: ${data.cycleSummary.period.shortRange()}"
                )
            }

            // Hero Clock + Biometric Punch Card
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        PetroleumDeep,
                                        Color(0xFF0A3743)
                                    )
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Live Status Badges Row
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (data.todayCalc.hasOpenShift) {
                                    PulsingActiveBadge()
                                }
                                if (data.todayCalc.holiday != null) {
                                    HeroTagPill(
                                        text = if (data.todayCalc.holiday.mandatoryNational) {
                                            "Feriado Nacional 100% • ${data.todayCalc.holiday.name}"
                                        } else {
                                            data.todayCalc.holiday.name
                                        },
                                        bg = pontoColors.overtime100.copy(alpha = 0.25f),
                                        fg = Color(0xFFFFD4D4)
                                    )
                                } else if (data.todayCalc.isSunday) {
                                    HeroTagPill(
                                        text = "Domingo • Adicional 100% CLT",
                                        bg = pontoColors.overtime100.copy(alpha = 0.25f),
                                        fg = Color(0xFFFFD4D4)
                                    )
                                } else if (data.todayCalc.isSaturday) {
                                    HeroTagPill(
                                        text = "Sábado • Extra 50% CLT",
                                        bg = pontoColors.overtime50.copy(alpha = 0.25f),
                                        fg = Color(0xFFFEF08A)
                                    )
                                }
                                if (isNightHourNow) {
                                    HeroTagPill(
                                        text = "Horário Noturno 20% (52m30s)",
                                        bg = Color(0xFF4338CA).copy(alpha = 0.45f),
                                        fg = Color(0xFFE0E7FF)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Text(
                                text = liveClockText,
                                style = MaterialTheme.typography.displayLarge,
                                color = Color.White,
                                modifier = Modifier.testTag("live_clock_text")
                            )
                            Text(
                                text = liveDateText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.82f)
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            // Punch Type Selector (supports unlimited daily punches)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                PunchType.entries.forEach { type ->
                                    val isSelected = selectedType == type
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isSelected) {
                                            pontoColors.emerald
                                        } else {
                                            Color.White.copy(alpha = 0.12f)
                                        },
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { selectedType = type }
                                            .testTag("punch_type_${type.name.lowercase()}")
                                    ) {
                                        Text(
                                            text = type.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            // Main Biometric Punch Button
                            Button(
                                onClick = {
                                    if (!LocationHelper.hasLocationPermission(context)) {
                                        locationPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                                Manifest.permission.ACCESS_FINE_LOCATION
                                            )
                                        )
                                    } else {
                                        startBiometricOrSave(selectedType)
                                    }
                                },
                                enabled = !isBusy && !isLocating,
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = pontoColors.emerald,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .testTag("punch_clock_button")
                            ) {
                                if (isBusy || isLocating) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        color = Color.White,
                                        strokeWidth = 2.5.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = if (isLocating) "Obtendo localização GPS..." else "Registrando ponto...",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (data.settings.requireBiometrics) {
                                            Icons.Rounded.Fingerprint
                                        } else {
                                            Icons.Rounded.Schedule
                                        },
                                        contentDescription = "Bater Ponto",
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "Bater ${selectedType.labelPt}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = if (data.settings.requireBiometrics) {
                                    "Digital / Biometria facial + GPS registrados automaticamente"
                                } else {
                                    "Geolocalização GPS registrada automaticamente"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }

            // Daily Progress & CLT Breakdown Card
            item {
                val today = data.todayCalc
                val targetMinutes = data.settings.dailyShiftMinutes.coerceAtLeast(1)
                val progress = (today.cltWorkedMinutes.toFloat() / targetMinutes.toFloat()).coerceIn(0f, 1f)

                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Jornada de Hoje",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Turno: ${CltCalculationEngine.formatMinutes(data.settings.dailyShiftMinutes)} • Refeição: ${CltCalculationEngine.formatMinutes(data.settings.mealBreakMinutes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = CltCalculationEngine.formatMinutes(today.cltWorkedMinutes),
                                style = MaterialTheme.typography.headlineSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (today.overtime50Minutes > 0 || today.overtime100Minutes > 0) {
                                pontoColors.emerald
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MiniMetricChip(
                                label = "Intervalo",
                                value = CltCalculationEngine.formatMinutes(today.breakTakenMinutes),
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            MiniMetricChip(
                                label = if (today.isHolidayOrSunday) "Extra 100%" else "Extra 50%",
                                value = CltCalculationEngine.formatMinutes(
                                    if (today.isHolidayOrSunday) today.overtime100Minutes else today.overtime50Minutes
                                ),
                                containerColor = if (today.isHolidayOrSunday) {
                                    pontoColors.overtime100Container
                                } else {
                                    pontoColors.overtime50Container
                                },
                                contentColor = if (today.isHolidayOrSunday) {
                                    pontoColors.overtime100
                                } else {
                                    pontoColors.overtime50
                                },
                                modifier = Modifier.weight(1f)
                            )
                            MiniMetricChip(
                                label = "Noturna 20%",
                                value = CltCalculationEngine.formatMinutes(today.nightReducedMinutes),
                                containerColor = pontoColors.nightShiftContainer,
                                contentColor = pontoColors.nightShift,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Cycle quick bar
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (data.settings.parsedOvertimeMode() == OvertimeMode.TIME_BANK) {
                                        "Saldo Banco de Horas (Ciclo)"
                                    } else {
                                        "Extras Acumuladas no Ciclo"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                val cycleHighlight = if (data.settings.parsedOvertimeMode() == OvertimeMode.TIME_BANK) {
                                    CltCalculationEngine.formatMinutes(data.cycleSummary.timeBankBalanceMinutes, signed = true)
                                } else {
                                    CltCalculationEngine.formatMinutes(
                                        data.cycleSummary.totalOvertime50Minutes + data.cycleSummary.totalOvertime100Minutes
                                    )
                                }
                                Text(
                                    text = cycleHighlight,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }

            // Today's Punches Header + Manual Add Button
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Marcações de Hoje (${data.todayCalc.records.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(
                        onClick = { showManualDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("add_manual_punch_button")
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = "Adicionar ponto manual",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Manual", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (data.todayCalc.records.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Nenhuma batida registrada hoje",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Toque em \"Bater Entrada\" acima para iniciar seu turno com biometria e localização GPS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = data.todayCalc.records,
                    key = { it.punch.id.ifBlank { "${it.punch.epochMillis}_${it.punch.punchType}" } }
                ) { record ->
                    PunchItemCard(
                        record = record,
                        onEdit = { editingPunch = record.punch },
                        onDelete = { deletingPunch = record.punch }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showManualDialog) {
        ManualPunchDialog(
            defaultType = selectedType,
            onDismiss = { showManualDialog = false },
            onConfirm = { date, hour, minute, type, note ->
                showManualDialog = false
                onAddManualPunch(date, hour, minute, type, note)
            }
        )
    }

    editingPunch?.let { punch ->
        ManualPunchDialog(
            initialPunch = punch,
            onDismiss = { editingPunch = null },
            onConfirm = { date, hour, minute, type, note ->
                val id = punch.id
                editingPunch = null
                onUpdatePunch(id, date, hour, minute, type, note)
            }
        )
    }

    deletingPunch?.let { punch ->
        AlertDialog(
            onDismissRequest = { deletingPunch = null },
            title = { Text("Excluir marcação?") },
            text = {
                Text(
                    "Deseja remover ${punch.parsedPunchType().labelPt} às ${CltCalculationEngine.formatTimeOfDay(punch.epochMillis)}?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = punch.id
                        deletingPunch = null
                        onDeletePunch(id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Excluir")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingPunch = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Graceful biometric fallback dialog when device/emulator has no biometrics enrolled
    pendingFallbackPunchType?.let { fallbackType ->
        AlertDialog(
            onDismissRequest = { pendingFallbackPunchType = null },
            title = { Text("Biometria indisponível") },
            text = {
                Text(
                    "${pendingBiometricReason ?: "Biometria não configurada neste aparelho."} Deseja confirmar a batida de ${fallbackType.labelPt} agora com geolocalização?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingFallbackPunchType = null
                        executeLocationAndSave(fallbackType, bioVerified = false)
                    },
                    modifier = Modifier.testTag("confirm_fallback_punch_button")
                ) {
                    Text("Confirmar Ponto")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingFallbackPunchType = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun SyncStatusBanner(
    isOnline: Boolean,
    hasPendingWrites: Boolean,
    pendingCount: Int,
    cycleLabel: String
) {
    val pontoColors = LocalPontoColors.current
    val (bg, fg, icon, text) = when {
        !isOnline -> Quadruple(
            pontoColors.overtime50Container,
            pontoColors.overtime50,
            Icons.Rounded.CloudOff,
            "Modo Offline • Sincroniza ao reconectar"
        )
        hasPendingWrites || pendingCount > 0 -> Quadruple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary,
            Icons.Rounded.CloudSync,
            "Sincronizando registros pendentes..."
        )
        else -> Quadruple(
            pontoColors.emeraldContainer,
            pontoColors.onEmeraldContainer,
            Icons.Rounded.CloudDone,
            "Sincronizado na nuvem"
        )
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    color = fg,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = cycleLabel,
                style = MaterialTheme.typography.labelSmall,
                color = fg.copy(alpha = 0.85f)
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun PulsingActiveBadge() {
    val transition = rememberInfiniteTransition(label = "shift_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse_alpha"
    )
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF059669).copy(alpha = 0.28f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(alpha)
                    .clip(CircleShape)
                    .background(Color(0xFF34D399))
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Em expediente",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFA7F3D0),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun HeroTagPill(text: String, bg: Color, fg: Color) {
    Surface(shape = RoundedCornerShape(20.dp), color = bg) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MiniMetricChip(
    label: String,
    value: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
        }
    }
}

@Composable
fun PunchItemCard(
    record: PunchRecord,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val punch = record.punch
    val type = punch.parsedPunchType()
    val pontoColors = LocalPontoColors.current
    val badgeBg = if (type.opensWorkInterval) pontoColors.emeraldContainer else MaterialTheme.colorScheme.primaryContainer
    val badgeFg = if (type.opensWorkInterval) pontoColors.onEmeraldContainer else MaterialTheme.colorScheme.onPrimaryContainer

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = badgeBg
            ) {
                Text(
                    text = CltCalculationEngine.formatTimeOfDay(punch.epochMillis),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = type.labelPt,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (punch.biometricVerified) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = "Verificado por biometria",
                            tint = pontoColors.emerald,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    if (record.pendingSync) {
                        Icon(
                            imageVector = Icons.Rounded.CloudSync,
                            contentDescription = "Aguardando sincronização",
                            tint = pontoColors.overtime50,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                if (punch.addressLabel.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = punch.addressLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!punch.note.isNullOrBlank()) {
                    Text(
                        text = punch.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Editar marcação",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Excluir marcação",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
