package com.example.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.OvertimeMode
import com.example.data.UserWorkSettings
import com.example.domain.CltCalculationEngine
import com.example.domain.CycleSummary
import com.example.domain.LocalYmd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

object PdfReportGenerator {

    private const val PAGE_WIDTH = 595  // A4 at 72 dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f

    suspend fun generateToShareableUri(
        context: Context,
        summary: CycleSummary,
        settings: UserWorkSettings
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val fileName = buildFileName(summary)
            val file = File(reportsDir, fileName)
            FileOutputStream(file).use { out ->
                writePdfDocument(out, summary, settings)
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            Result.success(uri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun generateToDocumentUri(
        context: Context,
        targetUri: Uri,
        summary: CycleSummary,
        settings: UserWorkSettings
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                writePdfDocument(out, summary, settings)
            } ?: return@withContext Result.failure(IllegalStateException("Não foi possível abrir o arquivo de destino."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun buildFileName(summary: CycleSummary): String {
        val start = summary.period.startDate.toDateKey()
        val end = summary.period.endDate.toDateKey()
        return "PontoCert_Espelho_${start}_a_${end}.pdf"
    }

    private fun writePdfDocument(
        outputStream: OutputStream,
        summary: CycleSummary,
        settings: UserWorkSettings
    ) {
        val doc = PdfDocument()
        val petroleumColor = Color.rgb(15, 76, 92)
        val emeraldColor = Color.rgb(5, 150, 105)
        val surfaceTint = Color.rgb(240, 247, 248)
        val borderColor = Color.rgb(203, 217, 222)
        val textDark = Color.rgb(15, 29, 34)
        val textMuted = Color.rgb(80, 100, 108)
        val delayRed = Color.rgb(185, 28, 28)

        val headerBgPaint = Paint().apply { color = petroleumColor }
        val accentPaint = Paint().apply { color = emeraldColor }
        val cardBgPaint = Paint().apply { color = surfaceTint }
        val borderPaint = Paint().apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.rgb(210, 242, 238)
            textSize = 9.5f
            isAntiAlias = true
        }
        val sectionPaint = Paint().apply {
            color = petroleumColor
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = textDark
            textSize = 9f
            isAntiAlias = true
        }
        val bodyBoldPaint = Paint().apply {
            color = textDark
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val monoPaint = Paint().apply {
            color = textDark
            textSize = 8.5f
            typeface = Typeface.MONOSPACE
            isAntiAlias = true
        }
        val delayPaint = Paint().apply {
            color = delayRed
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val mutedPaint = Paint().apply {
            color = textMuted
            textSize = 8f
            isAntiAlias = true
        }

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas
        var y = MARGIN

        fun drawHeader(c: Canvas) {
            c.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 76f, headerBgPaint)
            c.drawRect(0f, 72f, PAGE_WIDTH.toFloat(), 76f, accentPaint)
            c.drawText("PontoCert • Espelho de Ponto Eletrônico", MARGIN, 34f, titlePaint)
            c.drawText(
                "Período do Ciclo (Dia ${summary.period.resetDay}): ${summary.period.displayRange()}",
                MARGIN,
                52f,
                subtitlePaint
            )
            c.drawText(
                "Emitido em ${LocalYmd.today().toDisplayBr()} • Legislação CLT Brasil 2027 • Processamento Local",
                MARGIN,
                65f,
                subtitlePaint
            )
        }

        drawHeader(canvas)
        y = 94f

        // Employee & Shift Info Card
        val infoRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 68f)
        canvas.drawRoundRect(infoRect, 6f, 6f, cardBgPaint)
        canvas.drawRoundRect(infoRect, 6f, 6f, borderPaint)

        val empName = settings.employeeName?.takeIf { it.isNotBlank() } ?: "Colaborador PontoCert"
        canvas.drawText("Colaborador: $empName", MARGIN + 12f, y + 18f, bodyBoldPaint)
        val scheduleLabel = if (settings.scheduledShiftEnabled) {
            val s = CltCalculationEngine.formatMinuteOfDay(settings.scheduledStartMinute)
            val e = CltCalculationEngine.formatMinuteOfDay(settings.scheduledEndMinute)
            "Turno Fixo: $s às $e (Tolerância CLT 5/10 min)"
        } else {
            "Turno Fixo: Não definido (jornada flexível)"
        }
        canvas.drawText(scheduleLabel, MARGIN + 12f, y + 34f, mutedPaint)
        canvas.drawText(
            "Jornada: ${CltCalculationEngine.formatMinutes(settings.dailyShiftMinutes)}/dia  •  Intervalo: ${CltCalculationEngine.formatMinutes(settings.mealBreakMinutes)}",
            MARGIN + 12f,
            y + 51f,
            bodyPaint
        )
        canvas.drawText(
            "Regime: ${summary.overtimeMode.labelPt}",
            MARGIN + 315f,
            y + 18f,
            bodyBoldPaint
        )
        canvas.drawText(
            "Hora Noturna: 22h–05h (52m30s / +20%)",
            MARGIN + 315f,
            y + 34f,
            mutedPaint
        )
        canvas.drawText(
            "Extras: 50% úteis/sáb • 100% dom/feriados",
            MARGIN + 315f,
            y + 51f,
            mutedPaint
        )
        y += 84f

        // KPI Summary Grid (2 rows x 3 cols)
        canvas.drawText("RESUMO CONSOLIDADO DO PERÍODO", MARGIN, y, sectionPaint)
        y += 10f

        val sixthKpi = if (settings.scheduledShiftEnabled || summary.totalDelayMinutes > 0) {
            "Atrasos / Saída Ant. (CLT)" to CltCalculationEngine.formatMinutes(summary.totalDelayMinutes)
        } else {
            "Dias Registrados" to "${summary.totalDaysWorked} dias"
        }

        val kpis = listOf(
            "Horas Trabalhadas (CLT)" to CltCalculationEngine.formatMinutes(summary.totalCltWorkedMinutes),
            "Horas Extras 50%" to CltCalculationEngine.formatMinutes(summary.totalOvertime50Minutes),
            "Extras 100% (Dom/Fer)" to CltCalculationEngine.formatMinutes(summary.totalOvertime100Minutes),
            "Adicional Noturno (52m30)" to CltCalculationEngine.formatMinutes(summary.totalNightReducedMinutes),
            if (summary.overtimeMode == OvertimeMode.TIME_BANK) {
                "Saldo Banco de Horas" to CltCalculationEngine.formatMinutes(summary.timeBankBalanceMinutes, signed = true)
            } else {
                "Horas Normais" to CltCalculationEngine.formatMinutes(summary.totalRegularMinutes)
            },
            sixthKpi
        )

        val cardW = (PAGE_WIDTH - MARGIN * 2 - 16f) / 3f
        val cardH = 42f
        kpis.forEachIndexed { idx, (label, value) ->
            val col = idx % 3
            val row = idx / 3
            val left = MARGIN + col * (cardW + 8f)
            val top = y + row * (cardH + 8f)
            val r = RectF(left, top, left + cardW, top + cardH)
            canvas.drawRoundRect(r, 5f, 5f, cardBgPaint)
            canvas.drawRoundRect(r, 5f, 5f, borderPaint)
            canvas.drawText(label, left + 8f, top + 15f, mutedPaint)
            canvas.drawText(value, left + 8f, top + 32f, sectionPaint)
        }
        y += (cardH + 8f) * 2 + 16f

        // Table Header
        fun drawTableHeader(c: Canvas, startY: Float): Float {
            c.drawRect(MARGIN, startY, PAGE_WIDTH - MARGIN, startY + 20f, headerBgPaint)
            val thPaint = Paint(bodyBoldPaint).apply { color = Color.WHITE; textSize = 8.5f }
            c.drawText("DATA", MARGIN + 6f, startY + 13f, thPaint)
            c.drawText("MARCAÇÕES DO DIA", MARGIN + 78f, startY + 13f, thPaint)
            c.drawText("TRAB.", MARGIN + 295f, startY + 13f, thPaint)
            c.drawText("EX 50%", MARGIN + 345f, startY + 13f, thPaint)
            c.drawText("EX 100%", MARGIN + 395f, startY + 13f, thPaint)
            c.drawText("NOTURNA", MARGIN + 450f, startY + 13f, thPaint)
            return startY + 24f
        }

        canvas.drawText("DETALHAMENTO DIÁRIO DE REGISTROS", MARGIN, y, sectionPaint)
        y += 8f
        y = drawTableHeader(canvas, y)

        val sortedDays = summary.days.sortedBy { it.date }
        if (sortedDays.isEmpty()) {
            canvas.drawText("Nenhum registro de ponto lançado neste período.", MARGIN + 6f, y + 14f, mutedPaint)
            y += 28f
        } else {
            for (day in sortedDays) {
                val punchesText = day.records.joinToString(" • ") {
                    "${CltCalculationEngine.formatTimeOfDay(it.punch.epochMillis)} (${it.punch.parsedPunchType().shortLabel})"
                }
                val locationLine = day.records.firstOrNull()?.punch?.addressLabel.orEmpty()
                val hasMetaLine = locationLine.isNotBlank() || day.holiday != null || day.totalDelayMinutes > 0
                val rowHeight = if (hasMetaLine) 34f else 22f

                if (y + rowHeight > PAGE_HEIGHT - 70f) {
                    doc.finishPage(page)
                    pageNumber++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                    canvas = page.canvas
                    y = MARGIN
                    y = drawTableHeader(canvas, y)
                }

                canvas.drawText(
                    "${day.date.toShortBr()} ${day.date.dayOfWeekShortPt()}",
                    MARGIN + 6f,
                    y + 12f,
                    bodyBoldPaint
                )
                canvas.drawText(punchesText.take(44), MARGIN + 78f, y + 12f, monoPaint)
                canvas.drawText(CltCalculationEngine.formatMinutes(day.cltWorkedMinutes), MARGIN + 295f, y + 12f, monoPaint)
                canvas.drawText(CltCalculationEngine.formatMinutes(day.overtime50Minutes), MARGIN + 345f, y + 12f, monoPaint)
                canvas.drawText(CltCalculationEngine.formatMinutes(day.overtime100Minutes), MARGIN + 395f, y + 12f, monoPaint)
                canvas.drawText(CltCalculationEngine.formatMinutes(day.nightReducedMinutes), MARGIN + 450f, y + 12f, monoPaint)

                if (hasMetaLine) {
                    val metaParts = buildList {
                        if (day.totalDelayMinutes > 0) {
                            add("Atraso/Saída ant.: ${CltCalculationEngine.formatMinutes(day.totalDelayMinutes)}")
                        }
                        if (day.holiday != null) add("Feriado: ${day.holiday.name}")
                        if (locationLine.isNotBlank()) add("Local: ${locationLine.take(64)}")
                    }
                    canvas.drawText(
                        metaParts.joinToString("  •  "),
                        MARGIN + 6f,
                        y + 25f,
                        if (day.totalDelayMinutes > 0) delayPaint else mutedPaint
                    )
                }

                canvas.drawLine(MARGIN, y + rowHeight - 2f, PAGE_WIDTH - MARGIN, y + rowHeight - 2f, borderPaint)
                y += rowHeight
            }
        }

        // Signature Footer
        if (y + 68f > PAGE_HEIGHT - MARGIN) {
            doc.finishPage(page)
            pageNumber++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            canvas = page.canvas
            y = MARGIN + 24f
        } else {
            y += 28f
        }

        canvas.drawLine(MARGIN, y + 24f, MARGIN + 220f, y + 24f, borderPaint)
        canvas.drawText("Assinatura do Colaborador ($empName)", MARGIN, y + 36f, mutedPaint)

        canvas.drawLine(PAGE_WIDTH - MARGIN - 200f, y + 24f, PAGE_WIDTH - MARGIN, y + 24f, borderPaint)
        canvas.drawText("Conferência / Carimbo", PAGE_WIDTH - MARGIN - 200f, y + 36f, mutedPaint)

        doc.finishPage(page)
        doc.writeTo(outputStream)
        doc.close()
    }
}
