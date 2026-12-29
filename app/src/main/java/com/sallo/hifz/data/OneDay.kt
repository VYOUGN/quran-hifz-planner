package com.sallo.hifz.data

import com.sallo.hifz.common.PlanText
import com.sallo.hifz.plan.Tracks
import com.sallo.hifz.quran.Quran
import com.sallo.hifz.quran.RangeFormatter
import com.sallo.hifz.quran.RangeParser
import com.sallo.hifz.quran.Ranges

/**
 * [a], then [b], as few passages as they read in: «الانشقاق 1-6» and «الانشقاق 7-15» are «الانشقاق 1-15».
 * One that the other already has is left out. In a plan that goes backward the surahs stay apart,
 * since the later one is read first.
 */
internal fun joinPassages(a: List<IntRange>, b: List<IntRange>, backward: Boolean): List<IntRange> {
    fun List<IntRange>.has(r: IntRange) = any { r.first >= it.first && r.last <= it.last }
    val out = ArrayList<IntRange>()
    for (r in a.filterNot { b.has(it) && it !in b } + b.filterNot { a.has(it) }) {
        val last = out.lastOrNull()
        val goesOn = last != null && last.last + 1 == r.first && (!backward || Quran.surahOf(last.last) == Quran.surahOf(r.first))
        if (last != null && goesOn) out[out.lastIndex] = last.first..r.last else out += r
    }
    return out
}

/** Ticks, grades or counts on [item] of [r]; [withMinor]: or on the minor review a lesson carries. */
internal fun progressOn(item: Item, r: SessionEntity, withMinor: Boolean = false): Boolean = when (item) {
    Item.NEW -> r.newDone || r.newGrade != 0 || r.newMistakes != null || r.newAlerts != null ||
        r.prepDone || r.prepGrade != 0 || (withMinor && progressOn(Item.MINOR, r))
    Item.MINOR -> r.minorDone || r.minorGrade != 0 || r.minorMistakes != null || r.minorAlerts != null
    Item.MAJOR -> r.majorDone || r.majorGrade != 0 || r.majorMistakes != null || r.majorAlerts != null
    Item.PREP -> r.prepDone || r.prepGrade != 0
}

/** One session per day: what is moved or studied again on a day goes in with what the day has. */
internal class OneDay(private val plan: PlanEntity) {
    private val s = plan.toSettings()

    /** Whether [r] has [item] to recite. */
    fun recites(item: Item, r: SessionEntity): Boolean = when (item) {
        Item.NEW -> plan.includeNew && r.hasLesson
        Item.MINOR -> s.hasMinor && r.has(Item.MINOR) && (Ranges.decode(r.minorRanges).isNotEmpty() || !r.minorText.isNullOrBlank())
        Item.MAJOR -> s.includeMajor && r.has(Item.MAJOR) && (r.majorParts.isNotEmpty() || !r.majorText.isNullOrBlank())
        Item.PREP -> false
    }

    /**
     * Whether [src]'s [item] can go into [target]'s: nothing was recorded there, and it was not recited
     * itself ([fresh]: only its passage goes, to be recited again). One tick could not stand for both.
     */
    fun canJoin(item: Item, target: SessionEntity, src: SessionEntity, fresh: Boolean): Boolean =
        !progressOn(item, target) && (fresh || !src.done(item))

    /**
     * [target] with [src]'s [item] read with its own, before it ([srcFirst]) or after it. Unless
     * [fresh], the grade and counts [src] has on it come along.
     */
    fun joined(item: Item, target: SessionEntity, src: SessionEntity, srcFirst: Boolean, fresh: Boolean): SessionEntity {
        val a = if (srcFirst) src else target
        val b = if (srcFirst) target else src
        val recorded = !fresh && progressOn(item, src)
        return when (item) {
            Item.NEW -> target.withLesson(joinPassages(a.lessonParts, b.lessonParts, s.newPortion.range.isBackward))
                .copy(newText = if (a.newText == null && b.newText == null) null else texts(PlanText.lesson(a), PlanText.lesson(b)))
                .let { if (recorded) it.copy(newGrade = src.newGrade, newMistakes = src.newMistakes, newAlerts = src.newAlerts) else it }
            Item.MINOR -> target.copy(
                minorRanges = Ranges.encode(Ranges.merge(Ranges.decode(a.minorRanges) + Ranges.decode(b.minorRanges))),
                minorText = if (a.minorText == null && b.minorText == null) null else texts(PlanText.minor(a), PlanText.minor(b)),
            ).let { if (recorded) it.copy(minorGrade = src.minorGrade, minorMistakes = src.minorMistakes, minorAlerts = src.minorAlerts) else it }
            Item.MAJOR -> {
                val first = majorPassages(a)
                val second = majorPassages(b)
                val whole = if (first != null && second != null) {
                    target.withMajor(joinPassages(first, second, s.majorPortion.range.isBackward))
                } else {
                    // Written in words the app cannot read as ayahs: the words are joined.
                    target.withMajor(joinPassages(a.majorParts, b.majorParts, s.majorPortion.range.isBackward))
                        .copy(majorText = texts(PlanText.major(a), PlanText.major(b)))
                }
                if (recorded) whole.copy(majorGrade = src.majorGrade, majorMistakes = src.majorMistakes, majorAlerts = src.majorAlerts) else whole
            }
            Item.PREP -> target
        }
    }

    /** The major review of [r] as ayahs, also when it was typed; null when its words are not passages. */
    fun majorPassages(r: SessionEntity): List<IntRange>? = if (r.majorText == null) r.majorParts else RangeParser.parse(r.majorText)

