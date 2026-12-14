package com.sallo.hifz.data

import com.sallo.hifz.common.PlanText
import com.sallo.hifz.plan.StudyCalendar
import com.sallo.hifz.plan.TrackSchedule
import com.sallo.hifz.plan.Tracks
import com.sallo.hifz.quran.RangeFormatter
import com.sallo.hifz.quran.Ranges
import java.time.LocalDate

/** Where «إعادة» puts a lesson or review studied again. */
enum class RepeatWay {
    /**
     * «في اليوم اللي بعده»: with what is on the day after the session (today at the earliest), or in a
     * session of its own there; nothing else moves. Without dates: a session of its own right after.
     */
    NEXT_DAY,

    /** «مع الحفظ الجاي»: on its next session's day too (a minor review joins the next one); nothing else moves. */
    WITH_NEXT,

    /** «بدل الحفظ الجاي»: in its next session's place; that one and every later one move a session later. */
    INSTEAD_OF_NEXT,

    /** On a day picked, with what is on it; nothing else moves. */
    WITH_DAY,

    /** On a day picked, in place of what that day has of it; that one and every later one move a session later. */
    INSTEAD_OF_DAY,
    ;

    val instead: Boolean get() = this == INSTEAD_OF_NEXT || this == INSTEAD_OF_DAY
}

/** «إعادة» on one day (without dates, at one session): alongside what is there, or in place of it. */
class RepeatTarget internal constructor(
    /** The day; null without dates. */
    val day: LocalDate?,
    /** Why it cannot go there at all, or null. */
    val blocked: String?,
    /** The passage of the same kind there, whose place «بدل» takes. */
    val there: String?,
    /** Every passage of the same kind on that day, which «مع» goes alongside. */
    val alongside: List<String>,
    /** «مع» joins a session already there, instead of having one of its own. */
    val joins: Boolean,
    /** «مع» for a minor review: how the one there reads with this one added to it. */
    val merged: String?,
    val withBlocked: String?,
    val insteadBlocked: String?,
    /** «بدل» for the main item: the plan's last session now, and after the sessions move one later. */
    val finishBefore: LocalDate?,
    val finishAfter: LocalDate?,
    /** The session of the same kind there: «بدل» starts at it; without dates, «مع» goes right after it. */
    internal val slot: Int?,
) {
    val canWith: Boolean get() = blocked == null && withBlocked == null
    val canInstead: Boolean get() = blocked == null && insteadBlocked == null
}

/** What «إعادة» can do for one item of a row: its lesson, its minor review or its major review. */
class RepeatOptions internal constructor(
    val item: Item,
    /** The plan's main item (the lesson, or the major review of a plan of reviews only), whose sessions set the plan's length. */
    val main: Boolean,
    /** «في اليوم اللي بعده», or null when that day is its next session's day anyway. */
    val nextDay: RepeatTarget?,
    /** Its next session («مع الحفظ الجاي» and «بدل الحفظ الجاي»), or null when none is left after this one. */
    val next: RepeatTarget?,
    /** The first day that can be picked; null without dates, where no day can be. */
    val firstDay: LocalDate?,
    private val pick: ((LocalDate) -> RepeatTarget)?,
    /** A session soon after already goes over it again: it was repeated, or the minor review there takes it in. */
    val repeated: Boolean,
    /** The day of that session (null without dates). */
    val repeatedOn: LocalDate?,
) {
    /** «في يوم تختاره» on [day]; null without dates. */
    fun on(day: LocalDate): RepeatTarget? = pick?.invoke(day)

    val canPickDay: Boolean get() = pick != null

    val possible: Boolean get() = nextDay?.canWith == true || next?.canWith == true || next?.canInstead == true || pick != null

    /** Why it cannot be studied again at all, or null when it can. */
    val blocked: String? get() = if (possible) null else nextDay?.blocked ?: next?.insteadBlocked ?: "ما بعدها جلسة في الخطة"

    /** «الدرس», «المراجعة» (a plan of reviews only), «المراجعة الصغرى» or «المراجعة الكبرى». */
    val noun: String get() = itemNoun(item, main)

    /** A review: the words around [noun] are feminine. */
    val feminine: Boolean get() = item != Item.NEW

    /** «الحفظ الجاي», «المراجعة الجاية» (a plan of reviews only), «المراجعة الصغرى الجاية» or «المراجعة الكبرى الجاية». */
    val nextName: String get() = when {
        item == Item.NEW -> "الحفظ الجاي"
        main -> "المراجعة الجاية"
        else -> "${item.label} الجاية"
    }

    /** «حفظ ذاك اليوم», «مراجعة ذاك اليوم», «المراجعة الصغرى ذاك اليوم» or «المراجعة الكبرى ذاك اليوم». */
    val thatDay: String get() = when {
        item == Item.NEW -> "حفظ ذاك اليوم"
        main -> "مراجعة ذاك اليوم"
        else -> "${item.label} ذاك اليوم"
    }
}

