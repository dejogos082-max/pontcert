package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.UserWorkSettings
import com.example.domain.CltCalculationEngine
import com.example.system.BiometricAvailability
import com.example.system.BiometricHelper
import com.example.system.ReminderScheduler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalPontoColors
import com.example.ui.theme.PetroleumDeep

@Composable
fun OnboardingScreen(
    initialSettings: UserWorkSettings,
    isReconfiguring: Boolean = false,
    onFinish: (UserWorkSettings) -> Unit,
    onCancelReconfigure: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val pontoColors = LocalPontoColors.current

    var step by remember { mutableIntStateOf(1) }
    var bioStatus by remember { mutableStateOf(BiometricHelper.checkStatus(context)) }
    var bioTestedOk by remember { mutableStateOf(false) }
    var bioTestFeedback by remember { mutableStateOf<String?>(null) }

    var requireBiometrics by remember(initialSettings) {
        mutableStateOf(
            if (isReconfiguring) initialSettings.requireBiometrics
            else bioStatus.canUseBiometric
        )
    }
    var employeeName by remember(initialSettings) {
        mutableStateOf(initialSettings.employeeName.orEmpty())
    }
    var scheduledShiftEnabled by remember(initialSettings) {
        mutableStateOf(initialSettings.scheduledShiftEnabled)
    }
    var scheduledStartMinute by remember(initialSettings) {
        mutableIntStateOf(initialSettings.scheduledStartMinute)
    }
    var scheduledEndMinute by remember(initialSettings) {
        mutableIntStateOf(initialSettings.scheduledEndMinute)
    }
    var remindersEnabled by remember(initialSettings) {
        mutableStateOf(initialSettings.remindersEnabled)
    }
    var hasNotifPerm by remember {
        mutableStateOf(ReminderScheduler.hasNotificationPermission(context))
    }
    var hasExactAlarmPerm by remember {
        mutableStateOf(ReminderScheduler.canScheduleExactAlarms(context))
    }

    // Re-check biometric & permission status whenever user returns from Android Settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updatedBio = BiometricHelper.checkStatus(context)
                bioStatus = updatedBio
                if (updatedBio.canUseBiometric && !isReconfiguring) {
                    requireBiometrics = true
                }
                hasNotifPerm = ReminderScheduler.hasNotificationPermission(context)
                hasExactAlarmPerm = ReminderScheduler.canScheduleExactAlarms(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted || ReminderScheduler.hasNotificationPermission(context)
        if (hasNotifPerm) {
            remindersEnabled = true
            ReminderScheduler.sendTestNotificationNow(context)
        }
    }

    BackHandler(enabled = step == 2 || (isReconfiguring && onCancelReconfigure != null)) {
        if (step == 2) {
            step = 1
        } else {
            onCancelReconfigure?.invoke()
        }
    }

    fun buildResultSettings(): UserWorkSettings = initialSettings.copy(
        employeeName = employeeName.trim().ifEmpty { null },
        requireBiometrics = requireBiometrics && (bioStatus.canUseBiometric || bioStatus.canUseDeviceCredential),
        scheduledShiftEnabled = scheduledShiftEnabled,
        scheduledStartMinute = scheduledStartMinute,
        scheduledEndMinute = scheduledEndMinute,
        remindersEnabled = remindersEnabled,
        reminderEntryMinute = if (scheduledShiftEnabled) scheduledStartMinute else initialSettings.reminderEntryMinute,
        reminderExitMinute = if (scheduledShiftEnabled) scheduledEndMinute else initialSettings.reminderExitMinute,
        onboardingCompleted = true
    )

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header Banner
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(PetroleumDeep, Color(0xFF0A3743))
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "PontoCert • Passo $step de 2",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFFA7F3D0),
                                    fontWeight = FontWeight.Bold
                                )
                                if (isReconfiguring && onCancelReconfigure != null) {
                                    TextButton(onClick = onCancelReconfigure) {
                                        Text("Fechar", color = Color.White)
                                    }
                                }
                            }
                            Text(
                                text = if (step == 1) {
                                    "Configure sua Digital ou Biometria Facial"
                                } else {
                                    "Turno, Atrasos CLT e Alertas"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (step == 1) {
                                    "Seus dados ficam 100% salvos localmente no seu aparelho com reserva automática."
                                } else {
                                    "Defina seu horário opcional para cálculo automático de atrasos CLT e ative alertas precisos."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                            LinearProgressIndicator(
                                progress = { if (step == 1) 0.5f else 1f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = pontoColors.emerald,
                                trackColor = Color.White.copy(alpha = 0.2f)
                            )
                        }
                    }
                }

                if (step == 1) {
                    // Step 1: Biometric Verification & Enrollment Setup
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (bioStatus.canUseBiometric) {
                                        pontoColors.emeraldContainer
                                    } else {
                                        pontoColors.overtime50Container
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (bioStatus.canUseBiometric) {
                                                Icons.Rounded.Fingerprint
                                            } else {
                                                Icons.Rounded.Security
                                            },
                                            contentDescription = null,
                                            tint = if (bioStatus.canUseBiometric) {
                                                pontoColors.emerald
                                            } else {
                                                pontoColors.overtime50
                                            },
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bioStatus.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = bioStatus.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // Guided step-by-step instructions
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Passos rápidos para ativar com segurança:",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "1. Cadastre sua impressão digital ou biometria facial nas configurações do Android (se ainda não tiver).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "2. Toque em \"Testar Biometria Agora\" para validar que o sensor responde normalmente.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "3. Escolha abaixo se deseja exigir biometria a cada batida de ponto.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }

                            // Action Buttons: Test Biometric + Open Android Biometric Settings
                            if (bioStatus.canUseBiometric || bioStatus.canUseDeviceCredential) {
                                Button(
                                    onClick = {
                                        val activity = context as? FragmentActivity
                                        if (activity == null) {
                                            bioTestFeedback = "Não foi possível iniciar o teste nesta tela."
                                            return@Button
                                        }
                                        BiometricHelper.authenticateForPunch(
                                            activity = activity,
                                            title = "Teste de Biometria • PontoCert",
                                            subtitle = "Encoste sua digital ou use biometria facial para testar",
                                            onSuccess = {
                                                bioTestedOk = true
                                                requireBiometrics = true
                                                bioTestFeedback = "Biometria validada com sucesso! Sensor funcionando perfeitamente."
                                            },
                                            onError = { err ->
                                                bioTestedOk = false
                                                bioTestFeedback = err
                                            }
                                        )
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = pontoColors.emerald,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("onboarding_test_biometric_button")
                                ) {
                                    Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (bioTestedOk) "Biometria Testada com Sucesso" else "Testar Biometria Agora",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (!bioStatus.canUseBiometric || bioStatus.availability == BiometricAvailability.NOT_ENROLLED) {
                                OutlinedButton(
                                    onClick = { BiometricHelper.openBiometricEnrollment(context) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("onboarding_open_biometric_settings")
                                ) {
                                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Abrir Configurações de Digital / Rosto")
                                }
                            }

                            bioTestFeedback?.let { feedback ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (bioTestedOk) pontoColors.emeraldContainer else pontoColors.overtime50Container,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (bioTestedOk) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = if (bioTestedOk) pontoColors.emerald else pontoColors.overtime50,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = feedback,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (bioTestedOk) pontoColors.onEmeraldContainer else pontoColors.overtime50
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Exigir biometria ao bater ponto",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Você pode ativar ou desativar a qualquer momento em Ajustes.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = requireBiometrics,
                                    enabled = bioStatus.canUseBiometric || bioStatus.canUseDeviceCredential,
                                    onCheckedChange = { requireBiometrics = it },
                                    modifier = Modifier.testTag("onboarding_require_bio_switch")
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { step = 2 },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("onboarding_next_button")
                    ) {
                        Text("Continuar para Turno e Alertas", fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                    }
                } else {
                    // Step 2: Optional Shift Schedule (CLT delays) + Notification Permissions
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = employeeName,
                                onValueChange = { if (it.length <= 80) employeeName = it },
                                label = { Text("Seu nome (opcional, aparece no PDF)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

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
                                            text = "Opcional: calcula atrasos pela tolerância CLT (5 min/batida, 10 min/dia).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = scheduledShiftEnabled,
                                    onCheckedChange = { scheduledShiftEnabled = it },
                                    modifier = Modifier.testTag("onboarding_shift_schedule_switch")
                                )
                            }

                            if (scheduledShiftEnabled) {
                                OnboardingTimeRow("Início do turno", scheduledStartMinute) {
                                    scheduledStartMinute = it
                                }
                                OnboardingTimeRow("Encerramento do turno", scheduledEndMinute) {
                                    scheduledEndMinute = it
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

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
                                            text = "Alertas exatos + aviso após 10 min",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Avisa no horário e lembra novamente após 10 min se você esquecer.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = remindersEnabled,
                                    onCheckedChange = { enabled ->
                                        remindersEnabled = enabled
                                        if (enabled && !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                )
                            }

                            if (remindersEnabled && !hasNotifPerm) {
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
                                    Text("Permitir Notificações")
                                }
                            }

                            if (remindersEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasExactAlarmPerm) {
                                OutlinedButton(
                                    onClick = { ReminderScheduler.openExactAlarmSettings(context) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Ativar Alarmes Exatos (Recomendado)")
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { step = 1 },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.height(54.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Voltar")
                        }
                        Button(
                            onClick = { onFinish(buildResultSettings()) },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = pontoColors.emerald,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("onboarding_finish_button")
                        ) {
                            Text(
                                text = if (isReconfiguring) "Salvar e Voltar" else "Começar a Usar",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun OnboardingTimeRow(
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
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = { onChange((minuteOfDay + 15) % 1440) }) {
                Icon(Icons.Rounded.Add, contentDescription = "Avançar 15 min em $label")
            }
        }
    }
}
