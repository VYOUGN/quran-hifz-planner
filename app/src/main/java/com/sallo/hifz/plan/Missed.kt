package com.sallo.hifz.plan

import java.time.LocalDate

/** Lessons whose date passed without being memorized, and putting them back into the plan. */
object Missed {
    /**
     * First row after the last row whose new lesson is done, when that row is dated before
     * [today]. Rows after the last done lesson are never done themselves, so moving them is safe.
     */
    fun firstMissed(dates: List<LocalDate>, newDone: List<Boolean>, today: LocalDate): Int? {
        val first = newDone.indexOfLast { it } + 1
        return first.takeIf { it < dates.size && dates[it] < today }
    }

    fun count(dates: List<LocalDate>, newDone: List<Boolean>, today: LocalDate): Int {
        val first = firstMissed(dates, newDone, today) ?: return 0
        var n = 0
        var i = first
        while (i < dates.size && dates[i] < today) {
            n++
            i++
        }
        return n
    }

    /** «كمّلها من جديد»: the rows from [first] start exactly on [start], and the rest follow on study days. */
    fun shift(dates: List<LocalDate>, first: Int, start: LocalDate, calendar: StudyCalendar): List<LocalDate> =
        dates.take(first) + calendar.datesFrom(start, dates.size - first)

    /**
     * Where the plan moves when a vacation from [from] is added or removed: the first row still to do
     * (after the last done one) dated on or after [from], and its new date. [calendar] already has the
     * plan's vacations as they will be. Adding one moves that row out of it (or to today when its day
     * has passed); removing one ([pullBack]) brings it back to [from], or today. Null when nothing moves.
     */
    fun afterVacation(
        dates: List<LocalDate>,
        mainDone: List<Boolean>,
        from: LocalDate,
        today: LocalDate,
        calendar: StudyCalendar,
        pullBack: Boolean,
    ): Pair<Int, LocalDate>? {
        val afterDone = mainDone.indexOfLast { it } + 1
        val first = (afterDone until dates.size).firstOrNull { dates[it] >= from } ?: return null
        val start = calendar.firstOnOrAfter(maxOf(if (pullBack) from else dates[first], today))
        return (first to start).takeIf { shift(dates, first, start, calendar) != dates }
    }

    /** Dates after postponing row [from] to [newDate]; later rows follow on study days. */
    fun postpone(dates: List<LocalDate>, from: Int, newDate: LocalDate, calendar: StudyCalendar): List<LocalDate> =
        dates.take(from) + calendar.datesFrom(newDate, dates.size - from)
}