/** «الدرس», «المراجعة» (the main item of a plan of reviews only), «المراجعة الصغرى» or «المراجعة الكبرى». */
internal fun itemNoun(item: Item, main: Boolean): String = when {
    item == Item.NEW -> "الدرس"
    main -> "المراجعة"
    else -> item.label
}

/** How «قدّم» and «أخّر» move a lesson or review. */
enum class MoveWay {
    /** To the day just before or after; nothing else moves. */
    DAY,

    /**
     * By the plan: the plan moves a session with it. «أخّر» takes it to its next session and every later
     * one a session later; «قدّم» takes it to its session before, alongside the one there, and every
     * later one a session earlier.
     */
    PLAN,
}

/** What «قدّم» ([earlier]) or «أخّر» can do for one lesson or review of a session. */
class MoveOptions(
    val item: Item,
    /** The plan's main item, whose sessions set the plan's length. */
    val main: Boolean,
    val earlier: Boolean,
    /** [MoveWay.DAY]: the day just before or after, and why it cannot go there (or null). */
    val day: LocalDate,
    val dayBlocked: String?,
    /** [MoveWay.PLAN]: where it goes, and why the plan cannot move (or null). */
    val planDay: LocalDate?,
    val planBlocked: String?,
    /**
     * [MoveWay.PLAN]: the passages of the same kind it joins (earlier: every one on that day) or takes
     * the place of (later: its next session's).
     */
    val planThere: List<String>,
    /** The main item by the plan: the plan's last session now, and after it moves. */
    val finishBefore: LocalDate?,
    val finishAfter: LocalDate?,
) {
    val noun: String get() = itemNoun(item, main)
    val feminine: Boolean get() = item != Item.NEW
}

/**
 * «احذف»: one item taken out of its session. Only that session changes: the sessions after it keep
 * what they have. A day left with nothing on it stays, empty («يوم فارغ»).
 */
class RemoveOptions(
    val item: Item,
    val main: Boolean,
    /** Nothing would be left of the session, and another session keeps its day (or there are no dates), so it goes. */
    val sessionGoes: Boolean,
    /** Nothing would be left of the session, and its day stays, empty. */
    val leavesEmpty: Boolean,
    /** Another session has the same passage, so it is still studied in the plan. */
    val elsewhere: Boolean,
) {
    val noun: String get() = itemNoun(item, main)
    val feminine: Boolean get() = item != Item.NEW
}

/**
 * «إعادة»: a lesson or a review recited with too many mistakes is studied again: on the day after, with
 * its next session or in its place, or on a day picked, with what is on it or in place of the same.
 *
 * The main item moves with what belongs to it: the lesson with its preparation and, when the reviews
 * keep the lessons' days, its minor review (the lessons before each one); in a plan of reviews only,
 * the major review. A major review alongside the lessons moves on its own, through the sessions that
 * have one, and the lessons stay; so does a minor review.
 */
object Repeats {
    /** The items of row [at] that can be studied again, in the row's order, with what can be done for each. */
    fun options(plan: PlanEntity, rows: List<SessionEntity>, at: Int, today: LocalDate): List<RepeatOptions> {
        val row = rows.getOrNull(at) ?: return emptyList()
        val c = Repeat(plan, rows, at, today)
        if (c.s.hasDates && row.localDate > today) return emptyList()
        return listOf(Item.NEW, Item.MINOR, Item.MAJOR).filter { c.recites(it, row) }.map { c.options(it) }
    }

    /**
     * The whole table, renumbered, after [item] of row [at] is studied again by [way] ([day]: the day
     * picked, for [RepeatWay.WITH_DAY] and [RepeatWay.INSTEAD_OF_DAY]); null when [way] does not fit.
     */
    fun apply(
        plan: PlanEntity,
        rows: List<SessionEntity>,
        at: Int,
        item: Item,
        way: RepeatWay,
        today: LocalDate,
        day: LocalDate? = null,
    ): List<SessionEntity>? {
        val opts = options(plan, rows, at, today).firstOrNull { it.item == item } ?: return null
        val target = when (way) {
            RepeatWay.NEXT_DAY -> opts.nextDay
            RepeatWay.WITH_NEXT, RepeatWay.INSTEAD_OF_NEXT -> opts.next
            RepeatWay.WITH_DAY, RepeatWay.INSTEAD_OF_DAY -> day?.let { opts.on(it) }
        } ?: return null
        val c = Repeat(plan, rows, at, today)
        val out = if (way.instead) {
            if (!target.canInstead) return null
            c.instead(item, target.slot ?: return null)
        } else {
            if (!target.canWith) return null
            c.withOn(item, target)
        }
        val base = rows.first().idx
        return out.mapIndexed { i, r -> r.copy(idx = base + i) }
    }

