package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.LocalBackupManager
import com.example.data.OvertimeMode
import com.example.data.ThemeMode
import com.example.data.UserWorkSettings
import com.example.domain.CltCalculationEngine
import com.example.system.BiometricHelper
import com.example.system.ReminderScheduler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalPontoColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfiguracoesScreen(
    settings: UserWorkSettings,
    lastReserveMillis: Long?,
    totalPunchesCount: Int,
    onSaveSettings: (UserWorkSettings) -> Unit,
    onThemeChanged: (ThemeMode) -> Unit,
    onOpenBiometricWizard: () -> Unit,
    onExportBackup: (Uri) -> Unit,
    onRestoreBackup: (Uri) -> Unit,
    onShowSnackbar: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val pontoColors = LocalPontoColors.current

    var employeeName by remember(settings.employeeName) { mutableStateOf(settings.employeeName.orEmpty()) }
    var dailyShiftMinutes by remember(settings.dailyShiftMinutes) { mutableIntStateOf(settings.dailyShiftMinutes) }
    var mealBreakMinutes by remember(settings.mealBreakMinutes) { mutableIntStateOf(settings.mealBreakMinutes) }
    var cycleResetDay by remember(settings.cycleResetDay) { mutableIntStateOf(settings.cycleResetDay) }
    var overtimeMode by remember(settings.overtimeMode) { mutableStateOf(settings.parsedOvertimeMode()) }
    var requireBiometrics by remember(settings.requireBiometrics) { mutableStateOf(settings.requireBiometrics) }
    var themeMode by remember(settings.themeMode) { mutableStateOf(settings.parsedThemeMode()) }
    var remindersEnabled by remember(settings.remindersEnabled) { mutableStateOf(settings.remindersEnabled) }
    var reminderEntry by remember(settings.reminderEntryMinute) { mutableIntStateOf(settings.reminderEntryMinute) }
    var reminderBreakStart by remember(settings.reminderBreakStartMinute) { mutableIntStateOf(settings.reminderBreakStartMinute) }
    var reminderBreakEnd by remember(settings.reminderBreakEndMinute) { mutableIntStateOf(settings.reminderBreakEndMinute) }
    var reminderExit by remember(settings.reminderExitMinute) { mutableIntStateOf(settings.reminderExitMinute) }
    var scheduledShiftEnabled by remember(settings.scheduledShiftEnabled) { mutableStateOf(settings.scheduledShiftEnabled) }
    var scheduledStartMinute by remember(settings.scheduledStartMinute) { mutableIntStateOf(settings.scheduledStartMinute) }
    var scheduledEndMinute by remember(settings.scheduledEndMinute) { mutableIntStateOf(settings.scheduledEndMinute) }

    var hasNotifPerm by remember { mutableStateOf(ReminderScheduler.hasNotificationPermission(context)) }
    var hasExactAlarmPerm by remember { mutableStateOf(ReminderScheduler.canScheduleExactAlarms(context)) }
    var bioStatus by remember { mutableStateOf(BiometricHelper.checkStatus(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPerm = ReminderScheduler.hasNotificationPermission(context)
                hasExactAlarmPerm = ReminderScheduler.canScheduleExactAlarms(context)
                bioStatus = BiometricHelper.checkStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun buildCurrentSettings(): UserWorkSettings = settings.copy(
        employeeName = employeeName.trim().ifEmpty { null },
        dailyShiftMinutes = dailyShiftMinutes,
        mealBreakMinutes = mealBreakMinutes,
        cycleResetDay = cycleResetDay,
        overtimeMode = overtimeMode.name,
        requireBiometrics = requireBiometrics,
        themeMode = themeMode.name,
        remindersEnabled = remindersEnabled,
        reminderEntryMinute = reminderEntry,
        reminderBreakStartMinute = reminderBreakStart,
        reminderBreakEndMinute = reminderBreakEnd,
        reminderExitMinute = reminderExit,
        scheduledShiftEnabled = scheduledShiftEnabled,
        scheduledStartMinute = scheduledStartMinute,
        scheduledEndMinute = scheduledEndMinute
    )

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted || ReminderScheduler.hasNotificationPermission(context)
        if (hasNotifPerm) {
            remindersEnabled = true
            onSaveSettings(buildCurrentSettings().copy(remindersEnabled = true))
            ReminderScheduler.sendTestNotificationNow(context)
        } else {
            onShowSnackbar("Permissão de notificações negada. Ative nas configurações do Android.")
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportBackup(uri)
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onRestoreBackup(uri)
    }

    val previewCycle = remember(cycleResetDay) {
        CltCalculationEngine.getCyclePeriod(resetDay = cycleResetDay)
    }

    val reserveLabel = remember(lastReserveMillis) {
        if (lastReserveMillis == null) {
            "Será criada automaticamente ao salvar dados"
        } else {
            val fmt = SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", Locale("pt", "BR"))
            "Última reserva local: ${fmt.format(Date(lastReserveMillis))}"
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Jornada, Turno e Horário Opcional de Atrasos
            item {
                SettingsSectionCard(title = "Jornada, Intervalo e Atrasos CLT") {
                    OutlinedTextField(
                        value = employeeName,
                        onValueChange = { if (it.length <= 80) employeeName = it },
                        label = { Text("Nome do colaborador (para relatório PDF)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("employee_name_input")
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    DurationConfigRow(
                        label = "Horas do Turno em 1 Dia",
                        minutes = dailyShiftMinutes,
                        step = 10,
                        min = 240,
                        max = 720,
                        presets = listOf(360 to "6h", 440 to "7h20", 480 to "8h", 528 to "8h48", 720 to "12h"),
                        onChange = { dailyShiftMinutes = it }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    DurationConfigRow(
                        label = "Intervalo de Refeição",
                        minutes = mealBreakMinutes,
                        step = 15,
                        min = 15,
                        max = 180,
                        presets = listOf(15 to "15m", 30 to "30m", 60 to "1h", 90 to "1h30", 120 to "2h"),
                        onChange = { mealBreakMinutes = it }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    // Optional Start/End Shift Schedule for CLT Delay Calculation
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Definir horário de início e fim do turno",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Opcional • calcula atrasos pela tolerância CLT (5 min/batida, 10 min/dia).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = scheduledShiftEnabled,
                            onCheckedChange = { scheduledShiftEnabled = it },
                            modifier = Modifier.testTag("scheduled_shift_switch")
                        )
                    }

                    if (scheduledShiftEnabled) {
                        ReminderTimeRow("Horário de Início do Turno", scheduledStartMinute) {
                            scheduledStartMinute = it
                        }
                        ReminderTimeRow("Horário de Encerramento", scheduledEndMinute) {
                            scheduledEndMinute = it
                        }
                    }
                }
            }

            // 2. Regime Trabalhista CLT 2027
            item {
                SettingsSectionCard(title = "Regime CLT Brasil 2027") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Gavel,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Alternar entre Horas Extras ou Banco de Horas",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OvertimeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = overtimeMode == mode,
                                onClick = { overtimeMode = mode },
                                label = { Text(mode.labelPt) },
                                modifier = Modifier.testTag("mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Regras Fixas CLT 2027 Aplicadas Automaticamente:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "• Horas Extras Dias Úteis e Sábado: +50%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "• Domingos e Feriados Nacionais (incl. 20 Nov): +100%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "• Adicional Noturno Urbano (22h–05h + prorrogação): +20% com hora reduzida de 52m30s",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "• Tolerância de Atraso (Art. 58 §1º CLT): até 5 min/batida e 10 min/dia",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            // 3. Reinício do Ciclo Mensal
            item {
                SettingsSectionCard(title = "Fechamento do Ciclo Mensal") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Reiniciar horas todo dia",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Ciclo atual: ${previewCycle.displayRange()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (cycleResetDay > 1) cycleResetDay-- },
                                modifier = Modifier.testTag("decrease_reset_day")
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Diminuir dia de reinício")
                            }
                            Text(
                                text = "Dia $cycleResetDay",
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { if (cycleResetDay < 28) cycleResetDay++ },
                                modifier = Modifier.testTag("increase_reset_day")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Aumentar dia de reinício")
                            }
                        }
                    }
                }
            }

            // 4. Notificações Inteligentes (AlarmManager Exato + 10 min)
            item {
                SettingsSectionCard(title = "Notificações e Alarmes de Ponto") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = pontoColors.emerald,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Alerta exato + aviso após 10 min",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Dispara no horário exato e avisa 10 min depois se esquecer (ignora domingos e feriados).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = remindersEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    remindersEnabled = enabled
                                }
                            },
                            modifier = Modifier.testTag("reminders_switch")
                        )
                    }

                    // Live Notification & Exact Alarm Status Chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusIndicatorChip(
                            ok = hasNotifPerm,
                            label = if (hasNotifPerm) "Notificações: Permitidas" else "Notificações: Bloqueadas"
                        )
                        StatusIndicatorChip(
                            ok = hasExactAlarmPerm,
                            label = if (hasExactAlarmPerm) "Alarme Exato: Ativo" else "Alarme Exato: Desativado"
                        )
                    }

                    if (!hasNotifPerm) {
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    ReminderScheduler.openNotificationSettings(context)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Conceder Permissão de Notificações")
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasExactAlarmPerm) {
                        OutlinedButton(
                            onClick = { ReminderScheduler.openExactAlarmSettings(context) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Alarm, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Ativar Alarmes Exatos nas Configurações")
                        }
                    }

                    if (remindersEnabled) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        ReminderTimeRow("Entrada", reminderEntry) { reminderEntry = it }
                        ReminderTimeRow("Saída Intervalo", reminderBreakStart) { reminderBreakStart = it }
                        ReminderTimeRow("Volta Intervalo", reminderBreakEnd) { reminderBreakEnd = it }
                        ReminderTimeRow("Saída do Turno", reminderExit) { reminderExit = it }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val sent = ReminderScheduler.sendTestNotificationNow(context)
                                    onShowSnackbar(
                                        if (sent) "Notificação de teste enviada agora!"
                                        else "Permita notificações primeiro para testar."
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_notification_now_button")
                            ) {
                                Text("Testar Agora", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = {
                                    val ok = ReminderScheduler.scheduleTestAlarmIn10Seconds(context)
                                    onShowSnackbar(
                                        if (ok) "Alarme de teste agendado para 10 segundos! Pode minimizar o app."
                                        else "Permita notificações primeiro para testar o alarme."
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_alarm_10s_button")
                            ) {
                                Text("Alarme (10s)", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // 5. Segurança Biométrica & Aparência
            item {
                SettingsSectionCard(title = "Biometria e Aparência") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Exigir biometria ao bater ponto",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = bioStatus.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = requireBiometrics,
                            onCheckedChange = { requireBiometrics = it },
                            modifier = Modifier.testTag("biometrics_switch")
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenBiometricWizard,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reopen_biometric_wizard_button")
                    ) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Configurar ou Testar Digital / Rosto")
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.DarkMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Tema visual (Modo Escuro Automático)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = {
                                    themeMode = mode
                                    onThemeChanged(mode)
                                },
                                label = { Text(mode.labelPt) }
                            )
                        }
                    }
                }
            }

            // Save Button
            item {
                Button(
                    onClick = { onSaveSettings(buildCurrentSettings()) },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = pontoColors.emerald),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("save_settings_button")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Salvar Configurações",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // 6. Armazenamento Local, Reserva Automática & Backup JSON
            item {
                SettingsSectionCard(title = "Dados Locais, Reserva e Backup JSON") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = pontoColors.emerald,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = "100% Local no Aparelho • $totalPunchesCount batidas salvas",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = reserveLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = "O PontoCert salva tudo em banco SQLite local com reserva automática em cache/arquivos privados. Exporte um arquivo JSON para guardar em segurança ou transferir de celular.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                exportBackupLauncher.launch(LocalBackupManager.buildBackupFileName())
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_json_backup_button")
                        ) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Exportar JSON", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = {
                                restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("restore_json_backup_button")
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restaurar JSON", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun StatusIndicatorChip(ok: Boolean, label: String) {
    val pontoColors = LocalPontoColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (ok) pontoColors.emeraldContainer else pontoColors.overtime50Container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (ok) pontoColors.emerald else pontoColors.overtime50,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (ok) pontoColors.onEmeraldContainer else pontoColors.overtime50
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DurationConfigRow(
    label: String,
    minutes: Int,
    step: Int,
    min: Int,
    max: Int,
    presets: List<Pair<Int, String>>,
    onChange: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onChange((minutes - step).coerceAtLeast(min)) }) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Diminuir $label")
                }
                Text(
                    text = CltCalculationEngine.formatMinutes(minutes),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = { onChange((minutes + step).coerceAtMost(max)) }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Aumentar $label")
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { (presetMin, presetLabel) ->
                FilterChip(
                    selected = minutes == presetMin,
                    onClick = { onChange(presetMin) },
                    label = { Text(presetLabel, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
    }
}

@Composable
private fun ReminderTimeRow(
    label: String,
    minuteOfDay: Int,
    onChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange((minuteOfDay + 1440 - 15) % 1440) }) {
                Icon(Icons.Rounded.Remove, contentDescription = "Recuar 15 min em $label")
            }
            Text(
                text = CltCalculationEngine.formatMinuteOfDay(minuteOfDay),
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = { onChange((minuteOfDay + 15) % 1440) }) {
                Icon(Icons.Rounded.Add, contentDescription = "Avançar 15 min em $label")
            }
        }
    }
}
