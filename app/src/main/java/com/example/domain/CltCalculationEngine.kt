package com.example.domain

import com.example.data.OvertimeMode
import com.example.data.PunchRecord
import com.example.data.PunchType
import com.example.data.UserWorkSettings
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class BillingCyclePeriod(
    val startDate: LocalYmd,
    val endDate: LocalYmd,
    val resetDay: Int
) {
    fun contains(date: LocalYmd): Boolean = date >= startDate && date <= endDate

    fun displayRange(): String = "${startDate.toDisplayBr()} a ${endDate.toDisplayBr()}"

    fun shortRange(): String = "${startDate.toShortBr()} – ${endDate.toShortBr()}"
}

data class DailyCalculation(
    val date: LocalYmd,
    val records: List<PunchRecord>,
    val holiday: BrazilianHoliday?,
    val isSunday: Boolean,
    val isSaturday: Boolean,
    val clockWorkedMinutes: Int,
    val cltWorkedMinutes: Int,
    val breakTakenMinutes: Int,
    val expectedShiftMinutes: Int,
    val nightClockMinutes: Int,
    val nightReducedMinutes: Int,
    val overtime50Minutes: Int,
    val overtime100Minutes: Int,
    val deficitMinutes: Int,
    val lateMinutes: Int,
    val earlyExitMinutes: Int,
    val timeBankDeltaMinutes: Int,
    val hasOpenShift: Boolean
) {
    val isHolidayOrSunday: Boolean
        get() = isSunday || (holiday?.mandatoryNational == true)

    val totalDelayMinutes: Int
        get() = lateMinutes + earlyExitMinutes
}

data class CycleSummary(
    val period: BillingCyclePeriod,
    val overtimeMode: OvertimeMode,
    val days: List<DailyCalculation>,
    val totalDaysWorked: Int,
    val totalClockWorkedMinutes: Int,
    val totalCltWorkedMinutes: Int,
    val totalRegularMinutes: Int,
    val totalOvertime50Minutes: Int,
    val totalOvertime100Minutes: Int,
    val totalNightClockMinutes: Int,
    val totalNightReducedMinutes: Int,
    val totalDeficitMinutes: Int,
    val totalLateMinutes: Int,
    val totalEarlyExitMinutes: Int,
    val timeBankBalanceMinutes: Int
) {
    val totalDelayMinutes: Int
        get() = totalLateMinutes + totalEarlyExitMinutes
}

/**
 * Deterministic CLT 2027 Labor Calculation Engine (Brazil).
 *
 * Fixed statutory rules applied:
 * - Adicional Noturno Urbano (Art. 73 CLT): 22:00 to 05:00 (+20% pay)
 * - Hora Noturna Reduzida (Hora Ficta): 52m30s = 60m CLT (factor 60.0 / 52.5 = 8/7)
 * - Prorrogação Noturna (Súmula 60, II TST): work continuing past 05:00 after full night shift
 * - Horas Extras Dias Úteis / Sábado fora da jornada: +50%
 * - Horas Extras Domingos e Feriados Nacionais (incl. 20 Nov Lei 14.759/2023): +100%
 * - Tolerância de Atraso / Saída Antecipada (Art. 58 §1º CLT & Súmula 366 TST):
 *   até 5 minutos por batida e máximo 10 minutos diários (quando horário de turno ativo)
 * - Supports toggling between Horas Extras (OVERTIME_PAY) and Banco de Horas (TIME_BANK)
 */
object CltCalculationEngine {

    private const val NIGHT_REDUCTION_FACTOR = 60.0 / 52.5 // 52m30s -> 60m
    private const val CLT_MAX_PUNCH_TOLERANCE_MIN = 5
    private const val CLT_MAX_DAILY_TOLERANCE_MIN = 10