    /**
     * «قدّم» and «أخّر» for each lesson or review of row [at] (with dates), earlier first. A session of
     * today or before has nothing to bring earlier.
     */
    fun moveOptions(plan: PlanEntity, rows: List<SessionEntity>, at: Int, today: LocalDate): List<MoveOptions> {
        val row = rows.getOrNull(at) ?: return emptyList()
        val c = Repeat(plan, rows, at, today)
        if (!c.s.hasDates) return emptyList()
        return listOf(Item.NEW, Item.MINOR, Item.MAJOR).filter { c.recites(it, row) }.flatMap { item ->
            listOfNotNull(
                c.moveOptions(item, earlier = true).takeIf { row.localDate > today },
                c.moveOptions(item, earlier = false),
            )
        }
    }

    /** The whole table, renumbered, after [item] of row [at] moves by [way]; null when it cannot. */
    fun move(plan: PlanEntity, rows: List<SessionEntity>, at: Int, item: Item, earlier: Boolean, way: MoveWay, today: LocalDate): List<SessionEntity>? {
        val opts = moveOptions(plan, rows, at, today).firstOrNull { it.item == item && it.earlier == earlier } ?: return null
        val c = Repeat(plan, rows, at, today)
        val out = when (way) {
            MoveWay.DAY -> if (opts.dayBlocked != null) return null else c.movedToDay(item, opts.day)
            MoveWay.PLAN -> when {
                opts.planBlocked != null || opts.planDay == null -> return null
                earlier -> c.advanced(item, opts.planDay)
                else -> c.delayed(item)
            }
        }
        val base = rows.first().idx
        return out.mapIndexed { i, r -> r.copy(idx = base + i) }
    }

    /** «احذف»: the items of row [at] that can be taken out of it, on any day. */
    fun removeOptions(plan: PlanEntity, rows: List<SessionEntity>, at: Int, today: LocalDate): List<RemoveOptions> {
        val row = rows.getOrNull(at) ?: return emptyList()
        val c = Repeat(plan, rows, at, today)
        return listOf(Item.NEW, Item.MINOR, Item.MAJOR).filter { c.recites(it, row) }
            .map { item ->
                val left = c.removed(item)
                val goes = c.goes(left, rows, at)
                RemoveOptions(item, item == c.main, sessionGoes = goes, leavesEmpty = !goes && !c.keeps(left), elsewhere = c.elsewhere(item))
            }
    }

    /** The whole table, renumbered, after [item] is taken out of row [at]; null when it cannot. */
    fun remove(plan: PlanEntity, rows: List<SessionEntity>, at: Int, item: Item, today: LocalDate): List<SessionEntity>? {
        if (removeOptions(plan, rows, at, today).none { it.item == item }) return null
        val c = Repeat(plan, rows, at, today)
        val left = c.removed(item)
        val out = rows.toMutableList().apply { if (c.goes(left, rows, at)) removeAt(at) else set(at, left) }
        val base = rows.first().idx
        return out.mapIndexed { i, r -> r.copy(idx = base + i) }
    }
}

/**
 * The plan's rows after the ones with its main item take [dates] (one per such row, in order), for
 * «إجازة» and «تأجيل» when every track keeps the plan's days. A review studied again on a day
 * of its own («إعادة») keeps that day, out of any vacation, and the rows are put back in date order
 * around it. Rows are renumbered from the first one.
 */
fun withMainDates(plan: PlanEntity, rows: List<SessionEntity>, dates: List<LocalDate>, today: LocalDate): List<SessionEntity> {
    val calendar = plan.toSettings().calendar
    var k = 0
    val dated = rows.map { r ->
        when {
            r.hasMain(plan) -> dates.getOrNull(k++)?.let { r.copy(date = it.toEpochDay()) } ?: r
            !r.hasProgress() && !r.isEmptyDay(plan) && calendar.vacationOn(r.localDate) != null ->
                r.copy(date = outOfVacation(calendar, maxOf(r.localDate, today)).toEpochDay())
            else -> r
        }
    }
    // An empty day («يوم فارغ») goes when a vacation or a session of the plan takes its day.
    val kept = dated.filterNot { r ->
        r.isEmptyDay(plan) && !r.hasProgress() &&
            (calendar.vacationOn(r.localDate) != null || dated.any { it.date == r.date && !it.isEmptyDay(plan) })
    }
    val base = rows.firstOrNull()?.idx ?: 0
    return kept.sortedBy { it.date }.mapIndexed { i, r -> r.copy(idx = base + i) }
}

