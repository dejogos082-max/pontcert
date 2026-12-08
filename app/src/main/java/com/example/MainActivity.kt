package com.example

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.PontoRepository
import com.example.data.ThemeMode
import com.example.data.UiState
import com.example.system.ReminderScheduler
import com.example.ui.PontoViewModel
import com.example.ui.screens.ConfiguracoesScreen
import com.example.ui.screens.HistoricoScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PontoScreen
import com.example.ui.screens.RelatorioPdfScreen
import com.example.ui.theme.PontoCertTheme
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ReminderScheduler.ensureChannel(applicationContext)
        setContent {
            PontoCertRoot()
        }
    }
}

private enum class AppTab(
    val route: String,
    val label: String,
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    PONTO("ponto", "Ponto", "PontoCert", Icons.Rounded.Fingerprint, Icons.Outlined.Fingerprint),
    HISTORICO("historico", "Histórico", "Histórico & Ciclo", Icons.Rounded.History, Icons.Outlined.History),
    RELATORIO("relatorio", "PDF", "Relatório Mensal PDF", Icons.Rounded.PictureAsPdf, Icons.Outlined.PictureAsPdf),
    AJUSTES("ajustes", "Ajustes", "Configurações CLT", Icons.Rounded.Settings, Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PontoCertRoot() {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val viewModel: PontoViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                PontoViewModel(
                    repository = PontoRepository(appContext),
                    appContext = appContext
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    var activeThemeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
    var currentTab by rememberSaveable { mutableStateOf(AppTab.PONTO) }
    var showBiometricWizardManually by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(uiState) {
        val success = uiState as? UiState.Success ?: return@LaunchedEffect
        activeThemeMode = success.data.settings.parsedThemeMode()
        if (success.data.settings.onboardingCompleted) {
            ReminderScheduler.syncFromSettings(appContext, success.data.settings)
        }
    }

    PontoCertTheme(themeMode = activeThemeMode) {
        val successData = (uiState as? UiState.Success)?.data
        val shouldShowOnboarding = successData != null &&
            (!successData.settings.onboardingCompleted || showBiometricWizardManually)

        if (shouldShowOnboarding && successData != null) {
            OnboardingScreen(
                initialSettings = successData.settings,
                isReconfiguring = showBiometricWizardManually,
                onFinish = { configured ->
                    showBiometricWizardManually = false
                    viewModel.completeOnboarding(configured)
                },
                onCancelReconfigure = if (showBiometricWizardManually) {
                    { showBiometricWizardManually = false }
                } else {
                    null
                }
            )
            return@PontoCertTheme
        }

        // Support system back gesture returning to main Ponto tab
        BackHandler(enabled = currentTab != AppTab.PONTO) {
            currentTab = AppTab.PONTO
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = currentTab.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            Spacer(modifier = Modifier.height(12.dp))
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("rail_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        when (val state = uiState) {
                            is UiState.Loading -> {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Carregando seus registros locais...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            is UiState.Error -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(24.dp),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "Erro ao acessar banco local",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = state.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            is UiState.Success -> {
                                val data = state.data
                                when (currentTab) {
                                    AppTab.PONTO -> PontoScreen(
                                        data = data,
                                        isBusy = isBusy,
                                        onRegisterPunch = { type, loc, bio ->
                                            viewModel.registerPunch(type, loc, bio)
                                        },
                                        onAddManualPunch = { date, h, m, type, note ->
                                            viewModel.addManualPunch(date, h, m, type, note)
                                        },
                                        onUpdatePunch = { existing, date, h, m, type, note ->
                                            viewModel.updatePunch(existing, date, h, m, type, note)
                                        },
                                        onDeletePunch = { id -> viewModel.deletePunch(id) },
                                        onShowSnackbar = { msg ->
                                            scope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    )

                                    AppTab.HISTORICO -> HistoricoScreen(
                                        data = data,
                                        onShiftCycle = { viewModel.shiftCycle(it) },
                                        onResetCycle = { viewModel.resetCycleToCurrent() },
                                        onAddManualPunch = { date, h, m, type, note ->
                                            viewModel.addManualPunch(date, h, m, type, note)
                                        },
                                        onUpdatePunch = { existing, date, h, m, type, note ->
                                            viewModel.updatePunch(existing, date, h, m, type, note)
                                        },
                                        onDeletePunch = { id -> viewModel.deletePunch(id) }
                                    )

                                    AppTab.RELATORIO -> RelatorioPdfScreen(
                                        data = data,
                                        onShiftCycle = { viewModel.shiftCycle(it) },
                                        onResetCycle = { viewModel.resetCycleToCurrent() },
                                        onShowSnackbar = { msg ->
                                            scope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    )

                                    AppTab.AJUSTES -> ConfiguracoesScreen(
                                        settings = data.settings,
                                        lastReserveMillis = data.lastReserveMillis,
                                        totalPunchesCount = data.allRecords.size,
                                        onSaveSettings = { viewModel.updateSettings(it) },
                                        onThemeChanged = { mode ->
                                            activeThemeMode = mode
                                            viewModel.updateThemeMode(data.settings, mode)
                                        },
                                        onOpenBiometricWizard = { showBiometricWizardManually = true },
                                        onExportBackup = { uri -> viewModel.exportBackup(uri) },
                                        onRestoreBackup = { uri -> viewModel.restoreBackup(uri) },
                                        onShowSnackbar = { msg ->
                                            scope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
