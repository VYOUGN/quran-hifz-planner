package com.sallo.hifz

import com.sallo.hifz.common.PlanText
import com.sallo.hifz.data.Item
import com.sallo.hifz.data.MoveWay
import com.sallo.hifz.data.PlanEntity
import com.sallo.hifz.data.RepeatWay
import com.sallo.hifz.data.Repeats
import com.sallo.hifz.data.SessionEntity
import com.sallo.hifz.data.hasMain
import com.sallo.hifz.data.toEntity
import com.sallo.hifz.data.toSettings
import com.sallo.hifz.data.withMainDates
import com.sallo.hifz.plan.MajorMode
import com.sallo.hifz.plan.MinorMode
import com.sallo.hifz.plan.Missed
import com.sallo.hifz.plan.PlanBuilder
import com.sallo.hifz.plan.PlanSettings
import com.sallo.hifz.plan.PlanTemplate
import com.sallo.hifz.plan.ScheduleMode
import com.sallo.hifz.plan.Tracks
import com.sallo.hifz.plan.Vacation
import com.sallo.hifz.quran.Ranges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RepeatTest {
    private fun d(month: Int, day: Int) = LocalDate.of(2026, month, day)

    /** A plan from Sunday 1 November on its default days (Sunday, Tuesday, Thursday), with ids. */
    private fun plan(settings: PlanSettings = PlanSettings(startDate = d(11, 1))): Pair<PlanEntity, List<SessionEntity>> {
        val plan = settings.toEntity(1, 0, PlanTemplate.MY_TABLE)
        val rows = PlanBuilder.build(settings).mapIndexed { i, r -> r.toEntity(1, i).copy(id = i + 1L) }
        return plan to rows
    }

    private fun List<SessionEntity>.options(plan: PlanEntity, at: Int, item: Item, today: LocalDate = this[at].localDate) =
        Repeats.options(plan, this, at, today).first { it.item == item }

    @Test
    fun theNextSessionTakesTheLessonAndTheRestMoveOneSessionLater() {
        val (plan, built) = plan()
        val at = 3
        val today = built[at].localDate
        // Recited with many mistakes; a review written on a later day stays on that day.
        val rows = built.toMutableList().apply {
            set(at, get(at).copy(newDone = false, newGrade = 40, newMistakes = 7))
            set(5, get(5).copy(majorText = "النبأ"))
        }
        val opts = rows.options(plan, at, Item.NEW)
        assertTrue(opts.main)
        assertNull(opts.blocked)
        assertEquals(rows[4].localDate, opts.nextDay)
        assertEquals(plan.toSettings().calendar.next(rows.last().localDate), opts.finishAfter)

        val out = Repeats.apply(plan, rows, at, Item.NEW, RepeatWay.NEXT_SESSION, today)!!
        assertEquals(rows.size - at, out.size)
        // The repeat: the same lesson and minor review, on the next session's day, with nothing recorded.
        assertEquals(rows[at].lesson, out[0].lesson)
        assertEquals(rows[at].minorRanges, out[0].minorRanges)
        assertEquals(rows[4].date, out[0].date)
        assertEquals(rows[4].id, out[0].id)
        assertFalse(out[0].newDone)
        assertEquals(0, out[0].newGrade)
        assertNull(out[0].newMistakes)
        // Each lesson takes the place of the one after it; the days and the major reviews stay.
        for (k in 1 until out.size - 1) {
            assertEquals(rows[at + k].lesson, out[k].lesson)
            assertEquals(rows[at + k].minorRanges, out[k].minorRanges)
            assertEquals(rows[at + 1 + k].date, out[k].date)
        }
        assertEquals("النبأ", out[1].majorText)
        // The last lesson goes to a new session on the plan's next day.
        assertEquals(rows.last().lesson, out.last().lesson)
        assertEquals(opts.finishAfter, out.last().localDate)
        assertEquals(0L, out.last().id)
        assertEquals((at + 1 until rows.size + 1).toList(), out.map { it.idx })
        // Repeated: the next session has it again.
        assertTrue((rows.take(at + 1) + out).options(plan, at, Item.NEW).repeated)
    }

    @Test
    fun anExtraDayFitsBetweenSessionsWithoutMovingAnything() {
        val (plan, rows) = plan()
        // Sunday 1 November, and the next session on Tuesday: Monday is free.
        val opts = rows.options(plan, 0, Item.NEW)
        assertEquals(d(11, 2), opts.extraDay)
        assertFalse(opts.extraJoins)
        val out = Repeats.apply(plan, rows, 0, Item.NEW, RepeatWay.EXTRA_DAY, d(11, 1))!!
        assertEquals(rows.size, out.size)
        assertEquals(d(11, 2), out[0].localDate)
        assertEquals(rows[0].lesson, out[0].lesson)
        assertNull(out[0].majorRange)
        assertFalse(out[0].has(Item.MAJOR))
        for (k in 1 until out.size) {
            assertEquals(rows[k].copy(idx = k + 1), out[k])
        }

        // Every day a session: no free day, so only the next session is offered.
        val (daily, dailyRows) = plan(PlanSettings(startDate = d(11, 1), scheduleMode = ScheduleMode.INTERVAL, every = 1))
        val dailyOpts = dailyRows.options(daily, 0, Item.NEW)
        assertNull(dailyOpts.extraDay)
        assertNull(Repeats.apply(daily, dailyRows, 0, Item.NEW, RepeatWay.EXTRA_DAY, d(11, 1)))
        assertEquals(d(11, 2), dailyOpts.nextDay)
    }

    @Test
    fun recordedLessonsAfterItAndFutureSessionsAreLeftAlone() {
        val (plan, built) = plan()
        val rows = built.toMutableList().apply { set(6, get(6).copy(newDone = true)) }
        val today = rows[3].localDate
        val opts = rows.options(plan, 3, Item.NEW)
        assertNotNull(opts.blocked)
        assertNull(Repeats.apply(plan, rows, 3, Item.NEW, RepeatWay.NEXT_SESSION, today))
        // A session still to come is not one to repeat.
        assertTrue(Repeats.options(plan, rows, 4, today).isEmpty())
        assertTrue(Repeats.options(plan, rows, 2, today).isNotEmpty())
    }

    @Test
    fun aMajorReviewTakesTheNextOnesPlaceAndTheLessonsStay() {
        val (plan, built) = plan(PlanSettings(startDate = d(11, 1), majorMode = MajorMode.RANGE))
        val at = 3
        val today = built[at].localDate
        val rows = built.toMutableList().apply { set(at, get(at).copy(majorMistakes = 6)) }
        assertEquals(listOf(Item.NEW, Item.MINOR, Item.MAJOR), Repeats.options(plan, rows, at, today).map { it.item })
        val opts = rows.options(plan, at, Item.MAJOR)
        assertFalse(opts.main)
        assertNull(opts.blocked)
        assertFalse(opts.repeated)
        assertEquals(rows[4].localDate, opts.nextDay)
        assertNull(opts.finishAfter)

        val out = Repeats.apply(plan, rows, at, Item.MAJOR, RepeatWay.NEXT_SESSION, today)!!
        // Nothing is added: the last generated review goes round again after the plan.
        assertEquals(rows.size - at - 1, out.size)
        assertEquals(rows[at].majorRange, out[0].majorRange)
        assertNull(out[0].majorMistakes)
        for (k in 1 until out.size) assertEquals(rows[at + k].majorRange, out[k].majorRange)
        // The lessons and minor reviews keep their days.
        for (k in out.indices) {
            val was = rows[at + 1 + k]
            assertEquals(was.copy(majorStart = out[k].majorStart, majorEnd = out[k].majorEnd, majorLead = out[k].majorLead), out[k])
        }
        assertTrue((rows.take(at + 1) + out).options(plan, at, Item.MAJOR).repeated)

        // A ticked review after it stays where it is.
        val ticked = rows.toMutableList().apply { set(8, get(8).copy(majorDone = true)) }
        assertNotNull(ticked.options(plan, at, Item.MAJOR).blocked)

        // In a plan of reviews only, the review is the main item: the last one gets a session of its own.
        val (reviews, reviewRows) = plan(PlanSettings(startDate = d(11, 1), includeNew = false, majorMode = MajorMode.RANGE))
        val main = Repeats.options(reviews, reviewRows, 2, reviewRows[2].localDate).single()
        assertTrue(main.main)
        assertEquals("المراجعة", main.noun)
        assertEquals(reviewRows.size - 2, Repeats.apply(reviews, reviewRows, 2, Item.MAJOR, RepeatWay.NEXT_SESSION, reviewRows[2].localDate)!!.size)
    }

    @Test
    fun aMajorReviewWrittenByHandMovesAndTheLastOneWrittenKeepsASession() {
        val (plan, built) = plan()
        val at = 2
        val today = built[at].localDate
        val last = built.lastIndex
        val rows = built.toMutableList().apply {
            set(at, get(at).copy(majorText = "الرحمن - الواقعة", majorGrade = 40))
            set(last, get(last).copy(majorText = "النبأ"))
        }
        assertNull(rows.options(plan, at, Item.MAJOR).blocked)
        val out = Repeats.apply(plan, rows, at, Item.MAJOR, RepeatWay.NEXT_SESSION, today)!!
        assertEquals("الرحمن - الواقعة", out[0].majorText)
        assertEquals(0, out[0].majorGrade)
        assertNull(out[1].majorText)
        // The plan's last review moves past its last day, to a session of its own.
        assertEquals(rows.size - at, out.size)
        val tail = out.last()
        assertEquals("النبأ", tail.majorText)
        assertEquals(Tracks.MAJOR, tail.tracks)
        assertFalse(tail.hasLesson)
        assertEquals(plan.toSettings().calendar.next(rows.last().localDate), tail.localDate)
        assertNull(out[out.size - 2].majorText)
        assertEquals(rows.last().lesson, out[out.size - 2].lesson)
    }

    @Test
    fun aMinorReviewIsAddedToTheNextOne() {
        val (plan, rows) = plan()
        val at = 6
        val today = rows[at].localDate
        val opts = rows.options(plan, at, Item.MINOR)
        assertNull(opts.blocked)
        assertFalse(opts.repeated)
        assertEquals(rows[at + 1].localDate, opts.nextDay)
        val out = Repeats.apply(plan, rows, at, Item.MINOR, RepeatWay.NEXT_SESSION, today)!!
        assertEquals(rows.size - at - 1, out.size)
        val merged = Ranges.merge(Ranges.decode(rows[at].minorRanges) + Ranges.decode(rows[at + 1].minorRanges))
        assertEquals(Ranges.encode(merged), out[0].minorRanges)
        assertTrue(Ranges.subtract(Ranges.decode(rows[at].minorRanges), merged).isEmpty())
        assertEquals(PlanText.minor(out[0]), opts.merged)
        // Its lesson and everything after stay.
        assertEquals(rows[at + 1].copy(minorRanges = out[0].minorRanges), out[0])
        for (k in 1 until out.size) assertEquals(rows[at + 1 + k], out[k])
        // Once added, the next session goes over it again.
        assertTrue((rows.take(at + 1) + out).options(plan, at, Item.MINOR).repeated)

        // A minor review that takes in the whole juz so far already has it next time.
        val (juz, juzRows) = plan(PlanSettings(startDate = d(11, 1), minorMode = MinorMode.CUMULATIVE_JUZ))
        val covered = juzRows.options(juz, 3, Item.MINOR)
        assertTrue(covered.repeated)
        assertNotNull(covered.blocked)
        assertNull(Repeats.apply(juz, juzRows, 3, Item.MINOR, RepeatWay.NEXT_SESSION, juzRows[3].localDate))
        assertEquals(d(11, 9), covered.extraDay)
    }

    @Test
    fun reviewsGetAnExtraDayOfTheirOwnAndShareIt() {
        val (plan, built) = plan()
        val at = 3 // Sunday 8 November
        val today = built[at].localDate
        val rows = built.toMutableList().apply { set(at, get(at).copy(majorText = "الملك")) }
        val minor = rows.options(plan, at, Item.MINOR)
        assertEquals(d(11, 9), minor.extraDay)
        assertFalse(minor.extraJoins)
        val out = Repeats.apply(plan, rows, at, Item.MINOR, RepeatWay.EXTRA_DAY, today)!!
        val extra = out[0]
        assertEquals(d(11, 9), extra.localDate)
        assertEquals(Tracks.MINOR, extra.tracks)
        assertEquals(rows[at].minorRanges, extra.minorRanges)
        assertFalse(extra.hasLesson)
        assertFalse(extra.hasMain(plan))
        for (k in 1 until out.size) assertEquals(rows[at + k].copy(idx = rows[at + k].idx + 1), out[k])

        // The major review on the same day joins it.
        val withExtra = rows.take(at + 1) + out
        val major = withExtra.options(plan, at, Item.MAJOR)
        assertEquals(d(11, 9), major.extraDay)
        assertTrue(major.extraJoins)
        val joined = Repeats.apply(plan, withExtra, at, Item.MAJOR, RepeatWay.EXTRA_DAY, today)!!
        assertEquals(withExtra.size - at - 1, joined.size)
        assertEquals(Tracks.MINOR or Tracks.MAJOR, joined[0].tracks)
        assertEquals("الملك", joined[0].majorText)
        assertEquals(extra.minorRanges, joined[0].minorRanges)
        // So does the lesson, with the minor review already there.
        val lesson = withExtra.options(plan, at, Item.NEW)
        assertTrue(lesson.extraJoins)

        // The extra session can be repeated too, and it has no lesson.
        val after = withExtra.take(at + 1) + joined
        assertEquals(listOf(Item.MINOR, Item.MAJOR), Repeats.options(plan, after, at + 1, d(11, 9)).map { it.item })
    }

    private fun List<SessionEntity>.move(plan: PlanEntity, at: Int, item: Item, earlier: Boolean, way: MoveWay) =
        Repeats.move(plan, this, at, item, earlier, way, this[at].localDate)

    private fun List<SessionEntity>.moveOptions(plan: PlanEntity, at: Int, item: Item, earlier: Boolean) =
        Repeats.moveOptions(plan, this, at, this[at].localDate).single { it.item == item && it.earlier == earlier }

    @Test
    fun aLessonMovesToTheNextDayAloneOrTheWholePlanMovesASession() {
        val (plan, rows) = plan()
        val at = 3 // Sunday 8 November: a lesson and its minor review, the major review not written

        // The next day: only the lesson goes; its session keeps the minor review.
        val day = rows.moveOptions(plan, at, Item.NEW, earlier = false)
        assertEquals(d(11, 9), day.day)
        assertNull(day.dayBlocked)
        val alone = rows.move(plan, at, Item.NEW, earlier = false, MoveWay.DAY)!!
        assertEquals(rows.size + 1, alone.size)
        assertFalse(alone[at].hasLesson)
        assertEquals(rows[at].minorRanges, alone[at].minorRanges)
        assertEquals(d(11, 9), alone[at + 1].localDate)
        assertEquals(rows[at].lesson, alone[at + 1].lesson)
        for (k in at + 1 until rows.size) assertEquals(rows[k].copy(idx = k + 1), alone[k + 1])

        // By the plan: it takes Tuesday's place, every later lesson the one after, and the plan ends a session later.
        assertEquals(rows[at + 1].localDate, day.planDay)
        assertEquals(rows.last().localDate, day.finishBefore)
        assertEquals(plan.toSettings().calendar.next(rows.last().localDate), day.finishAfter)
        val planned = rows.move(plan, at, Item.NEW, earlier = false, MoveWay.PLAN)!!
        // Sunday had nothing else to do, so it goes; a session is added at the end.
        assertEquals(rows.size, planned.size)
        assertEquals(planned.indices.toList(), planned.map { it.idx })
        assertEquals(rows[at + 1].localDate, planned[at].localDate)
        assertEquals(rows[at].lesson, planned[at].lesson)
        assertEquals(rows[at].minorRanges, planned[at].minorRanges)
        for (k in at + 1 until rows.size - 1) assertEquals(rows[k].lesson, planned[k].lesson)
        assertEquals(rows.last().lesson, planned.last().lesson)
        assertEquals(day.finishAfter, planned.last().localDate)

        // A lesson recorded after it keeps the plan where it is.
        val ticked = rows.toMutableList().apply { set(6, get(6).copy(newDone = true)) }
        assertNotNull(ticked.moveOptions(plan, at, Item.NEW, earlier = false).planBlocked)
        assertNull(ticked.moveOptions(plan, at, Item.NEW, earlier = false).dayBlocked)
    }

    @Test
    fun aLessonMovesToTheDayBeforeAndThePlanComesASessionEarlier() {
        val (plan, built) = plan()
        val rows = built.mapIndexed { i, r -> if (i <= 3) r.copy(newDone = true) else r }
        val at = 4 // Tuesday 10 November
        val opts = rows.moveOptions(plan, at, Item.NEW, earlier = true)
        assertEquals(d(11, 9), opts.day)
        assertEquals(d(11, 9), opts.planDay)
        assertNull(opts.planBlocked)
        assertEquals(rows.last().localDate, opts.finishBefore)
        assertEquals(rows[rows.size - 2].localDate, opts.finishAfter)

        val out = rows.move(plan, at, Item.NEW, earlier = true, MoveWay.PLAN)!!
        assertEquals(rows.size, out.size)
        for (k in 0..3) assertEquals(rows[k], out[k])
        assertEquals(d(11, 9), out[4].localDate)
        assertEquals(rows[4].lesson, out[4].lesson)
        assertEquals(rows[4].minorRanges, out[4].minorRanges)
        for (k in 5 until out.size) {
            assertEquals(rows[k - 1].date, out[k].date)
            assertEquals(rows[k - 1].id, out[k].id)
            assertEquals(rows[k].lesson, out[k].lesson)
        }

        // Only to the day before: Tuesday keeps its minor review, and nothing after it moves.
        val alone = rows.move(plan, at, Item.NEW, earlier = true, MoveWay.DAY)!!
        assertEquals(rows.size + 1, alone.size)
        assertEquals(d(11, 9), alone[4].localDate)
        assertEquals(rows[4].lesson, alone[4].lesson)
        assertEquals(Tracks.NEW or Tracks.PREP, alone[4].tracks)
        assertFalse(alone[5].hasLesson)
        assertEquals(rows[4].minorRanges, alone[5].minorRanges)

        // A day before that has a lesson of its own gets a second one.
        val sunday = rows.move(plan, 3, Item.NEW, earlier = true, MoveWay.PLAN)!!
        assertEquals(d(11, 7), sunday[3].localDate)
    }

    @Test
    fun reviewsMoveTooAndTheLessonsStay() {
        val (plan, built) = plan()
        val rows = built.toMutableList().apply {
            set(4, get(4).copy(majorText = "الملك"))
            set(5, get(5).copy(majorText = "نوح"))
        }
        val earlier = rows.moveOptions(plan, 4, Item.MAJOR, earlier = true)
        assertFalse(earlier.main)
        assertNull(earlier.finishAfter)
        val out = rows.move(plan, 4, Item.MAJOR, earlier = true, MoveWay.PLAN)!!
        assertEquals(rows.size + 1, out.size)
        assertEquals(d(11, 9), out[4].localDate)
        assertEquals("الملك", out[4].majorText)
        assertEquals(Tracks.MAJOR, out[4].tracks)
        assertEquals("نوح", out[5].majorText)
        assertEquals(rows[4].lesson, out[5].lesson)
        assertNull(out[6].majorText)

        // Later by the plan: Tuesday's review goes to Thursday, Thursday's to Sunday, and the lessons stay.
        val later = rows.move(plan, 4, Item.MAJOR, earlier = false, MoveWay.PLAN)!!
        assertEquals(rows.size, later.size)
        assertNull(later[4].majorText)
        assertFalse(later[4].has(Item.MAJOR))
        assertEquals("الملك", later[5].majorText)
        assertEquals("نوح", later[6].majorText)
        for (k in rows.indices) assertEquals(rows[k].lesson, later[k].lesson)

        // A minor review to the next day: a session of its own on Monday.
        val minor = rows.move(plan, 3, Item.MINOR, earlier = false, MoveWay.DAY)!!
        assertEquals(d(11, 9), minor[4].localDate)
        assertEquals(Tracks.MINOR, minor[4].tracks)
        assertEquals(rows[3].minorRanges, minor[4].minorRanges)
        assertFalse(minor[3].has(Item.MINOR))

        // In a plan of reviews only the review is the main item: the plan ends a session earlier.
        val (reviews, reviewRows) = plan(PlanSettings(startDate = d(11, 1), includeNew = false, majorMode = MajorMode.RANGE))
        val main = reviewRows.moveOptions(reviews, 2, Item.MAJOR, earlier = true)
        assertTrue(main.main)
        assertEquals(reviewRows[reviewRows.size - 2].localDate, main.finishAfter)
        val moved = reviewRows.move(reviews, 2, Item.MAJOR, earlier = true, MoveWay.PLAN)!!
        assertEquals(reviewRows.size, moved.size)
        assertEquals(d(11, 4), moved[2].localDate)
        assertEquals(reviewRows[2].majorRange, moved[2].majorRange)
        assertEquals(reviewRows[3].majorRange, moved[3].majorRange)
    }

    @Test
    fun anItemTakenOutOfTodayLeavesTheRestAlone() {
        val (plan, built) = plan()
        val today = built[3].localDate // Sunday 8 November
        val rows = built.toMutableList().apply { set(3, get(3).copy(majorText = "الملك", majorMistakes = 2)) }
        assertTrue(Repeats.removeOptions(plan, rows, 4, today).isEmpty())
        val opts = Repeats.removeOptions(plan, rows, 3, today)
        assertEquals(listOf(Item.NEW, Item.MINOR, Item.MAJOR), opts.map { it.item })
        assertTrue(opts.none { it.sessionGoes })

        val noLesson = Repeats.remove(plan, rows, 3, Item.NEW, today)!!
        assertEquals(rows.size, noLesson.size)
        assertFalse(noLesson[3].hasLesson)
        assertFalse(noLesson[3].has(Item.NEW))
        assertEquals(rows[3].minorRanges, noLesson[3].minorRanges)
        assertEquals("الملك", noLesson[3].majorText)
        for (k in rows.indices) if (k != 3) assertEquals(rows[k], noLesson[k])

        val noMajor = Repeats.remove(plan, rows, 3, Item.MAJOR, today)!!
        assertNull(noMajor[3].majorText)
        assertNull(noMajor[3].majorMistakes)
        assertFalse(noMajor[3].has(Item.MAJOR))
        assertEquals(rows[3].lesson, noMajor[3].lesson)

        // The first session has only its lesson: taking it out takes the session away.
        val single = Repeats.removeOptions(plan, built, 0, d(11, 1)).single()
        assertTrue(single.sessionGoes)
        val gone = Repeats.remove(plan, built, 0, Item.NEW, d(11, 1))!!
        assertEquals(built.size - 1, gone.size)
        assertEquals(built[1].copy(idx = 0), gone[0])
    }

    @Test
    fun lessonsMovingPastAnExtraReviewKeepTheTableInOrder() {
        val (plan, built) = plan()
        val at = 3
        val rows = built.take(at + 1) + Repeats.apply(plan, built, at, Item.MINOR, RepeatWay.EXTRA_DAY, built[at].localDate)!!
        // Sunday's lesson was not memorized: «ترحيل» on Tuesday moves it there, past Monday's extra review.
        val main = rows.filter { it.hasMain(plan) }
        val first = main.indexOfFirst { it.idx == at }
        val moved = Missed.shift(main.map { it.localDate }, first, d(11, 10), plan.toSettings().calendar)
        val out = withMainDates(plan, rows, moved, d(11, 10))
        assertEquals(rows.size, out.size)
        assertEquals(out.sortedBy { it.date }, out)
        assertEquals(out.indices.toList(), out.map { it.idx })
        val extra = out.single { !it.hasLesson }
        assertEquals(d(11, 9), extra.localDate)
        assertEquals(at, extra.idx)
        assertEquals(d(11, 10), out[at + 1].localDate)
        assertEquals(rows[at].lesson, out[at + 1].lesson)

        // A vacation over the extra day moves it out (nothing was recorded on it).
        val off = plan.copy(vacations = Vacation.encode(listOf(Vacation(d(11, 9), d(11, 9)))))
        val out2 = withMainDates(off, rows, main.map { it.localDate }, d(11, 8))
        assertEquals(d(11, 10), out2.single { !it.hasLesson }.localDate)
        assertEquals(out2.sortedBy { it.date }, out2)
    }
}