    /** Whether [r] has all of [other]'s [item]: it is studied again there. */
    fun includes(item: Item, r: SessionEntity, other: SessionEntity): Boolean {
        if (!recites(item, r) || !recites(item, other)) return false
        fun all(there: List<IntRange>, these: List<IntRange>) = Ranges.subtract(these, there).isEmpty()
        return when (item) {
            Item.NEW -> if (other.newText == null && r.newText == null) all(r.lessonParts, other.lessonParts) else PlanText.lesson(r).contains(PlanText.lesson(other))
            Item.MINOR ->
                if (other.minorText == null && r.minorText == null) {
                    all(Ranges.decode(r.minorRanges), Ranges.decode(other.minorRanges))
                } else {
                    PlanText.minor(r).contains(PlanText.minor(other))
                }
            Item.MAJOR -> {
                val there = majorPassages(r)
                val these = majorPassages(other)
                if (there != null && these != null) all(there, these) else PlanText.major(r).contains(PlanText.major(other))
            }
            Item.PREP -> false
        }
    }

    /**
     * [rows] with the sessions of each day as one («مربع واحد»): what a later one has goes in with the
     * first. An item recited on both, each with its own tick or grade, stays in a session of its own.
     * The same list when every day already has one.
     */
    fun merged(rows: List<SessionEntity>): List<SessionEntity> {
        if (!s.hasDates) return rows
        val out = ArrayList<SessionEntity>(rows.size)
        val firstOn = HashMap<Long, Int>()
        for (r in rows) {
            val i = firstOn[r.date]
            if (i == null) {
                firstOn[r.date] = out.size
                out += r
            } else {
                val (whole, left) = into(out[i], r)
                out[i] = whole
                if (left != null) out += left
            }
        }
        if (out == rows) return rows
        val base = rows.first().idx
        return out.mapIndexed { i, r -> r.copy(idx = base + i) }
    }

    /** [day] with what [extra] (a session of the same day) has, and [extra] with what cannot go in, or null. */
    private fun into(day: SessionEntity, extra: SessionEntity): Pair<SessionEntity, SessionEntity?> {
        var x = day
        var y = extra
        for (item in listOf(Item.NEW, Item.MINOR, Item.MAJOR)) {
            val bits = if (item == Item.NEW) Tracks.NEW or Tracks.PREP else item.bit
            when {
                !recites(item, y) -> x = x.copy(tracks = x.tracks or (y.tracks and bits))
                !recites(item, x) -> {
                    x = x.withPart(item, y, fresh = false).copy(tracks = x.tracks or bits)
                    y = y.withoutPart(item)
                }
                canJoin(item, x, y, fresh = false) -> {
                    x = joined(item, x, y, srcFirst = !follows(item, x, y), fresh = false)
                    y = y.withoutPart(item)
                }
                canJoin(item, y, x, fresh = false) -> {
                    x = x.withPart(item, joined(item, y, x, srcFirst = follows(item, x, y), fresh = false), fresh = false)
                    y = y.withoutPart(item)
                }
            }
        }
        if (listOf(Item.NEW, Item.MINOR, Item.MAJOR).any { recites(it, y) }) return x to y
        val notes = listOfNotNull(x.note, y.note).filter { it.isNotBlank() }.distinct()
        return x.copy(note = notes.joinToString("\n").ifEmpty { null }) to null
    }

    /** Whether [y]'s [item] goes on right where [x]'s ends; otherwise it is the older one, moved here. */
    private fun follows(item: Item, x: SessionEntity, y: SessionEntity): Boolean {
        fun parts(r: SessionEntity) = if (item == Item.NEW) r.lessonParts else majorPassages(r).orEmpty()
        val end = parts(x).lastOrNull()?.last ?: return false
        return parts(y).firstOrNull()?.first == end + 1
    }

    private fun texts(a: String, b: String): String =
        listOf(a, b).filter { it.isNotBlank() && it != RangeFormatter.NONE }.distinct().joinToString("، ")
}

/** This row with the lesson [parts], in the order they are studied. */
internal fun SessionEntity.withLesson(parts: List<IntRange>): SessionEntity =
    copy(lessonStart = parts.lastOrNull()?.first ?: -1, lessonEnd = parts.lastOrNull()?.last ?: -1, lessonLead = Ranges.encode(parts.dropLast(1)))

/** This row with the major review [parts], in reading order, and no words written over it. */
internal fun SessionEntity.withMajor(parts: List<IntRange>): SessionEntity =
    copy(majorStart = parts.lastOrNull()?.first, majorEnd = parts.lastOrNull()?.last, majorLead = Ranges.encode(parts.dropLast(1)), majorText = null)

/** This row without [item] (and what moves with it); a lesson's tracks go with it, a major review's day stays. */
internal fun SessionEntity.withoutPart(item: Item, withMinor: Boolean = false): SessionEntity = when (item) {
    Item.NEW -> copy(
        lessonStart = -1,
        lessonEnd = -1,
        lessonLead = "",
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
internal fun SessionEntity.withPart(item: Item, src: SessionEntity, fresh: Boolean, withMinor: Boolean = false): SessionEntity {
    fun <T> keep(value: T, empty: T) = if (fresh) empty else value
    return when (item) {
        Item.NEW -> copy(
            lessonStart = src.lessonStart,
            lessonEnd = src.lessonEnd,
            lessonLead = src.lessonLead,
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