    /**
     * Computes the monthly cycle period using [resetDay] (default 10) and [cycleOffset]
     * (0 = current cycle, -1 = previous cycle, +1 = next cycle).
     */
    fun getCyclePeriod(
        referenceDate: LocalYmd = LocalYmd.today(),
        resetDay: Int = 10,
        cycleOffset: Int = 0
    ): BillingCyclePeriod {
        val safeReset = resetDay.coerceIn(1, 28)

        val baseStartCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, referenceDate.year)
            set(Calendar.MONTH, referenceDate.month - 1)
            set(Calendar.DAY_OF_MONTH, safeReset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (referenceDate.day < safeReset) {
            baseStartCal.add(Calendar.MONTH, -1)
        }
        if (cycleOffset != 0) {
            baseStartCal.add(Calendar.MONTH, cycleOffset)
        }

        val start = LocalYmd.fromCalendar(baseStartCal)
        val endCal = (baseStartCal.clone() as Calendar).apply {
            add(Calendar.MONTH, 1)
            add(Calendar.DAY_OF_MONTH, -1)
        }
        val end = LocalYmd.fromCalendar(endCal)

        return BillingCyclePeriod(startDate = start, endDate = end, resetDay = safeReset)
    }

    fun suggestNextPunchType(todayRecords: List<PunchRecord>): PunchType {
        val sorted = todayRecords.sortedBy { it.punch.epochMillis }
        if (sorted.isEmpty()) return PunchType.CLOCK_IN
        return when (sorted.last().punch.parsedPunchType()) {
            PunchType.CLOCK_IN -> {
                val hasBreakStart = sorted.any { it.punch.parsedPunchType() == PunchType.BREAK_START }
                if (!hasBreakStart) PunchType.BREAK_START else PunchType.CLOCK_OUT
            }
            PunchType.BREAK_START -> PunchType.BREAK_END
            PunchType.BREAK_END -> PunchType.CLOCK_OUT
            PunchType.CLOCK_OUT -> PunchType.CLOCK_IN
        }
    }

    fun calculateDay(
        date: LocalYmd,
        dayRecords: List<PunchRecord>,
        settings: UserWorkSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): DailyCalculation {
        val sorted = dayRecords.sortedBy { it.punch.epochMillis }
        val today = LocalYmd.today()
        val holiday = BrazilianHolidays.getHoliday(date)
        val isSunday = date.isSunday()
        val isSaturday = date.isSaturday()
        val isNationalHoliday = holiday?.mandatoryNational == true

        // Build worked intervals and break intervals from unlimited punch pairs
        val workIntervals = mutableListOf<Pair<Long, Long>>()
        var breakTakenMinutes = 0
        var openStartMillis: Long? = null
        var lastCloseMillis: Long? = null

        for (rec in sorted) {
            val type = rec.punch.parsedPunchType()
            val ts = rec.punch.epochMillis
            if (type.opensWorkInterval) {
                if (openStartMillis == null) {
                    if (lastCloseMillis != null && ts > lastCloseMillis) {
                        breakTakenMinutes += ((ts - lastCloseMillis) / 60_000L).toInt()
                    }
                    openStartMillis = ts
                }
            } else {
                if (openStartMillis != null && ts >= openStartMillis) {
                    workIntervals.add(openStartMillis to ts)
                    lastCloseMillis = ts
                    openStartMillis = null
                }
            }
        }

        // If today has an open shift, compute live elapsed time up to nowMillis
        val hasOpenShift = openStartMillis != null
        if (openStartMillis != null && date == today && nowMillis > openStartMillis) {
            workIntervals.add(openStartMillis to nowMillis)
        }

        var clockWorkedMinutes = 0
        var nightClockMinutes = 0

        for ((startMs, endMs) in workIntervals) {
            val totalMins = ((endMs - startMs) / 60_000L).toInt().coerceAtLeast(0)
            clockWorkedMinutes += totalMins
            nightClockMinutes += computeNightMinutesForInterval(startMs, endMs)
        }

        val nightReducedMinutes = (nightClockMinutes * NIGHT_REDUCTION_FACTOR).roundToInt()
        val nightFictaGain = (nightReducedMinutes - nightClockMinutes).coerceAtLeast(0)
        val cltWorkedMinutes = clockWorkedMinutes + nightFictaGain

        // Expected contractual shift: weekdays (Mon-Fri) unless national holiday
        val isStandardWorkday = !isSunday && !isSaturday && !isNationalHoliday
        val expectedShift = if (isStandardWorkday) settings.dailyShiftMinutes else 0

        var overtime50 = 0
        var overtime100 = 0
        var deficit = 0

        when {
            isSunday || isNationalHoliday -> {
                overtime100 = cltWorkedMinutes
            }
            isSaturday -> {
                overtime50 = cltWorkedMinutes
            }
            else -> {
                val diff = cltWorkedMinutes - expectedShift
                if (diff > 0) {
                    overtime50 = diff
                } else if (diff < 0 && sorted.isNotEmpty() && !hasOpenShift && date < today) {
                    deficit = abs(diff)
                }
            }
        }

        // Optional shift start/end CLT Art. 58 §1º delay calculation (5 min/punch, 10 min/day)
        val (lateMinutes, earlyExitMinutes) = calculateCltDelays(
            isStandardWorkday = isStandardWorkday,
            sortedRecords = sorted,
            settings = settings
        )

        val timeBankDelta = (overtime50 + overtime100) - deficit

        return DailyCalculation(
            date = date,
            records = sorted,
            holiday = holiday,
            isSunday = isSunday,
            isSaturday = isSaturday,
            clockWorkedMinutes = clockWorkedMinutes,
            cltWorkedMinutes = cltWorkedMinutes,
            breakTakenMinutes = breakTakenMinutes,
            expectedShiftMinutes = expectedShift,
            nightClockMinutes = nightClockMinutes,
            nightReducedMinutes = nightReducedMinutes,
            overtime50Minutes = overtime50,
            overtime100Minutes = overtime100,
            deficitMinutes = deficit,
            lateMinutes = lateMinutes,
            earlyExitMinutes = earlyExitMinutes,
            timeBankDeltaMinutes = timeBankDelta,
            hasOpenShift = hasOpenShift
        )
    }

