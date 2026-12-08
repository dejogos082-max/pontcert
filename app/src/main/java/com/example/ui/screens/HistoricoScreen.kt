package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.OvertimeMode
import com.example.data.PunchType
import com.example.data.TimePunch
import com.example.domain.CltCalculationEngine
import com.example.domain.DailyCalculation
import com.example.domain.LocalYmd
import com.example.ui.PontoDashboardData
import com.example.ui.components.ManualPunchDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalPontoColors

private enum class HistoryFilter(val label: String) {
    ALL("Todos"),
    OVERTIME("Com Extras"),
    DELAYS("Com Atraso"),
    HOLIDAY_WEEKEND("Fins de Sem. / Feriados"),
    NIGHT("Noturno")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoricoScreen(
    data: PontoDashboardData,
    onShiftCycle: (Int) -> Unit,
    onResetCycle: () -> Unit,
    onAddManualPunch: (LocalYmd, Int, Int, PunchType, String) -> Unit,
    onUpdatePunch: (TimePunch, LocalYmd, Int, Int, PunchType, String) -> Unit,
    onDeletePunch: (String) -> Unit
) {
    val summary = data.cycleSummary
    val pontoColors = LocalPontoColors.current
    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var showAddManual by remember { mutableStateOf(false) }
    var editingPunch by remember { mutableStateOf<TimePunch?>(null) }
    var deletingPunch by remember { mutableStateOf<TimePunch?>(null) }

    val filteredDays = remember(summary.days, selectedFilter) {
        when (selectedFilter) {
            HistoryFilter.ALL -> summary.days
            HistoryFilter.OVERTIME -> summary.days.filter { it.overtime50Minutes > 0 || it.overtime100Minutes > 0 }
            HistoryFilter.DELAYS -> summary.days.filter { it.totalDelayMinutes > 0 }
            HistoryFilter.HOLIDAY_WEEKEND -> summary.days.filter { it.isSunday || it.isSaturday || it.holiday != null }
            HistoryFilter.NIGHT -> summary.days.filter { it.nightReducedMinutes > 0 }
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Cycle Switcher Card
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

            // Consolidated CLT 2027 Summary Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Resumo CLT 2027",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Regime: ${summary.overtimeMode.labelPt}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = { showAddManual = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Lançar", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SummaryStatTile(
                                title = "Trabalhadas (CLT)",
                                value = CltCalculationEngine.formatMinutes(summary.totalCltWorkedMinutes),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (summary.overtimeMode == OvertimeMode.TIME_BANK) {
                                val positive = summary.timeBankBalanceMinutes >= 0
                                SummaryStatTile(
                                    title = "Saldo Banco",
                                    value = CltCalculationEngine.formatMinutes(summary.timeBankBalanceMinutes, signed = true),
                                    containerColor = if (positive) pontoColors.emeraldContainer else pontoColors.overtime100Container,
                                    contentColor = if (positive) pontoColors.onEmeraldContainer else pontoColors.overtime100,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                SummaryStatTile(
                                    title = "Dias no Ciclo",
                                    value = "${summary.totalDaysWorked} dias",
                                    containerColor = pontoColors.emeraldContainer,
                                    contentColor = pontoColors.onEmeraldContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SummaryStatTile(
                                title = "Extras 50%",
                                value = CltCalculationEngine.formatMinutes(summary.totalOvertime50Minutes),
                                containerColor = pontoColors.overtime50Container,
                                contentColor = pontoColors.overtime50,
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatTile(
                                title = "Extras 100%",
                                value = CltCalculationEngine.formatMinutes(summary.totalOvertime100Minutes),
                                containerColor = pontoColors.overtime100Container,
                                contentColor = pontoColors.overtime100,
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatTile(
                                title = "Noturno 20%",
                                value = CltCalculationEngine.formatMinutes(summary.totalNightReducedMinutes),
                                containerColor = pontoColors.nightShiftContainer,
                                contentColor = pontoColors.nightShift,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (data.settings.scheduledShiftEnabled || summary.totalDelayMinutes > 0) {
                            val hasDelays = summary.totalDelayMinutes > 0
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (hasDelays) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Atrasos / Saída Antecipada no Ciclo (CLT 5/10 min)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (hasDelays) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Text(
                                        text = CltCalculationEngine.formatMinutes(summary.totalDelayMinutes),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = if (hasDelays) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Filter Chips
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HistoryFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            if (filteredDays.isEmpty()) {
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
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Nenhum registro encontrado neste filtro",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Todos os seus registros ficam armazenados localmente com reserva automática no aparelho.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = filteredDays,
                    key = { it.date.toDateKey() }
                ) { day ->
                    DayHistoryExpandableCard(
                        day = day,
                        overtimeMode = summary.overtimeMode,
                        onEditPunch = { editingPunch = it },
                        onDeletePunch = { deletingPunch = it }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showAddManual) {
        ManualPunchDialog(
            onDismiss = { showAddManual = false },
            onConfirm = { date, hour, minute, type, note ->
                showAddManual = false
                onAddManualPunch(date, hour, minute, type, note)
            }
        )
    }

    editingPunch?.let { punch ->
        ManualPunchDialog(
            initialPunch = punch,
            onDismiss = { editingPunch = null },
            onConfirm = { date, hour, minute, type, note ->
                val target = punch
                editingPunch = null
                onUpdatePunch(target, date, hour, minute, type, note)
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
}

@Composable
fun CycleNavigatorCard(
    rangeLabel: String,
    resetDay: Int,
    isCurrentCycle: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onResetCurrent: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.testTag("previous_cycle_button")
            ) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = "Ciclo anterior")
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = !isCurrentCycle) { onResetCurrent() }
            ) {
                Text(
                    text = rangeLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isCurrentCycle) {
                        "Ciclo atual • reinicia todo dia $resetDay"
                    } else {
                        "Toque para voltar ao ciclo atual (dia $resetDay)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(
                onClick = onNext,
                modifier = Modifier.testTag("next_cycle_button")
            ) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = "Próximo ciclo")
            }
        }
    }
}

@Composable
private fun SummaryStatTile(
    title: String,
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
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.85f)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayHistoryExpandableCard(
    day: DailyCalculation,
    overtimeMode: OvertimeMode,
    onEditPunch: (TimePunch) -> Unit,
    onDeletePunch: (TimePunch) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val pontoColors = LocalPontoColors.current

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${day.date.dayOfWeekShortPt()}, ${day.date.toDisplayBr()}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (day.holiday != null) {
                            SmallDayBadge(
                                text = day.holiday.name,
                                bg = pontoColors.overtime100Container,
                                fg = pontoColors.overtime100
                            )
                        } else if (day.isSunday) {
                            SmallDayBadge(
                                text = "Domingo 100%",
                                bg = pontoColors.overtime100Container,
                                fg = pontoColors.overtime100
                            )
                        } else if (day.isSaturday) {
                            SmallDayBadge(
                                text = "Sábado 50%",
                                bg = pontoColors.overtime50Container,
                                fg = pontoColors.overtime50
                            )
                        }
                        if (day.overtime50Minutes > 0) {
                            SmallDayBadge(
                                text = "+50%: ${CltCalculationEngine.formatMinutes(day.overtime50Minutes)}",
                                bg = pontoColors.overtime50Container,
                                fg = pontoColors.overtime50
                            )
                        }
                        if (day.overtime100Minutes > 0) {
                            SmallDayBadge(
                                text = "+100%: ${CltCalculationEngine.formatMinutes(day.overtime100Minutes)}",
                                bg = pontoColors.overtime100Container,
                                fg = pontoColors.overtime100
                            )
                        }
                        if (day.nightReducedMinutes > 0) {
                            SmallDayBadge(
                                text = "Noturno: ${CltCalculationEngine.formatMinutes(day.nightReducedMinutes)}",
                                bg = pontoColors.nightShiftContainer,
                                fg = pontoColors.nightShift
                            )
                        }
                        if (day.totalDelayMinutes > 0) {
                            SmallDayBadge(
                                text = "Atraso: ${CltCalculationEngine.formatMinutes(day.totalDelayMinutes)}",
                                bg = MaterialTheme.colorScheme.errorContainer,
                                fg = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (overtimeMode == OvertimeMode.TIME_BANK && day.deficitMinutes > 0) {
                            SmallDayBadge(
                                text = "Débito: -${CltCalculationEngine.formatMinutes(day.deficitMinutes)}",
                                bg = MaterialTheme.colorScheme.errorContainer,
                                fg = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = CltCalculationEngine.formatMinutes(day.cltWorkedMinutes),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${day.records.size} batidas",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Recolher dia" else "Expandir dia",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    Text(
                        text = "Intervalo realizado: ${CltCalculationEngine.formatMinutes(day.breakTakenMinutes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    day.records.forEach { rec ->
                        PunchItemCard(
                            record = rec,
                            onEdit = { onEditPunch(rec.punch) },
                            onDelete = { onDeletePunch(rec.punch) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallDayBadge(text: String, bg: Color, fg: Color) {
    Surface(shape = RoundedCornerShape(8.dp), color = bg) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