/** [rows] with an empty day («يوم فارغ») on each of [dates] that no session is left on, renumbered. */
internal fun withEmptyDays(planId: Long, rows: List<SessionEntity>, dates: Collection<Long>): List<SessionEntity> {
    val missing = dates.filter { d -> rows.none { it.date == d } }.distinct()
    if (missing.isEmpty()) return rows
    val empty = missing.map { SessionEntity(planId = planId, idx = 0, date = it, lessonStart = -1, lessonEnd = -1, minorRanges = "", tracks = 0) }
    val base = rows.firstOrNull()?.idx ?: 0
    // Stable: an empty day goes after the rows of an earlier day and before those of a later one.
    return (rows + empty).sortedBy { it.date }.mapIndexed { i, r -> r.copy(idx = base + i) }
}

/** [day], or the first day after it that is not in a vacation. */
private fun outOfVacation(calendar: StudyCalendar, day: LocalDate): LocalDate {
    var d = day
    while (true) {
        val vacation = calendar.vacationOn(d) ?: return d
        d = vacation.end.plusDays(1)
    }
}

/** Row [at] of [rows] being studied again, moved or taken out. */
private class Repeat(val plan: PlanEntity, val rows: List<SessionEntity>, val at: Int, val today: LocalDate) {
    val s = plan.toSettings()
    val separate = s.hasSeparateSchedules
    val row = rows[at]

    /** The item whose sessions set the plan's length. */
    val main = if (plan.includeNew) Item.NEW else Item.MAJOR

    /** Whether [r] has [item] to recite. */
    fun recites(item: Item, r: SessionEntity): Boolean = when (item) {
        Item.NEW -> plan.includeNew && r.hasLesson
        Item.MINOR -> s.hasMinor && r.has(Item.MINOR) && (Ranges.decode(r.minorRanges).isNotEmpty() || !r.minorText.isNullOrBlank())
        Item.MAJOR -> s.includeMajor && r.has(Item.MAJOR) && (r.majorParts.isNotEmpty() || !r.majorText.isNullOrBlank())
        Item.PREP -> false
    }

    /** Whether [r] is a session of [item], one it can go to next. A major review written by hand may not be written yet. */
    fun isSession(item: Item, r: SessionEntity): Boolean = when {
        item == main -> r.hasMain(plan)
        item == Item.MINOR -> r.has(Item.MINOR)
        item == Item.MAJOR -> r.has(Item.MAJOR) && (!s.hasAutoMajor || recites(Item.MAJOR, r))
        else -> false
    }

    /** The lesson carries its minor review when the reviews keep the lessons' days. */
    fun carriesMinor(item: Item): Boolean = item == Item.NEW && !separate

    /** «حفظ», «مراجعة» (a plan of reviews only), «مراجعة صغرى» or «مراجعة كبرى». */
    fun indefinite(item: Item): String = when {
        item == Item.NEW -> "حفظ"
        item == main -> "مراجعة"
        item == Item.MINOR -> "مراجعة صغرى"
        else -> "مراجعة كبرى"
    }

    // ---------- «إعادة» ----------

    fun options(item: Item): RepeatOptions {
        // Its next sessions still to come: from today on (a session missed before today stays as it is).
        val slots = rows.indices.filter { it > at && isSession(item, rows[it]) && (!s.hasDates || rows[it].localDate >= today) }
        val next = slots.firstOrNull()?.let { target(item, if (s.hasDates) rows[it].localDate else null, it) }
        val nextDay = if (s.hasDates) {
            val day = maxOf(row.localDate.plusDays(1), today)
            if (next?.day == day) null else target(item, day)
        } else {
            target(item, null, null)
        }
        // Gone over again soon: up to its second session from here, which a repeat's own session can be.
        val horizon = slots.getOrNull(1) ?: slots.firstOrNull()
        val again = rows.indices.firstOrNull { i ->
            i > at &&
                (horizon == null || if (s.hasDates) rows[i].localDate <= rows[horizon].localDate else i <= horizon) &&
                if (item == Item.MINOR) recites(Item.MINOR, rows[i]) && covers(rows[i]) else same(item, rows[i])
        }
        return RepeatOptions(
            item = item,
            main = item == main,
            nextDay = nextDay,
            next = next,
            firstDay = if (s.hasDates) maxOf(row.localDate, today) else null,
            pick = if (s.hasDates) { day -> target(item, day) } else null,
            repeated = again != null,
            repeatedOn = again?.let { rows[it].localDate }?.takeIf { s.hasDates },
        )
    }