    /**
     * Evaluates arrival delay and early departure under CLT Art. 58 §1º & Súmula 366 TST:
     * - Tolerance: up to 5 minutes per punch, max 10 minutes total per day.
     * - Only active when [UserWorkSettings.scheduledShiftEnabled] is enabled and on standard workdays.
     */
    private fun calculateCltDelays(
        isStandardWorkday: Boolean,
        sortedRecords: List<PunchRecord>,
        settings: UserWorkSettings
    ): Pair<Int, Int> {
        if (!settings.scheduledShiftEnabled || !isStandardWorkday || sortedRecords.isEmpty()) {
            return 0 to 0
        }

        val firstEntry = sortedRecords.firstOrNull {
            it.punch.parsedPunchType() == PunchType.CLOCK_IN
        } ?: sortedRecords.first()

        val lastClockOut = sortedRecords.lastOrNull {
            it.punch.parsedPunchType() == PunchType.CLOCK_OUT
        }

        val startScheduled = settings.scheduledStartMinute.coerceIn(0, 1439)
        val endScheduled = settings.scheduledEndMinute.coerceIn(0, 1439)
        val entryMin = minuteOfDay(firstEntry.punch.epochMillis)
        val exitMin = lastClockOut?.let { minuteOfDay(it.punch.epochMillis) }

        val rawLate: Int
        val rawEarlyExit: Int

        if (endScheduled > startScheduled) {
            // Standard daytime shift (e.g. 08:00 - 17:00)
            rawLate = (entryMin - startScheduled).coerceAtLeast(0)
            rawEarlyExit = if (exitMin != null) {
                (endScheduled - exitMin).coerceAtLeast(0)
            } else {
                0
            }
        } else {
            // Overnight shift crossing midnight (e.g. 22:00 - 06:00)
            val adjEnd = endScheduled + 1440
            val adjEntry = if (entryMin < 720) entryMin + 1440 else entryMin
            rawLate = (adjEntry - startScheduled).coerceAtLeast(0)
            rawEarlyExit = if (exitMin != null) {
                val adjExit = if (exitMin < startScheduled) exitMin + 1440 else exitMin
                (adjEnd - adjExit).coerceAtLeast(0)
            } else {
                0
            }
        }

        val withinCltTolerance =
            rawLate <= CLT_MAX_PUNCH_TOLERANCE_MIN &&
                rawEarlyExit <= CLT_MAX_PUNCH_TOLERANCE_MIN &&
                (rawLate + rawEarlyExit) <= CLT_MAX_DAILY_TOLERANCE_MIN

        return if (withinCltTolerance) {
            0 to 0
        } else {
            rawLate to rawEarlyExit
        }
    }

