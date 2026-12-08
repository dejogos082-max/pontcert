package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.OvertimeMode
import com.example.domain.CltCalculationEngine
import com.example.system.PdfReportGenerator
import com.example.ui.PontoDashboardData
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalPontoColors
import kotlinx.coroutines.launch

@Composable
fun RelatorioPdfScreen(
    data: PontoDashboardData,
    onShiftCycle: (Int) -> Unit,
    onResetCycle: () -> Unit,
    onShowSnackbar: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pontoColors = LocalPontoColors.current
    val summary = data.cycleSummary

    var isGenerating by remember { mutableStateOf(false) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isGenerating = true
                val result = PdfReportGenerator.generateToDocumentUri(
                    context = context,
                    targetUri = uri,
                    summary = summary,
                    settings = data.settings
                )
                isGenerating = false
                if (result.isSuccess) {
                    onShowSnackbar("Relatório PDF salvo com sucesso!")
                } else {
                    onShowSnackbar(
                        result.exceptionOrNull()?.localizedMessage ?: "Erro ao salvar PDF."
                    )
                }
            }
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
            item {
                CycleNavigatorCard(
                    rangeLabel = summary.period.displayRange(),
                    resetDay = summary.period.resetDay,
                    isCurrentCycle = data.cycleOffset == 0,
                    onPrevious = { onShiftCycle(-1) },
                    onNext = { onShiftCycle(1) },
                    onResetCurrent = onResetCycle
                )
            }

            // Export Actions Card
            item {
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureAsPdf,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Espelho de Ponto Mensal (PDF)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Formato A4 com resumo CLT 2027, atrasos, geolocalização e assinatura.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    savePdfLauncher.launch(PdfReportGenerator.buildFileName(summary))
                                },
                                enabled = !isGenerating,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = pontoColors.emerald,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("export_pdf_button")
                            ) {
                                if (isGenerating) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Salvar PDF", style = MaterialTheme.typography.labelLarge)
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        isGenerating = true
                                        val result = PdfReportGenerator.generateToShareableUri(
                                            context = context,
                                            summary = summary,
                                            settings = data.settings
                                        )
                                        isGenerating = false
                                        result.onSuccess { uri ->
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/pdf"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                putExtra(
                                                    Intent.EXTRA_SUBJECT,
                                                    "PontoCert - Espelho ${summary.period.displayRange()}"
                                                )
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(shareIntent, "Compartilhar Espelho PDF")
                                            )
                                        }.onFailure { err ->
                                            onShowSnackbar(err.localizedMessage ?: "Erro ao compartilhar PDF.")
                                        }
                                    }
                                },
                                enabled = !isGenerating,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("share_pdf_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Compartilhar", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            // Preview Document Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Pré-visualização do Relatório",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Colaborador: ${data.settings.employeeName?.ifBlank { null } ?: "Colaborador PontoCert"}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Turno: ${CltCalculationEngine.formatMinutes(data.settings.dailyShiftMinutes)}/dia • Intervalo: ${CltCalculationEngine.formatMinutes(data.settings.mealBreakMinutes)} • ${summary.overtimeMode.labelPt}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                        PdfPreviewRow("Total Trabalhado (CLT)", CltCalculationEngine.formatMinutes(summary.totalCltWorkedMinutes))
                        PdfPreviewRow("Horas Normais", CltCalculationEngine.formatMinutes(summary.totalRegularMinutes))
                        PdfPreviewRow("Horas Extras 50% (Úteis/Sáb)", CltCalculationEngine.formatMinutes(summary.totalOvertime50Minutes))
                        PdfPreviewRow("Extras 100% (Domingos/Feriados)", CltCalculationEngine.formatMinutes(summary.totalOvertime100Minutes))
                        PdfPreviewRow(
                            "Adicional Noturno 20% (52m30s)",
                            "${CltCalculationEngine.formatMinutes(summary.totalNightReducedMinutes)} (${CltCalculationEngine.formatMinutes(summary.totalNightClockMinutes)} relógio)"
                        )
                        if (data.settings.scheduledShiftEnabled || summary.totalDelayMinutes > 0) {
                            PdfPreviewRow(
                                "Atrasos / Saída Antecipada (CLT)",
                                CltCalculationEngine.formatMinutes(summary.totalDelayMinutes)
                            )
                        }
                        if (summary.overtimeMode == OvertimeMode.TIME_BANK) {
                            PdfPreviewRow(
                                "Saldo Banco de Horas",
                                CltCalculationEngine.formatMinutes(summary.timeBankBalanceMinutes, signed = true)
                            )
                        }
                    }
                }
            }

            // Daily table preview
            item {
                Text(
                    text = "Dias incluídos no PDF (${summary.days.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            if (summary.days.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Nenhuma batida registrada neste ciclo ainda. Você ainda pode exportar o espelho zerado em PDF.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(
                    items = summary.days.sortedBy { it.date },
                    key = { "pdf_${it.date.toDateKey()}" }
                ) { day ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${day.date.toShortBr()} (${day.date.dayOfWeekShortPt()})${day.holiday?.let { " • ${it.name}" } ?: ""}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = day.records.joinToString(" • ") {
                                        CltCalculationEngine.formatTimeOfDay(it.punch.epochMillis)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = CltCalculationEngine.formatMinutes(day.cltWorkedMinutes),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                val extraTotal = day.overtime50Minutes + day.overtime100Minutes
                                if (extraTotal > 0) {
                                    Text(
                                        text = "+${CltCalculationEngine.formatMinutes(extraTotal)} extra",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pontoColors.emerald
                                    )
                                }
                                if (day.totalDelayMinutes > 0) {
                                    Text(
                                        text = "Atraso ${CltCalculationEngine.formatMinutes(day.totalDelayMinutes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun PdfPreviewRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold
        )
    }
}