    /**
     * «إعادة» of [item] on [day]. Without dates: at its session [slot], or right after this row when it
     * is null (a session of its own).
     */
    fun target(item: Item, day: LocalDate?, slot: Int? = null): RepeatTarget {
        val on = sessionsOn(day, slot)
        val there = if (day != null) on.firstOrNull { it > at && isSession(item, rows[it]) } else slot
        val blocked = when {
            day == null -> null
            day < maxOf(row.localDate, today) -> "هذا اليوم فات"
            s.calendar.vacationOn(day) != null -> "ذاك اليوم إجازة"
            else -> null
        }
        var merged: String? = null
        var withBlocked: String? = null
        if (item == Item.MINOR) {
            val minors = on.filter { recites(Item.MINOR, rows[it]) }
            if (minors.any { covers(rows[it]) }) {
                withBlocked = "المراجعة الصغرى هناك تراجع نفس الآيات"
            } else {
                minors.firstOrNull { !progress(Item.MINOR, rows[it]) }?.let { merged = PlanText.minor(withMinorOf(rows[it], row)) }
            }
        }
        val insteadBlocked = when {
            there == null -> "ما فيه ${indefinite(item)} ذاك اليوم"
            rows.indices.any { it >= there && isSession(item, rows[it]) && progress(item, rows[it], carriesMinor(item)) } ->
                if (item == Item.NEW) "سجّلت تقدّم في دروس بعده، فما أقدر أأخّرها" else "سجّلت تقدّم في مراجعات بعدها، فما أقدر أأخّرها"
            else -> null
        }
        val lastMain = if (item == main && there != null && s.hasDates) rows.indices.last { isSession(item, rows[it]) } else null
        return RepeatTarget(
            day = day,
            blocked = blocked,
            there = there?.let { passage(item, rows[it]) },
            alongside = on.mapNotNull { passage(item, rows[it]) },
            joins = day != null && merged == null && on.any { !recites(item, rows[it]) },
            merged = merged,
            withBlocked = withBlocked,
            insteadBlocked = insteadBlocked,
            finishBefore = lastMain?.let { rows[it].localDate },
            finishAfter = lastMain?.let { tailDay(item, rows[it]) },
            slot = there,
        )
    }

    /** The other sessions on [day]; without dates, the session [slot]. */
    private fun sessionsOn(day: LocalDate?, slot: Int?): List<Int> =
        if (day != null) rows.indices.filter { it != at && rows[it].localDate == day } else listOfNotNull(slot)

    /**
     * «مع»: a fresh copy of this row's [item] on [target]'s day. A minor review joins the one there; a
     * session there without [item] takes it; otherwise it has a session of its own there (without dates,
     * right after the target's session, or after this row). Nothing else moves.
     */
    fun withOn(item: Item, target: RepeatTarget): List<SessionEntity> {
        val out = rows.toMutableList()
        val day = target.day
        val on = sessionsOn(day, target.slot)
        if (item == Item.MINOR) {
            on.firstOrNull { recites(Item.MINOR, out[it]) && !progress(Item.MINOR, out[it]) }?.let { j ->
                out[j] = withMinorOf(out[j], row)
                return out
            }
        }
        // The day's minor review already goes over the lessons before it.
        val withMinor = carriesMinor(item) && on.none { out[it].has(Item.MINOR) }
        if (day != null) {
            on.firstOrNull { !recites(item, out[it]) }?.let { j ->
                val r = out[j]
                out[j] = r.withPart(item, row, fresh = true, withMinor).copy(tracks = r.tracks or bits(item, withMinor))
                return out
            }
        }
        val own = blank(bits(item, withMinor)).withPart(item, row, fresh = true, withMinor).copy(date = (day ?: row.localDate).toEpochDay())
        out.add(if (day != null) positionFor(out, own.date) else (target.slot ?: at) + 1, own)
        return out
    }

    /**
     * «بدل»: a fresh copy of this row's [item] takes the place of its session [from]; that one and every
     * later one go a session on, and the last past the plan's end (a generated major review, which goes
     * round again, drops off instead).
     */
    fun instead(item: Item, from: Int): List<SessionEntity> {
        val withMinor = carriesMinor(item)
        val slots = rows.indices.filter { it >= from && isSession(item, rows[it]) }
        val out = rows.toMutableList()
        slots.forEachIndexed { k, i ->
            out[i] = rows[i].withPart(item, if (k == 0) row else rows[slots[k - 1]], fresh = k == 0, withMinor)
        }
        val last = rows[slots.last()]
        tailDay(item, last)?.let { addTail(out, item, last, it, withMinor) }
        return out
    }

    /** Whether [r] has this row's [item] again: it was studied again there. */
    private fun same(item: Item, r: SessionEntity): Boolean = when (item) {
        Item.NEW -> r.hasLesson && r.lessonStart == row.lessonStart && r.lessonEnd == row.lessonEnd && r.newText == row.newText
        Item.MAJOR -> recites(Item.MAJOR, r) && r.majorStart == row.majorStart && r.majorEnd == row.majorEnd &&
            r.majorLead == row.majorLead && r.majorText == row.majorText
        else -> false
    }