    private fun minuteOfDay(epochMillis: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    private fun computeNightMinutesForInterval(startMillis: Long, endMillis: Long): Int {
        if (endMillis <= startMillis) return 0
        val cal = Calendar.getInstance()
        val totalMinutes = ((endMillis - startMillis) / 60_000L).toInt().coerceAtMost(24 * 60)
        var coreNightMinutes = 0
        var workedThroughFiveAm = false
        var extensionAfterFiveAm = 0

        for (offset in 0 until totalMinutes) {
            cal.timeInMillis = startMillis + (offset * 60_000L)
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val isNightHour = hour >= 22 || hour < 5
            if (isNightHour) {
                coreNightMinutes++
                if (hour == 4) {
                    workedThroughFiveAm = true
                }
            } else if (workedThroughFiveAm && coreNightMinutes >= 180 && hour in 5..9) {
                extensionAfterFiveAm++
            }
        }
        return coreNightMinutes + extensionAfterFiveAm
    }

    fun calculateCycleSummary(
        allRecords: List<PunchRecord>,
        settings: UserWorkSettings,
        cycleOffset: Int = 0,
        referenceDate: LocalYmd = LocalYmd.today(),
        nowMillis: Long = System.currentTimeMillis()
    ): CycleSummary {
        val period = getCyclePeriod(referenceDate, settings.cycleResetDay, cycleOffset)
        val cycleRecords = allRecords.filter { rec ->
            val d = LocalYmd.parse(rec.punch.dateKey) ?: LocalYmd.fromEpochMillis(rec.punch.epochMillis)
            period.contains(d)
        }

        val grouped = cycleRecords.groupBy { rec ->
            LocalYmd.parse(rec.punch.dateKey) ?: LocalYmd.fromEpochMillis(rec.punch.epochMillis)
        }

        val dailyCalcs = grouped.entries
            .sortedByDescending { it.key }
            .map { (date, recs) ->
                calculateDay(date, recs, settings, nowMillis)
            }

        val totalClock = dailyCalcs.sumOf { it.clockWorkedMinutes }
        val totalClt = dailyCalcs.sumOf { it.cltWorkedMinutes }
        val totalExtra50 = dailyCalcs.sumOf { it.overtime50Minutes }
        val totalExtra100 = dailyCalcs.sumOf { it.overtime100Minutes }
        val totalNightClock = dailyCalcs.sumOf { it.nightClockMinutes }
        val totalNightReduced = dailyCalcs.sumOf { it.nightReducedMinutes }
        val totalDeficit = dailyCalcs.sumOf { it.deficitMinutes }
        val totalLate = dailyCalcs.sumOf { it.lateMinutes }
        val totalEarlyExit = dailyCalcs.sumOf { it.earlyExitMinutes }
        val totalRegular = (totalClt - totalExtra50 - totalExtra100).coerceAtLeast(0)
        val bankBalance = dailyCalcs.sumOf { it.timeBankDeltaMinutes }

        return CycleSummary(
            period = period,
            overtimeMode = settings.parsedOvertimeMode(),
            days = dailyCalcs,
            totalDaysWorked = dailyCalcs.size,
            totalClockWorkedMinutes = totalClock,
            totalCltWorkedMinutes = totalClt,
            totalRegularMinutes = totalRegular,
            totalOvertime50Minutes = totalExtra50,
            totalOvertime100Minutes = totalExtra100,
            totalNightClockMinutes = totalNightClock,
            totalNightReducedMinutes = totalNightReduced,
            totalDeficitMinutes = totalDeficit,
            totalLateMinutes = totalLate,
            totalEarlyExitMinutes = totalEarlyExit,
            timeBankBalanceMinutes = bankBalance
        )
    }

    fun formatMinutes(minutes: Int, signed: Boolean = false): String {
        val sign = when {
            !signed -> if (minutes < 0) "-" else ""
            minutes > 0 -> "+"
            minutes < 0 -> "-"
            else -> ""
        }
        val absMin = abs(minutes)
        val h = absMin / 60
        val m = absMin % 60
        return String.format(Locale.US, "%s%02dh%02d", sign, h, m)
    }

    fun formatTimeOfDay(epochMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val safe = minuteOfDay.coerceIn(0, 1439)
        return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
    }
}
