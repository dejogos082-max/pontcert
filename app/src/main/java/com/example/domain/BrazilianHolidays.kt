package com.example.domain

import java.util.Calendar
import java.util.Locale

data class LocalYmd(
    val year: Int,
    val month: Int, // 1..12
    val day: Int    // 1..31
) : Comparable<LocalYmd> {

    fun toDateKey(): String = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

    fun toDisplayBr(): String = String.format(Locale.US, "%02d/%02d/%04d", day, month, year)

    fun toShortBr(): String = String.format(Locale.US, "%02d/%02d", day, month)

    fun toCalendar(hour: Int = 0, minute: Int = 0): Calendar {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    fun dayOfWeek(): Int = toCalendar().get(Calendar.DAY_OF_WEEK)

    fun isSunday(): Boolean = dayOfWeek() == Calendar.SUNDAY

    fun isSaturday(): Boolean = dayOfWeek() == Calendar.SATURDAY

    fun dayOfWeekShortPt(): String = when (dayOfWeek()) {
        Calendar.SUNDAY -> "Dom"
        Calendar.MONDAY -> "Seg"
        Calendar.TUESDAY -> "Ter"
        Calendar.WEDNESDAY -> "Qua"
        Calendar.THURSDAY -> "Qui"
        Calendar.FRIDAY -> "Sex"
        Calendar.SATURDAY -> "Sáb"
        else -> ""
    }

    fun plusDays(days: Int): LocalYmd {
        val cal = toCalendar()
        cal.add(Calendar.DAY_OF_MONTH, days)
        return fromCalendar(cal)
    }

    override fun compareTo(other: LocalYmd): Int {
        return compareValuesBy(this, other, { it.year }, { it.month }, { it.day })
    }

    companion object {
        fun today(): LocalYmd = fromCalendar(Calendar.getInstance())

        fun fromEpochMillis(epochMillis: Long): LocalYmd {
            val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
            return fromCalendar(cal)
        }

        fun fromCalendar(cal: Calendar): LocalYmd = LocalYmd(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH)
        )

        fun parse(dateKey: String): LocalYmd? {
            val parts = dateKey.split("-")
            if (parts.size != 3) return null
            val y = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            val d = parts[2].toIntOrNull() ?: return null
            if (m !in 1..12 || d !in 1..31) return null
            return LocalYmd(y, m, d)
        }
    }
}

data class BrazilianHoliday(
    val date: LocalYmd,
    val name: String,
    val mandatoryNational: Boolean
)

/**
 * Automatic Brazilian National Holidays calendar for any year (including 2026, 2027, 2028+).
 * Includes Lei Federal nº 14.759/2023 (Dia Nacional de Zumbi e da Consciência Negra — 20 Nov)
 * and dynamically computes Easter-based dates via Meeus/Jones/Butcher algorithm.
 */
object BrazilianHolidays {

    private val cache = mutableMapOf<Int, Map<LocalYmd, BrazilianHoliday>>()

    fun getHoliday(date: LocalYmd): BrazilianHoliday? {
        return getHolidaysForYear(date.year)[date]
    }

    fun isNationalHoliday(date: LocalYmd): Boolean {
        return getHoliday(date)?.mandatoryNational == true
    }

    fun getHolidaysForYear(year: Int): Map<LocalYmd, BrazilianHoliday> {
        return cache.getOrPut(year) {
            val easter = computeEasterSunday(year)
            val goodFriday = easter.plusDays(-2)
            val carnivalMonday = easter.plusDays(-48)
            val carnivalTuesday = easter.plusDays(-47)
            val corpusChristi = easter.plusDays(60)

            val list = listOf(
                BrazilianHoliday(LocalYmd(year, 1, 1), "Confraternização Universal", true),
                BrazilianHoliday(carnivalMonday, "Carnaval (Ponto Facultativo)", false),
                BrazilianHoliday(carnivalTuesday, "Carnaval (Ponto Facultativo)", false),
                BrazilianHoliday(goodFriday, "Paixão de Cristo (Sexta-feira Santa)", true),
                BrazilianHoliday(LocalYmd(year, 4, 21), "Tiradentes", true),
                BrazilianHoliday(LocalYmd(year, 5, 1), "Dia do Trabalho", true),
                BrazilianHoliday(corpusChristi, "Corpus Christi (Ponto Facultativo)", false),
                BrazilianHoliday(LocalYmd(year, 9, 7), "Independência do Brasil", true),
                BrazilianHoliday(LocalYmd(year, 10, 12), "Nossa Senhora Aparecida", true),
                BrazilianHoliday(LocalYmd(year, 11, 2), "Finados", true),
                BrazilianHoliday(LocalYmd(year, 11, 15), "Proclamação da República", true),
                BrazilianHoliday(LocalYmd(year, 11, 20), "Dia Nacional de Zumbi e da Consciência Negra", true),
                BrazilianHoliday(LocalYmd(year, 12, 25), "Natal", true)
            )
            list.associateBy { it.date }
        }
    }

    /**
     * Meeus/Jones/Butcher Gregorian Easter algorithm.
     * Verified for 2026 (Apr 5 -> Good Friday Apr 3) and 2027 (Mar 28 -> Good Friday Mar 26).
     */
    private fun computeEasterSunday(year: Int): LocalYmd {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return LocalYmd(year, month, day)
    }
}