    /** Whether [other]'s minor review already goes over this row's. */
    private fun covers(other: SessionEntity): Boolean =
        if (row.minorText != null || other.minorText != null) {
            row.minorText == other.minorText
        } else {
            Ranges.subtract(Ranges.decode(row.minorRanges), Ranges.decode(other.minorRanges)).isEmpty()
        }

    /** [target] with [src]'s minor review added to its own. */
    private fun withMinorOf(target: SessionEntity, src: SessionEntity): SessionEntity {
        val ranges = Ranges.merge(Ranges.decode(src.minorRanges) + Ranges.decode(target.minorRanges))
        val text = if (src.minorText == null && target.minorText == null) {
            null
        } else {
            listOf(PlanText.minor(src), PlanText.minor(target)).filter { it.isNotBlank() && it != RangeFormatter.NONE }.distinct().joinToString("، ")
        }
        return target.copy(minorRanges = Ranges.encode(ranges), minorText = text)
    }

    /** The passage of [item] on [r], or null when it has none written. */
    private fun passage(item: Item, r: SessionEntity): String? = when (item) {
        Item.NEW -> PlanText.lesson(r)
        Item.MINOR -> PlanText.minor(r)
        Item.MAJOR -> PlanText.major(r)
        Item.PREP -> null
    }?.takeIf { it.isNotBlank() && it != RangeFormatter.NONE }

    // ---------- «احذف» ----------

    /** This row without [item], its day off for it, with whatever is left on it (maybe nothing). */
    fun removed(item: Item): SessionEntity = row.without(item, withMinor = false)

    /** Something is left on [r]: a lesson or review to recite, or something recorded or written. */
    fun keeps(r: SessionEntity): Boolean = listOf(Item.NEW, Item.MINOR, Item.MAJOR).any { recites(it, r) } || r.hasProgress()

    /**
     * Whether [r], at [i] of [list], goes once nothing is left on it. A day of the plan stays, empty
     * («يوم فارغ»), unless another session keeps that day; without dates there is no day to keep.
     */
    fun goes(r: SessionEntity, list: List<SessionEntity>, i: Int): Boolean =
        !keeps(r) && (!s.hasDates || list.indices.any { it != i && list[it].date == r.date })

    /** Another session has this row's [item] too (a lesson studied again). */
    fun elsewhere(item: Item): Boolean = rows.indices.any { it != at && same(item, rows[it]) }

    // ---------- «قدّم» و«أخّر» ----------

    /** The rows from this one on that are sessions of [item]. */
    private fun slotsFromHere(item: Item): List<Int> = rows.indices.filter { it >= at && isSession(item, rows[it]) }

    /** This row without [item] and its day for it. */
    private fun SessionEntity.without(item: Item, withMinor: Boolean): SessionEntity =
        withoutPart(item, withMinor).let { if (item == Item.MAJOR) it.copy(tracks = it.tracks and Tracks.MAJOR.inv()) else it }

    /**
     * Where the plan's sessions of [item] go on after its last one, or null when they just stop: a
     * generated major review goes round again.
     */
    private fun tailDay(item: Item, last: SessionEntity): LocalDate? = when {
        item == main -> s.calendar.next(last.localDate)
        item == Item.MAJOR && !last.majorText.isNullOrBlank() -> afterPlan(s.majorSchedule)
        item == Item.MINOR -> afterPlan(s.minorSchedule)
        else -> null
    }

    /** The next day of a review's track after the plan's last session. */
    private fun afterPlan(track: TrackSchedule): LocalDate =
        if (separate) s.trackCalendar(track).next(rows.last().localDate) else s.calendar.next(rows.last().localDate)

    /** A session after the plan's last with [src]'s [item], on [day]. */
    private fun addTail(out: MutableList<SessionEntity>, item: Item, src: SessionEntity, day: LocalDate, withMinor: Boolean) {
        val tracks = when {
            item != main -> item.bit
            !separate -> Tracks.ALL
            plan.includeNew -> Tracks.NEW or Tracks.PREP
            else -> Tracks.MAJOR
        }
        val tail = blank(tracks).withPart(item, src, fresh = false, withMinor).copy(date = day.toEpochDay())
        out.add(positionFor(out, tail.date), tail)
    }

