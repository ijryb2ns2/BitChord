package com.music.bitchord.data.stats

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/**
 * A calendar month — `java.time.YearMonth` for the buckets.
 *
 * The Replay reads and writes this type directly, so it carries the same
 * `year`/`monthValue` shape and the same `parse`/`toString` (`yyyy-MM`).
 * Month arithmetic is plus/minus whole months.
 */
data class YearMonth(val year: Int, val monthValue: Int) : Comparable<YearMonth> {
    init {
        require(monthValue in 1..12) { "Month must be in 1..12: $monthValue" }
    }

    val month: kotlinx.datetime.Month
        get() = kotlinx.datetime.Month.entries[monthValue - 1]

    override fun compareTo(other: YearMonth): Int =
        compareValuesBy(this, other, { it.year }, { it.monthValue })

    override fun toString(): String {
        val m = if (monthValue < 10) "0$monthValue" else monthValue.toString()
        return "$year-$m"
    }

    /** First day of the month. */
    fun atDay(day: Int): LocalDate = LocalDate(year, monthValue, day)

    fun plusMonths(months: Int): YearMonth {
        val zeroBased = year * 12 + (monthValue - 1) + months
        val y = zeroBased.floorDiv(12)
        return YearMonth(y, zeroBased - y * 12 + 1)
    }

    fun withMonth(month: Int): YearMonth = YearMonth(year, month)

    fun atEndOfMonth(): LocalDate = LocalDate(year, monthValue, daysInMonth(year, monthValue))

    companion object {
        fun now(): YearMonth = todayLocalDate().toYearMonth()

        fun of(year: Int, month: Int): YearMonth = YearMonth(year, month)

        fun from(date: LocalDate): YearMonth = YearMonth(date.year, date.monthNumber)

        /** The bucket key shape — `2026-03` — parse or nothing. */
        fun parse(text: String): YearMonth {
            val parts = text.split('-')
            require(parts.size == 2 && parts[0].length == 4 && parts[1].length == 2) {
                "Not a year-month: $text"
            }
            val year = parts[0].toIntOrNull() ?: throw IllegalArgumentException("Not a year-month: $text")
            val month = parts[1].toIntOrNull() ?: throw IllegalArgumentException("Not a year-month: $text")
            require(month in 1..12) { "Month must be in 1..12: $month" }
            return YearMonth(year, month)
        }
    }
}

/** Today, in the system time zone — what a bucket key is cut from. */
fun todayLocalDate(): LocalDate =
    Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date

fun LocalDate.toYearMonth(): YearMonth = YearMonth(year, monthNumber)

/** The Monday starting the week this date falls in — `with(DayOfWeek.MONDAY)`. */
fun LocalDate.startOfWeek(): LocalDate =
    minus(dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)

/** Days in [month] of [year] — the ISO calendar, no locale in the way. */
private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    else -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
}
