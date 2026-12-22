package com.sallo.hifz.data

import com.sallo.hifz.quran.Ranges
import java.time.LocalDate

/**
 * A day of the plan with nothing on it to recite: its lesson and reviews were moved to another day or
 * deleted. It stays in the table, and once it comes it reads «لم يُسمَّع الدرس في هذا اليوم».
 */
fun SessionEntity.isEmptyDay(plan: PlanEntity): Boolean {
    val content = (plan.includeNew && hasLesson) || Ranges.decode(minorRanges).isNotEmpty() || !minorText.isNullOrBlank() ||
        majorParts.isNotEmpty() || !majorText.isNullOrBlank()
    if (content) return false
    if (!has(Item.MAJOR)) return true
    // A review the user writes, on a day of its own between the lessons' days, is only waiting to be written.
    val s = plan.toSettings()
    val waiting = s.hasSeparateSchedules && s.includeMajor && !s.hasAutoMajor
    return !waiting || s.calendar.firstOnOrAfter(localDate) == localDate
}

/** [rows] with an empty day on each of [dates] that no session is left on, renumbered. */
internal fun withEmptyDays(planId: Long, rows: List<SessionEntity>, dates: Collection<Long>): List<SessionEntity> {
    val missing = dates.toSet() - rows.mapTo(HashSet()) { it.date }
    if (missing.isEmpty()) return rows
    val empty = missing.map { SessionEntity(planId = planId, idx = 0, date = it, lessonStart = -1, lessonEnd = -1, minorRanges = "", tracks = 0) }
    // Stable: an empty day goes after the rows of an earlier day and before those of a later one.
    return renumbered(rows + empty, rows)
}

/**
 * [rows] with the plan's days before [today] that vanished from the table put back, empty. Up to 3.7 a
 * day went away when its lesson was moved or deleted. A day counts as vanished when the sessions
 * just before it followed the plan's days one by one; otherwise the plan had other days back then
 * (they were changed since), and it was never one of them.
 */
fun withVanishedDays(plan: PlanEntity, rows: List<SessionEntity>, today: LocalDate): List<SessionEntity> {
    val s = plan.toSettings()
    if (!s.hasDates) return rows
    val calendar = s.calendar
    val taken = rows.mapTo(HashSet()) { it.localDate }
    // The days of the plan itself: a review on a day of its own, or a session added between them, is not one.
    val days = rows.filter { it.hasMain(plan) || it.isEmptyDay(plan) }.map { it.localDate }.distinct().sorted()
    val vanished = ArrayList<Long>()
    var follows = false
    for ((from, to) in days.zipWithNext()) {
        if (from >= today) break
        val between = ArrayList<LocalDate>()
        var d = calendar.next(from)
        while (d < to && d < today) {
            if (d !in taken) between += d
            d = calendar.next(d)
        }
        if (follows) between.mapTo(vanished) { it.toEpochDay() }
        follows = d == to && (follows || between.isEmpty())
    }
    return withEmptyDays(plan.id, rows, vanished)
}

/** [rows] without the empty days a vacation now takes, renumbered; one with a note on it stays. */
internal fun withoutVacationDays(plan: PlanEntity, rows: List<SessionEntity>): List<SessionEntity> {
    val calendar = plan.toSettings().calendar
    val kept = rows.filterNot { calendar.vacationOn(it.localDate) != null && !it.hasProgress() && it.isEmptyDay(plan) }
    return if (kept.size == rows.size) rows else renumbered(kept, rows)
}

/** [rows] in date order, numbered on from the first of [like]. */
private fun renumbered(rows: List<SessionEntity>, like: List<SessionEntity>): List<SessionEntity> {
    val base = like.firstOrNull()?.idx ?: 0
    return rows.sortedBy { it.date }.mapIndexed { i, r -> r.copy(idx = base + i) }
}