    /** «قدّم» ([earlier]) or «أخّر» for [item] of this row. */
    fun moveOptions(item: Item, earlier: Boolean): MoveOptions {
        val isMain = item == main
        val day = if (earlier) row.localDate.minusDays(1) else row.localDate.plusDays(1)
        val dayWord = if (earlier) "اليوم اللي قبله" else "اليوم اللي بعده"
        val dayBlocked = when {
            day < today -> "$dayWord فات"
            s.calendar.vacationOn(day) != null -> "$dayWord إجازة"
            else -> null
        }
        val slots = slotsFromHere(item)
        val later = slots.drop(1)
        val last = rows[slots.last()]
        // «قدّم» by the plan goes alongside its session before, on an earlier day.
        val before = if (earlier) rows.indices.lastOrNull { it < at && isSession(item, rows[it]) && rows[it].localDate < row.localDate } else null
        val planDay = if (earlier) before?.let { rows[it].localDate } else later.firstOrNull()?.let { rows[it].localDate } ?: tailDay(item, last)
        val male = item == Item.NEW
        val planBlocked = when {
            later.any { progress(item, rows[it], carriesMinor(item)) } ->
                if (male) "سجّلت تقدّم في دروس بعده، فما أقدر أحرّك الخطة" else "سجّلت تقدّم في مراجعات بعدها، فما أقدر أحرّك الخطة"
            earlier && planDay == null -> "ما ${if (male) "قبله" else "قبلها"} ${indefinite(item)} في الخطة"
            earlier && planDay != null && planDay < today ->
                "ال${indefinite(item).replace(" ", " ال")} اللي ${if (male) "قبله فات" else "قبلها فاتت"}"
            planDay == null -> "ما ${if (male) "بعده" else "بعدها"} ${indefinite(item)} في الخطة"
            else -> null
        }
        val finishAfter = when {
            !isMain -> null
            earlier -> if (later.isEmpty()) planDay else rows[slots[slots.size - 2]].localDate
            else -> tailDay(item, last)
        }
        val planThere = if (earlier) {
            planDay?.let { d -> rows.indices.filter { it != at && rows[it].localDate == d }.mapNotNull { passage(item, rows[it]) } }.orEmpty()
        } else {
            listOfNotNull(later.firstOrNull()?.let { passage(item, rows[it]) })
        }
        return MoveOptions(
            item = item,
            main = isMain,
            earlier = earlier,
            day = day,
            dayBlocked = dayBlocked,
            planDay = planDay,
            planBlocked = planBlocked,
            planThere = planThere,
            finishBefore = if (isMain) last.localDate else null,
            finishAfter = finishAfter,
        )
    }

    /** The whole table after only [item] of this row moves to [day]. */
    fun movedToDay(item: Item, day: LocalDate): List<SessionEntity> {
        val out = rows.toMutableList()
        val left = row.without(item, withMinor = false)
        if (goes(left, out, at)) out.removeAt(at) else out[at] = left
        place(out, item, row, day, withMinor = false)
        return out
    }

    /**
     * «أخّر» by the plan: this row's [item] goes to its next session and every later one to the one after;
     * the last goes past the plan's last day (a lesson) or drops off its end (a generated review).
     */
    fun delayed(item: Item): List<SessionEntity> {
        val withMinor = carriesMinor(item)
        val slots = slotsFromHere(item)
        val out = rows.toMutableList()
        for (j in 1 until slots.size) out[slots[j]] = rows[slots[j]].withPart(item, rows[slots[j - 1]], fresh = false, withMinor)
        val last = rows[slots.last()]
        tailDay(item, last)?.let { addTail(out, item, last, it, withMinor) }
        val left = row.without(item, withMinor)
        if (goes(left, out, at)) out.removeAt(at) else out[at] = left
        return out
    }

    /**
     * «قدّم» by the plan: this row's [item] goes to [day], its session before, alongside the one there,
     * and every later session of it takes the one after it; the last is left without it, and a main
     * item's last session goes unless something was recorded or written on it.
     */
    fun advanced(item: Item, day: LocalDate): List<SessionEntity> {
        val withMinor = carriesMinor(item)
        val slots = slotsFromHere(item)
        val out = rows.toMutableList()
        for (k in 0 until slots.size - 1) {
            out[slots[k]] = rows[slots[k]].withPart(item, rows[slots[k + 1]], fresh = false, withMinor)
        }
        val last = slots.last()
        val emptied = rows[last].withoutPart(item, withMinor)
        if (item == main && !emptied.hasProgress() && emptied.majorText.isNullOrBlank()) out.removeAt(last) else out[last] = emptied
        place(out, item, row, day, withMinor)
        return out
    }

    /**
     * [src]'s [item] onto [day], with what was recorded on it: a minor review joins the one there, a
     * session there without [item] takes it, or it gets a session of its own. A lesson brings its minor
     * review ([withMinor]) only to a day without one.
     */
    private fun place(out: MutableList<SessionEntity>, item: Item, src: SessionEntity, day: LocalDate, withMinor: Boolean) {
        if (item == Item.MINOR) {
            val m = out.indexOfFirst { it.localDate == day && recites(Item.MINOR, it) && !progress(Item.MINOR, it) }
            if (m >= 0) {
                out[m] = withMinorOf(out[m], src)
                return
            }
        }
        val minor = withMinor && out.none { it.localDate == day && it.has(Item.MINOR) }
        val j = out.indexOfFirst { it.localDate == day && !recites(item, it) }
        if (j >= 0) {
            val target = out[j]
            out[j] = target.withPart(item, src, fresh = false, minor).copy(tracks = target.tracks or bits(item, minor))
        } else {
            val moved = blank(bits(item, minor)).withPart(item, src, fresh = false, minor).copy(date = day.toEpochDay())
            out.add(positionFor(out, moved.date), moved)
        }
    }

