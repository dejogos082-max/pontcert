package com.example

import com.example.data.OvertimeMode
import com.example.data.PunchRecord
import com.example.data.PunchType
import com.example.data.TimePunch
import com.example.data.UserWorkSettings
import com.example.domain.BrazilianHolidays
import com.example.domain.CltCalculationEngine
import com.example.domain.LocalYmd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CltCalculationEngineTest {

    private fun punch(date: LocalYmd, hour: Int, minute: Int, type: PunchType): PunchRecord {
        return PunchRecord(
            punch = TimePunch(
                id = "${date.toDateKey()}_${hour}_${minute}_${type.name}",
                epochMillis = date.toCalendar(hour, minute).timeInMillis,
                dateKey = date.toDateKey(),
                punchType = type.name,
                addressLabel = "Escritório"
            )
        )
    }

    @Test
    fun testBrazilianHolidays2027() {
        assertTrue(BrazilianHolidays.isNationalHoliday(LocalYmd(2027, 3, 26)))
        assertTrue(BrazilianHolidays.isNationalHoliday(LocalYmd(2027, 11, 20)))
        assertTrue(BrazilianHolidays.isNationalHoliday(LocalYmd(2027, 4, 21)))
    }

    @Test
    fun testCyclePeriodResetDay10() {
        val beforeReset = CltCalculationEngine.getCyclePeriod(LocalYmd(2027, 5, 9), resetDay = 10)
        assertEquals(LocalYmd(2027, 4, 10), beforeReset.startDate)
        assertEquals(LocalYmd(2027, 5, 9), beforeReset.endDate)

        val onReset = CltCalculationEngine.getCyclePeriod(LocalYmd(2027, 5, 10), resetDay = 10)
        assertEquals(LocalYmd(2027, 5, 10), onReset.startDate)
        assertEquals(LocalYmd(2027, 6, 9), onReset.endDate)
    }

    @Test
    fun testNightShiftReducedHour52m30s() {
        val date = LocalYmd(2027, 6, 15) // Tuesday
        val nextDay = date.plusDays(1)
        val records = listOf(
            PunchRecord(
                TimePunch(
                    id = "n1",
                    epochMillis = date.toCalendar(22, 0).timeInMillis,
                    dateKey = date.toDateKey(),
                    punchType = PunchType.CLOCK_IN.name
                )
            ),
            PunchRecord(
                TimePunch(
                    id = "n2",
                    epochMillis = nextDay.toCalendar(5, 0).timeInMillis,
                    dateKey = date.toDateKey(),
                    punchType = PunchType.CLOCK_OUT.name
                )
            )
        )
        val settings = UserWorkSettings(dailyShiftMinutes = 480, mealBreakMinutes = 60)
        val calc = CltCalculationEngine.calculateDay(date, records, settings)

        assertEquals(420, calc.clockWorkedMinutes)
        assertEquals(420, calc.nightClockMinutes)
        assertEquals(480, calc.nightReducedMinutes)
        assertEquals(480, calc.cltWorkedMinutes)
        assertEquals(0, calc.overtime50Minutes)
    }

    @Test
    fun testHoliday100AndMultipleDailyPunches() {
        val holiday = LocalYmd(2027, 4, 21)
        val records = listOf(
            punch(holiday, 8, 0, PunchType.CLOCK_IN),
            punch(holiday, 12, 0, PunchType.BREAK_START),
            punch(holiday, 13, 0, PunchType.BREAK_END),
            punch(holiday, 17, 0, PunchType.CLOCK_OUT)
        )
        val settings = UserWorkSettings(
            dailyShiftMinutes = 480,
            mealBreakMinutes = 60,
            overtimeMode = OvertimeMode.TIME_BANK.name
        )
        val calc = CltCalculationEngine.calculateDay(holiday, records, settings)

        assertEquals(480, calc.cltWorkedMinutes)
        assertEquals(60, calc.breakTakenMinutes)
        assertEquals(0, calc.overtime50Minutes)
        assertEquals(480, calc.overtime100Minutes)
        assertEquals(480, calc.timeBankDeltaMinutes)
    }

    @Test
    fun testCltDelayTolerance5PerPunch10Daily() {
        val workday = LocalYmd(2027, 6, 16) // Wednesday
        val settings = UserWorkSettings(
            scheduledShiftEnabled = true,
            scheduledStartMinute = 8 * 60, // 08:00
            scheduledEndMinute = 17 * 60   // 17:00
        )

        // 5 min late + 5 min early exit = 10 min total -> within CLT Art. 58 §1º tolerance => 0 delay
        val withinTolerance = listOf(
            punch(workday, 8, 5, PunchType.CLOCK_IN),
            punch(workday, 16, 55, PunchType.CLOCK_OUT)
        )
        val calcOk = CltCalculationEngine.calculateDay(workday, withinTolerance, settings)
        assertEquals(0, calcOk.lateMinutes)
        assertEquals(0, calcOk.earlyExitMinutes)
        assertEquals(0, calcOk.totalDelayMinutes)

        // 6 min late -> exceeds 5 min per punch => full 6 min counted
        val exceedPunch = listOf(
            punch(workday, 8, 6, PunchType.CLOCK_IN),
            punch(workday, 17, 0, PunchType.CLOCK_OUT)
        )
        val calcLate = CltCalculationEngine.calculateDay(workday, exceedPunch, settings)
        assertEquals(6, calcLate.lateMinutes)
        assertEquals(0, calcLate.earlyExitMinutes)
        assertEquals(6, calcLate.totalDelayMinutes)

        // 5 min late + 6 min early exit = 11 min -> exceeds both limits => 11 min counted
        val exceedDaily = listOf(
            punch(workday, 8, 5, PunchType.CLOCK_IN),
            punch(workday, 16, 54, PunchType.CLOCK_OUT)
        )
        val calcBoth = CltCalculationEngine.calculateDay(workday, exceedDaily, settings)
        assertEquals(5, calcBoth.lateMinutes)
        assertEquals(6, calcBoth.earlyExitMinutes)
        assertEquals(11, calcBoth.totalDelayMinutes)

        // Disabled shift schedule -> always 0 delay
        val calcDisabled = CltCalculationEngine.calculateDay(
            workday,
            exceedDaily,
            settings.copy(scheduledShiftEnabled = false)
        )
        assertEquals(0, calcDisabled.totalDelayMinutes)
    }
}