    // ---------- shared ----------

    /** Ticks, grades or counts on [item] of [r]: a row that has them stays where it is. */
    private fun progress(item: Item, r: SessionEntity, withMinor: Boolean = false): Boolean = when (item) {
        Item.NEW -> r.newDone || r.newGrade != 0 || r.newMistakes != null || r.newAlerts != null ||
            r.prepDone || r.prepGrade != 0 || (withMinor && progress(Item.MINOR, r))
        Item.MINOR -> r.minorDone || r.minorGrade != 0 || r.minorMistakes != null || r.minorAlerts != null
        Item.MAJOR -> r.majorDone || r.majorGrade != 0 || r.majorMistakes != null || r.majorAlerts != null
        Item.PREP -> r.prepDone || r.prepGrade != 0
    }

    /** The tracks of a session that only has [item]. */
    private fun bits(item: Item, withMinor: Boolean): Int = when (item) {
        Item.NEW -> Tracks.NEW or Tracks.PREP or (if (withMinor) Tracks.MINOR else 0)
        else -> item.bit
    }

    /** An empty row of the plan with [tracks]. */
    private fun blank(tracks: Int) = SessionEntity(
        planId = plan.id,
        idx = row.idx,
        date = row.date,
        lessonStart = -1,
        lessonEnd = -1,
        minorRanges = "",
        tracks = tracks,
    )

    /** Where a row dated [date] goes among [list]: after the rows on or before its day. */
    private fun positionFor(list: List<SessionEntity>, date: Long): Int =
        list.indexOfFirst { it.date > date }.let { if (it < 0) list.size else it }

    /** This row without [item] (and what moves with it); a lesson's tracks go with it, a major review's day stays. */
    private fun SessionEntity.withoutPart(item: Item, withMinor: Boolean): SessionEntity = when (item) {
        Item.NEW -> copy(
            lessonStart = -1,
            lessonEnd = -1,
            newText = null,
            newDone = false,
            newGrade = 0,
            newMistakes = null,
            newAlerts = null,
            prepText = null,
            prepDone = false,
            prepGrade = 0,
            tracks = tracks and (Tracks.NEW or Tracks.PREP).inv(),
        ).let { if (withMinor) it.withoutPart(Item.MINOR, false) else it }
        Item.MINOR -> copy(
            minorRanges = "",
            minorText = null,
            minorDone = false,
            minorGrade = 0,
            minorMistakes = null,
            minorAlerts = null,
            tracks = tracks and Tracks.MINOR.inv(),
        )
        Item.MAJOR -> copy(
            majorStart = null,
            majorEnd = null,
            majorLead = "",
            majorText = null,
            majorDone = false,
            majorGrade = 0,
            majorMistakes = null,
            majorAlerts = null,
        )
        Item.PREP -> this
    }

    /** This row with [src]'s [item] (and what moves with it); [fresh] leaves its ticks, grades and counts behind. */
    private fun SessionEntity.withPart(item: Item, src: SessionEntity, fresh: Boolean, withMinor: Boolean = false): SessionEntity {
        fun <T> keep(value: T, empty: T) = if (fresh) empty else value
        return when (item) {
            Item.NEW -> copy(
                lessonStart = src.lessonStart,
                lessonEnd = src.lessonEnd,
                newText = src.newText,
                newDone = keep(src.newDone, false),
                newGrade = keep(src.newGrade, 0),
                newMistakes = keep(src.newMistakes, null),
                newAlerts = keep(src.newAlerts, null),
                prepText = src.prepText,
                prepDone = keep(src.prepDone, false),
                prepGrade = keep(src.prepGrade, 0),
            ).let { if (withMinor) it.withPart(Item.MINOR, src, fresh) else it }
            Item.MINOR -> copy(
                minorRanges = src.minorRanges,
                minorText = src.minorText,
                minorDone = keep(src.minorDone, false),
                minorGrade = keep(src.minorGrade, 0),
                minorMistakes = keep(src.minorMistakes, null),
                minorAlerts = keep(src.minorAlerts, null),
            )
            Item.MAJOR -> copy(
                majorStart = src.majorStart,
                majorEnd = src.majorEnd,
                majorLead = src.majorLead,
                majorText = src.majorText,
                majorDone = keep(src.majorDone, false),
                majorGrade = keep(src.majorGrade, 0),
                majorMistakes = keep(src.majorMistakes, null),
                majorAlerts = keep(src.majorAlerts, null),
            )
            Item.PREP -> this
        }
    }
}
