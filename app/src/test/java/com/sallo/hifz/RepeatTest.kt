package com.sallo.hifz

import com.sallo.hifz.common.PlanText
import com.sallo.hifz.data.Item
import com.sallo.hifz.data.MoveWay
import com.sallo.hifz.data.PlanEntity
import com.sallo.hifz.data.RepeatWay
import com.sallo.hifz.data.Repeats
import com.sallo.hifz.data.SessionEntity
import com.sallo.hifz.data.hasMain
import com.sallo.hifz.data.isEmptyDay
import com.sallo.hifz.data.joinPassages
import com.sallo.hifz.data.planFacts
import com.sallo.hifz.data.withEmptyDays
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
import com.sallo.hifz.plan.TrackSchedule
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

    /**
     * A lesson and a minor review every day from Sunday 1 November, and a generated major review every
     * other day (1, 3, 5 November…) on its own days: row i is 1 + i November.
     */
    private fun daily() = plan(
        PlanSettings(
            startDate = d(11, 1),
            scheduleMode = ScheduleMode.INTERVAL,
            every = 1,
            majorMode = MajorMode.RANGE,
            separateSchedules = true,
            majorSchedule = TrackSchedule(ScheduleMode.INTERVAL, every = 2),
        ),
    )

    private fun List<SessionEntity>.options(plan: PlanEntity, at: Int, item: Item, today: LocalDate = this[at].localDate) =
        Repeats.options(plan, this, at, today).first { it.item == item }

    private fun List<SessionEntity>.repeat(plan: PlanEntity, at: Int, item: Item, way: RepeatWay, day: LocalDate? = null) =
        Repeats.apply(plan, this, at, item, way, this[at].localDate, day)

    @Test
    fun insteadOfTheNextLessonTheRestMoveOneSessionLater() {
        val (plan, built) = plan()
        val at = 3
        // Recited with many mistakes; a review written on a later day stays on that day.
        val rows = built.toMutableList().apply {
            set(at, get(at).copy(newDone = false, newGrade = 40, newMistakes = 7))
            set(5, get(5).copy(majorText = "النبأ"))
        }
        val opts = rows.options(plan, at, Item.NEW)
        assertTrue(opts.main)
        val next = opts.next!!
        assertNull(next.insteadBlocked)
        assertEquals(rows[4].localDate, next.day)
        assertEquals(PlanText.lesson(rows[4]), next.there)
        assertEquals(rows.last().localDate, next.finishBefore)
        assertEquals(plan.toSettings().calendar.next(rows.last().localDate), next.finishAfter)

        val out = rows.repeat(plan, at, Item.NEW, RepeatWay.INSTEAD_OF_NEXT)!!
        assertEquals(rows.size + 1, out.size)
        assertEquals(out.indices.toList(), out.map { it.idx })
        for (k in 0..at) assertEquals(rows[k], out[k])
        // The repeat: the same lesson and minor review, on the next session's day, with nothing recorded.
        val again = out[at + 1]
        assertEquals(rows[at].lesson, again.lesson)
        assertEquals(rows[at].minorRanges, again.minorRanges)
        assertEquals(rows[4].date, again.date)
        assertEquals(rows[4].id, again.id)
        assertFalse(again.newDone)
        assertEquals(0, again.newGrade)
        assertNull(again.newMistakes)
        // Each lesson takes the place of the one after it; the days and the major reviews stay.
        for (k in at + 2 until rows.size) {
            assertEquals(rows[k - 1].lesson, out[k].lesson)
            assertEquals(rows[k - 1].minorRanges, out[k].minorRanges)
            assertEquals(rows[k].date, out[k].date)
        }
        assertEquals("النبأ", out[5].majorText)
        // The last lesson goes to a new session on the plan's next day.
        assertEquals(rows.last().lesson, out.last().lesson)
        assertEquals(next.finishAfter, out.last().localDate)
        assertEquals(0L, out.last().id)
        // Repeated: the next session has it again.
        assertTrue(out.options(plan, at, Item.NEW).repeated)
        assertEquals(rows[4].localDate, out.options(plan, at, Item.NEW).repeatedOn)
    }

    @Test
    fun withTheNextLessonItIsReadInTheSameSession() {
        val (plan, rows) = daily()
        val at = 3 // Wednesday 4 November
        val opts = rows.options(plan, at, Item.NEW)
        // The day after is the next lesson's day anyway.
        assertNull(opts.nextDay)
        val next = opts.next!!
        assertEquals(d(11, 5), next.day)
        assertTrue(next.canWith)
        assertEquals(PlanText.lesson(rows[4]), next.there)

        val out = rows.repeat(plan, at, Item.NEW, RepeatWay.WITH_NEXT)!!
        // Thursday keeps one session: its lesson after the one studied again.
        assertEquals(rows.size, out.size)
        for (k in rows.indices) if (k != 4) assertEquals(rows[k], out[k])
        assertEquals(listOf(PlanText.lesson(rows[4])), next.alongside)
        assertEquals(joinPassages(listOf(rows[at].lesson), listOf(rows[4].lesson), backward = false), out[4].lessonParts)
        assertEquals(PlanText.lesson(out[4]), next.merged)
        assertEquals(rows[4], out[4].copy(lessonStart = rows[4].lessonStart, lessonEnd = rows[4].lessonEnd, lessonLead = ""))
        assertTrue(out.options(plan, at, Item.NEW).repeated)
        assertEquals(d(11, 5), out.options(plan, at, Item.NEW).repeatedOn)

        // Friday's lesson brought earlier by the plan goes with both.
        val earlier = Repeats.moveOptions(plan, out, 5, d(11, 4)).single { it.item == Item.NEW && it.earlier }
        assertEquals(d(11, 5), earlier.planDay)
        assertEquals(listOf(PlanText.lesson(out[4])), earlier.planThere)
    }

    @Test
    fun theNextDayIsAFreeDayOrASessionThatTakesItIn() {
        val (plan, rows) = plan()
        // Sunday 1 November, and the next session on Tuesday: Monday is free.
        val opts = rows.options(plan, 0, Item.NEW)
        val nextDay = opts.nextDay!!
        assertEquals(d(11, 2), nextDay.day)
        assertFalse(nextDay.joins)
        assertNull(nextDay.there)
        val out = rows.repeat(plan, 0, Item.NEW, RepeatWay.NEXT_DAY)!!
        assertEquals(rows.size + 1, out.size)
        assertEquals(d(11, 2), out[1].localDate)
        assertEquals(rows[0].lesson, out[1].lesson)
        assertFalse(out[1].has(Item.MAJOR))
        for (k in 1 until rows.size) assertEquals(rows[k].copy(idx = k + 1), out[k + 1])

        // A major review on the day after, a lesson's day without one: it joins that session.
        val (daily, dailyRows) = daily()
        val major = dailyRows.options(daily, 2, Item.MAJOR) // Tuesday 3 November
        assertEquals(d(11, 4), major.nextDay!!.day)
        assertTrue(major.nextDay!!.joins)
        assertEquals(d(11, 5), major.next!!.day)
        val joined = dailyRows.repeat(daily, 2, Item.MAJOR, RepeatWay.NEXT_DAY)!!
        assertEquals(dailyRows.size, joined.size)
        assertEquals(dailyRows[3].tracks or Tracks.MAJOR, joined[3].tracks)
        assertEquals(dailyRows[2].majorRange, joined[3].majorRange)
        assertEquals(dailyRows[3].lesson, joined[3].lesson)
        for (k in dailyRows.indices) if (k != 3) assertEquals(dailyRows[k], joined[k])
    }

    @Test
    fun aMajorReviewWithOrInsteadOfTheNextOne() {
        val (plan, built) = daily()
        val at = 2 // Tuesday 3 November
        val rows = built.toMutableList().apply { set(at, get(at).copy(majorMistakes = 6)) }
        val next = rows.options(plan, at, Item.MAJOR).next!!
        assertEquals(d(11, 5), next.day)
        assertEquals(PlanText.major(rows[4]), next.there)
        assertNull(next.finishAfter)

        // With it: both in the day's review, to be recited again.
        val with = rows.repeat(plan, at, Item.MAJOR, RepeatWay.WITH_NEXT)!!
        assertEquals(rows.size, with.size)
        assertEquals(joinPassages(rows[at].majorParts, rows[4].majorParts, plan.toSettings().majorPortion.range.isBackward), with[4].majorParts)
        assertNull(with[4].majorMistakes)
        for (k in rows.indices) if (k != 4) assertEquals(rows[k], with[k])

        // Instead of it: every major review from there moves one major day on; the lessons stay.
        val instead = rows.repeat(plan, at, Item.MAJOR, RepeatWay.INSTEAD_OF_NEXT)!!
        assertEquals(rows.size, instead.size)
        assertEquals(rows[at].majorRange, instead[4].majorRange)
        assertEquals(rows[4].majorRange, instead[6].majorRange)
        assertEquals(rows[6].majorRange, instead[8].majorRange)
        for (k in rows.indices) assertEquals(rows[k].lesson, instead[k].lesson)
        assertTrue(instead.options(plan, at, Item.MAJOR).repeated)

        // A ticked review after it stays where it is, so only «مع» is left.
        val ticked = rows.toMutableList().apply { set(8, get(8).copy(majorDone = true)) }
        val blocked = ticked.options(plan, at, Item.MAJOR).next!!
        assertNotNull(blocked.insteadBlocked)
        assertTrue(blocked.canWith)
        assertNull(ticked.repeat(plan, at, Item.MAJOR, RepeatWay.INSTEAD_OF_NEXT))
    }

    @Test
    fun aDayPickedTakesItAlongsideOrInPlaceOfThatDaysOwn() {
        val (plan, rows) = daily()
        val at = 3 // Wednesday 4 November
        val opts = rows.options(plan, at, Item.NEW)
        assertEquals(d(11, 4), opts.firstDay)
        val sunday = opts.on(d(11, 8))!!
        assertTrue(sunday.canWith)
        assertTrue(sunday.canInstead)
        assertEquals(PlanText.lesson(rows[7]), sunday.there)

        val with = rows.repeat(plan, at, Item.NEW, RepeatWay.WITH_DAY, d(11, 8))!!
        assertEquals(rows.size, with.size)
        assertEquals(listOf(rows[at].lesson, rows[7].lesson), with[7].lessonParts)
        for (k in rows.indices) if (k != 7) assertEquals(rows[k], with[k])

        val instead = rows.repeat(plan, at, Item.NEW, RepeatWay.INSTEAD_OF_DAY, d(11, 8))!!
        assertEquals(rows.size + 1, instead.size)
        // The lessons before that day stay; from it on, each one moves a session on.
        for (k in 0..6) assertEquals(rows[k], instead[k])
        assertEquals(rows[at].lesson, instead[7].lesson)
        assertEquals(rows[7].lesson, instead[8].lesson)
        assertEquals(rows.last().lesson, instead.last().lesson)

        // A day gone by, or a vacation, cannot be picked.
        assertNotNull(opts.on(d(11, 2))!!.blocked)
        val off = plan.copy(vacations = Vacation.encode(listOf(Vacation(d(11, 10), d(11, 12)))))
        assertNotNull(rows.options(off, at, Item.NEW).on(d(11, 11))!!.blocked)
        assertNull(Repeats.apply(off, rows, at, Item.NEW, RepeatWay.WITH_DAY, d(11, 4), d(11, 11)))

        // A day without a major review: alongside that day's lesson, but nothing to take the place of.
        val major = rows.options(plan, 2, Item.MAJOR).on(d(11, 6))!!
        assertTrue(major.canWith)
        assertTrue(major.joins)
        assertFalse(major.canInstead)
        // A day without any session: one of its own.
        val (sunTueThu, sttRows) = plan()
        val monday = sttRows.options(sunTueThu, 3, Item.NEW).on(d(11, 16))!!
        assertTrue(monday.canWith)
        assertFalse(monday.joins)
        assertNull(monday.there)
    }

    @Test
    fun recordedLessonsAfterItAndFutureSessionsAreLeftAlone() {
        val (plan, built) = plan()
        val rows = built.toMutableList().apply { set(6, get(6).copy(newDone = true)) }
        val today = rows[3].localDate
        val next = rows.options(plan, 3, Item.NEW).next!!
        assertNotNull(next.insteadBlocked)
        assertNull(Repeats.apply(plan, rows, 3, Item.NEW, RepeatWay.INSTEAD_OF_NEXT, today))
        // Alongside it still works.
        assertNotNull(Repeats.apply(plan, rows, 3, Item.NEW, RepeatWay.WITH_NEXT, today))
        // A session still to come is not one to repeat.
        assertTrue(Repeats.options(plan, rows, 4, today).isEmpty())
        assertTrue(Repeats.options(plan, rows, 2, today).isNotEmpty())
    }

    @Test
    fun aMajorReviewTakesTheNextOnesPlaceAndTheLessonsStay() {
        val (plan, built) = plan(PlanSettings(startDate = d(11, 1), majorMode = MajorMode.RANGE))
        val at = 3
        val rows = built.toMutableList().apply { set(at, get(at).copy(majorMistakes = 6)) }
        assertEquals(listOf(Item.NEW, Item.MINOR, Item.MAJOR), Repeats.options(plan, rows, at, rows[at].localDate).map { it.item })
        val opts = rows.options(plan, at, Item.MAJOR)
        assertFalse(opts.main)
        assertFalse(opts.repeated)

        val out = rows.repeat(plan, at, Item.MAJOR, RepeatWay.INSTEAD_OF_NEXT)!!
        // Nothing is added: the last generated review goes round again after the plan.
        assertEquals(rows.size, out.size)
        assertEquals(rows[at].majorRange, out[at + 1].majorRange)
        assertNull(out[at + 1].majorMistakes)
        for (k in at + 2 until out.size) assertEquals(rows[k - 1].majorRange, out[k].majorRange)
        // The lessons and minor reviews keep their days.
        for (k in at + 1 until out.size) {
            assertEquals(rows[k].copy(majorStart = out[k].majorStart, majorEnd = out[k].majorEnd, majorLead = out[k].majorLead), out[k])
        }

        // In a plan of reviews only, the review is the main item: the last one gets a session of its own.
        val (reviews, reviewRows) = plan(PlanSettings(startDate = d(11, 1), includeNew = false, majorMode = MajorMode.RANGE))
        val main = Repeats.options(reviews, reviewRows, 2, reviewRows[2].localDate).single()
        assertTrue(main.main)
        assertEquals("المراجعة", main.noun)
        assertEquals("المراجعة الجاية", main.nextName)
        assertEquals(reviewRows.size + 1, reviewRows.repeat(reviews, 2, Item.MAJOR, RepeatWay.INSTEAD_OF_NEXT)!!.size)
    }

    @Test
    fun aMajorReviewWrittenByHandMovesAndTheLastOneWrittenKeepsASession() {
        val (plan, built) = plan()
        val at = 2
        val last = built.lastIndex
        val rows = built.toMutableList().apply {
            set(at, get(at).copy(majorText = "الرحمن - الواقعة", majorGrade = 40))
            set(last, get(last).copy(majorText = "النبأ"))
        }
        assertTrue(rows.options(plan, at, Item.MAJOR).next!!.canInstead)
        val out = rows.repeat(plan, at, Item.MAJOR, RepeatWay.INSTEAD_OF_NEXT)!!
        assertEquals("الرحمن - الواقعة", out[at + 1].majorText)
        assertEquals(0, out[at + 1].majorGrade)
        assertNull(out[at + 2].majorText)
        // The plan's last review moves past its last day, to a session of its own.
        assertEquals(rows.size + 1, out.size)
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
        val next = rows.options(plan, at, Item.MINOR).next!!
        assertTrue(next.canWith)
        assertFalse(rows.options(plan, at, Item.MINOR).repeated)
        assertEquals(rows[at + 1].localDate, next.day)
        val out = rows.repeat(plan, at, Item.MINOR, RepeatWay.WITH_NEXT)!!
        assertEquals(rows.size, out.size)
        val merged = Ranges.merge(Ranges.decode(rows[at].minorRanges) + Ranges.decode(rows[at + 1].minorRanges))
        assertEquals(Ranges.encode(merged), out[at + 1].minorRanges)
        assertTrue(Ranges.subtract(Ranges.decode(rows[at].minorRanges), merged).isEmpty())
        assertEquals(PlanText.minor(out[at + 1]), next.merged)
        // Its lesson and everything else stay.
        assertEquals(rows[at + 1].copy(minorRanges = out[at + 1].minorRanges), out[at + 1])
        for (k in rows.indices) if (k != at + 1) assertEquals(rows[k], out[k])
        // Once added, the next session goes over it again.
        assertTrue(out.options(plan, at, Item.MINOR).repeated)

        // Instead of the next one: the minor reviews move a session on, and the last gets a session after the plan.
        val instead = rows.repeat(plan, at, Item.MINOR, RepeatWay.INSTEAD_OF_NEXT)!!
        assertEquals(rows.size + 1, instead.size)
        assertEquals(rows[at].minorRanges, instead[at + 1].minorRanges)
        assertEquals(rows[at + 1].minorRanges, instead[at + 2].minorRanges)
        assertEquals(rows.last().minorRanges, instead.last().minorRanges)
        assertEquals(Tracks.MINOR, instead.last().tracks)
        for (k in rows.indices) assertEquals(rows[k].lesson, instead[k].lesson)

        // A minor review that takes in the whole juz so far already has it next time.
        val (juz, juzRows) = plan(PlanSettings(startDate = d(11, 1), minorMode = MinorMode.CUMULATIVE_JUZ))
        val covered = juzRows.options(juz, 3, Item.MINOR)
        assertTrue(covered.repeated)
        assertNotNull(covered.next!!.withBlocked)
        assertNull(juzRows.repeat(juz, 3, Item.MINOR, RepeatWay.WITH_NEXT))
        assertEquals(d(11, 9), covered.nextDay!!.day)
    }

    @Test
    fun reviewsGetADayOfTheirOwnAndShareIt() {
        val (plan, built) = plan()
        val at = 3 // Sunday 8 November
        val rows = built.toMutableList().apply { set(at, get(at).copy(majorText = "الملك")) }
        val minor = rows.options(plan, at, Item.MINOR)
        assertEquals(d(11, 9), minor.nextDay!!.day)
        assertFalse(minor.nextDay!!.joins)
        val out = rows.repeat(plan, at, Item.MINOR, RepeatWay.NEXT_DAY)!!
        val extra = out[at + 1]
        assertEquals(d(11, 9), extra.localDate)
        assertEquals(Tracks.MINOR, extra.tracks)
        assertEquals(rows[at].minorRanges, extra.minorRanges)
        assertFalse(extra.hasLesson)
        assertFalse(extra.hasMain(plan))
        for (k in at + 1 until rows.size) assertEquals(rows[k].copy(idx = k + 1), out[k + 1])

        // The major review on the same day joins it.
        val major = out.options(plan, at, Item.MAJOR)
        assertEquals(d(11, 9), major.nextDay!!.day)
        assertTrue(major.nextDay!!.joins)
        val joined = out.repeat(plan, at, Item.MAJOR, RepeatWay.NEXT_DAY)!!
        assertEquals(out.size, joined.size)
        assertEquals(Tracks.MINOR or Tracks.MAJOR, joined[at + 1].tracks)
        assertEquals("الملك", joined[at + 1].majorText)
        assertEquals(extra.minorRanges, joined[at + 1].minorRanges)
        // So does the lesson, with the minor review already there.
        assertTrue(out.options(plan, at, Item.NEW).nextDay!!.joins)

        // The extra session can be repeated too, and it has no lesson.
        assertEquals(listOf(Item.MINOR, Item.MAJOR), Repeats.options(plan, joined, at + 1, d(11, 9)).map { it.item })
    }

    private fun List<SessionEntity>.move(plan: PlanEntity, at: Int, item: Item, earlier: Boolean, way: MoveWay, today: LocalDate = this[at].localDate) =
        Repeats.move(plan, this, at, item, earlier, way, today)

    private fun List<SessionEntity>.moveOptions(plan: PlanEntity, at: Int, item: Item, earlier: Boolean, today: LocalDate = this[at].localDate) =
        Repeats.moveOptions(plan, this, at, today).single { it.item == item && it.earlier == earlier }

    @Test
    fun aLessonMovesToTheNextDayAloneOrTheWholePlanMovesASession() {
        val (plan, rows) = plan()
        val at = 3 // Sunday 8 November: a lesson and its minor review, the major review not written

        // Today's session has nothing to bring earlier.
        assertTrue(Repeats.moveOptions(plan, rows, at, rows[at].localDate).none { it.earlier })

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
        assertEquals(listOf(PlanText.lesson(rows[at + 1])), day.planThere)
        assertEquals(rows.last().localDate, day.finishBefore)
        assertEquals(plan.toSettings().calendar.next(rows.last().localDate), day.finishAfter)
        val planned = rows.move(plan, at, Item.NEW, earlier = false, MoveWay.PLAN)!!
        // Sunday had nothing else to do: it stays, empty; a session is added at the end.
        assertEquals(rows.size + 1, planned.size)
        assertEquals(planned.indices.toList(), planned.map { it.idx })
        assertEquals(rows[at].localDate, planned[at].localDate)
        assertTrue(planned[at].isEmptyDay(plan))
        assertEquals(rows[at].id, planned[at].id)
        assertEquals(rows[at + 1].localDate, planned[at + 1].localDate)
        assertEquals(rows[at].lesson, planned[at + 1].lesson)
        assertEquals(rows[at].minorRanges, planned[at + 1].minorRanges)
        for (k in at + 1 until rows.size - 1) assertEquals(rows[k].lesson, planned[k + 1].lesson)
        assertEquals(rows.last().lesson, planned.last().lesson)
        assertEquals(day.finishAfter, planned.last().localDate)

        // A lesson recorded after it keeps the plan where it is.
        val ticked = rows.toMutableList().apply { set(6, get(6).copy(newDone = true)) }
        assertNotNull(ticked.moveOptions(plan, at, Item.NEW, earlier = false).planBlocked)
        assertNull(ticked.moveOptions(plan, at, Item.NEW, earlier = false).dayBlocked)
    }

    @Test
    fun byThePlanALessonGoesWithTheLessonBeforeIt() {
        val (plan, built) = plan()
        val rows = built.mapIndexed { i, r -> if (i <= 3) r.copy(newDone = true) else r }
        val at = 4 // Tuesday 10 November, seen on Sunday 8 November
        val today = d(11, 8)
        val opts = rows.moveOptions(plan, at, Item.NEW, earlier = true, today)
        // The day before is free; by the plan it goes with Sunday's lesson.
        assertEquals(d(11, 9), opts.day)
        assertEquals(d(11, 8), opts.planDay)
        assertEquals(listOf(PlanText.lesson(rows[3])), opts.planThere)
        assertNull(opts.planBlocked)
        assertEquals(rows.last().localDate, opts.finishBefore)
        assertEquals(rows[rows.size - 2].localDate, opts.finishAfter)

        val out = rows.move(plan, at, Item.NEW, earlier = true, MoveWay.PLAN, today)!!
        assertEquals(rows.size, out.size)
        for (k in 0..3) assertEquals(rows[k], out[k])
        // A session of its own on Sunday, without a second minor review.
        assertEquals(d(11, 8), out[4].localDate)
        assertEquals(rows[4].lesson, out[4].lesson)
        assertEquals(Tracks.NEW or Tracks.PREP, out[4].tracks)
        for (k in 5 until out.size) {
            assertEquals(rows[k - 1].date, out[k].date)
            assertEquals(rows[k - 1].id, out[k].id)
            assertEquals(rows[k].lesson, out[k].lesson)
            assertEquals(rows[k].minorRanges, out[k].minorRanges)
        }

        // Only to the day before: Tuesday keeps its minor review, and nothing after it moves.
        val alone = rows.move(plan, at, Item.NEW, earlier = true, MoveWay.DAY, today)!!
        assertEquals(rows.size + 1, alone.size)
        assertEquals(d(11, 9), alone[4].localDate)
        assertEquals(rows[4].lesson, alone[4].lesson)
        assertEquals(Tracks.NEW or Tracks.PREP, alone[4].tracks)
        assertFalse(alone[5].hasLesson)
        assertEquals(rows[4].minorRanges, alone[5].minorRanges)

        // A lesson before that has gone by cannot take it.
        val late = rows.moveOptions(plan, at, Item.NEW, earlier = true, today = d(11, 9))
        assertNotNull(late.planBlocked)
        assertNull(late.dayBlocked)
    }

    @Test
    fun byThePlanAReviewGoesWithTheReviewBeforeItOnItsOwnDays() {
        // The user's plan: on Thursday 5 November, «قدّم» the major review went to Wednesday, not to Tuesday's review.
        val (plan, rows) = daily()
        val at = 4 // Thursday 5 November
        val today = d(11, 3)
        val opts = rows.moveOptions(plan, at, Item.MAJOR, earlier = true, today)
        assertEquals(d(11, 4), opts.day)
        assertEquals(d(11, 3), opts.planDay)
        assertEquals(listOf(PlanText.major(rows[2])), opts.planThere)
        assertNull(opts.planBlocked)

        val out = rows.move(plan, at, Item.MAJOR, earlier = true, MoveWay.PLAN, today)!!
        assertEquals(rows.size, out.size)
        // Tuesday: its own review, and Thursday's after it.
        assertEquals(joinPassages(rows[2].majorParts, rows[at].majorParts, plan.toSettings().majorPortion.range.isBackward), out[2].majorParts)
        for (k in listOf(0, 1, 3)) assertEquals(rows[k], out[k])
        // Every later review comes a major day earlier; the lessons stay.
        assertEquals(rows[6].majorRange, out[4].majorRange)
        assertEquals(rows[8].majorRange, out[6].majorRange)
        for (k in rows.indices) assertEquals(rows[k].lesson, out[k].lesson)

        // A minor review by the plan joins the one before it.
        val minor = rows.move(plan, 5, Item.MINOR, earlier = true, MoveWay.PLAN, today)!!
        assertEquals(rows.size, minor.size)
        val merged = Ranges.merge(Ranges.decode(rows[4].minorRanges) + Ranges.decode(rows[5].minorRanges))
        assertEquals(Ranges.encode(merged), minor[4].minorRanges)
        assertEquals(rows[6].minorRanges, minor[5].minorRanges)
    }

    @Test
    fun reviewsMoveTooAndTheLessonsStay() {
        val (plan, built) = plan()
        val rows = built.toMutableList().apply {
            set(4, get(4).copy(majorText = "الملك"))
            set(5, get(5).copy(majorText = "نوح"))
        }
        val today = d(11, 1)
        val earlier = rows.moveOptions(plan, 4, Item.MAJOR, earlier = true, today)
        assertFalse(earlier.main)
        assertNull(earlier.finishAfter)
        // Its session before is Sunday's, with no review written: that one takes it.
        assertEquals(d(11, 8), earlier.planDay)
        val out = rows.move(plan, 4, Item.MAJOR, earlier = true, MoveWay.PLAN, today)!!
        assertEquals(rows.size, out.size)
        assertEquals("الملك", out[3].majorText)
        assertEquals(rows[3].lesson, out[3].lesson)
        assertEquals("نوح", out[4].majorText)
        assertEquals(rows[4].lesson, out[4].lesson)
        assertNull(out[5].majorText)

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
        val main = reviewRows.moveOptions(reviews, 2, Item.MAJOR, earlier = true, today)
        assertTrue(main.main)
        assertEquals(d(11, 3), main.planDay)
        assertEquals(reviewRows[reviewRows.size - 2].localDate, main.finishAfter)
        val moved = reviewRows.move(reviews, 2, Item.MAJOR, earlier = true, MoveWay.PLAN, today)!!
        assertEquals(reviewRows.size - 1, moved.size)
        assertEquals(d(11, 3), moved[1].localDate)
        assertEquals(joinPassages(reviewRows[1].majorParts, reviewRows[2].majorParts, reviews.toSettings().majorPortion.range.isBackward), moved[1].majorParts)
        assertEquals(d(11, 5), moved[2].localDate)
        assertEquals(reviewRows[3].majorRange, moved[2].majorRange)
    }

    @Test
    fun anItemTakenOutOfAnySessionLeavesTheRestAlone() {
        val (plan, built) = plan()
        val today = built[3].localDate // Sunday 8 November
        val rows = built.toMutableList().apply { set(3, get(3).copy(majorText = "الملك", majorMistakes = 2)) }
        val opts = Repeats.removeOptions(plan, rows, 3, today)
        assertEquals(listOf(Item.NEW, Item.MINOR, Item.MAJOR), opts.map { it.item })
        assertTrue(opts.none { it.sessionGoes })
        assertFalse(opts.first().elsewhere)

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

        // A session still to come, and one gone by, too.
        val future = Repeats.remove(plan, rows, 6, Item.NEW, today)!!
        assertFalse(future[6].hasLesson)
        assertEquals(rows[6].minorRanges, future[6].minorRanges)
        assertNotNull(Repeats.remove(plan, rows, 1, Item.MINOR, today))

        // The first session has only its lesson: taking it out leaves its day, empty.
        val single = Repeats.removeOptions(plan, built, 0, d(11, 1)).single()
        assertFalse(single.sessionGoes)
        assertTrue(single.leavesEmpty)
        val emptied = Repeats.remove(plan, built, 0, Item.NEW, d(11, 1))!!
        assertEquals(built.size, emptied.size)
        assertEquals(d(11, 1), emptied[0].localDate)
        assertTrue(emptied[0].isEmptyDay(plan))
        for (k in 1 until built.size) assertEquals(built[k], emptied[k])

        // A lesson studied again is still in the plan once one of them goes.
        val (daily, dailyRows) = daily()
        val twice = dailyRows.repeat(daily, 3, Item.NEW, RepeatWay.WITH_NEXT)!!
        assertTrue(Repeats.removeOptions(daily, twice, 3, d(11, 5)).first { it.item == Item.NEW }.elsewhere)
        assertFalse(Repeats.removeOptions(daily, twice, 4, d(11, 5)).first { it.item == Item.NEW }.elsewhere)
    }

    @Test
    fun lessonsMovingPastAnExtraReviewKeepTheTableInOrder() {
        val (plan, built) = plan()
        val at = 3
        val rows = built.repeat(plan, at, Item.MINOR, RepeatWay.NEXT_DAY)!!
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

        // A vacation over the extra day moves it out (nothing was recorded on it), into Tuesday's own review.
        val off = plan.copy(vacations = Vacation.encode(listOf(Vacation(d(11, 9), d(11, 9)))))
        val out2 = withMainDates(off, rows, main.map { it.localDate }, d(11, 8))
        assertEquals(rows.size - 1, out2.size)
        val both = Ranges.merge(Ranges.decode(rows[at + 1].minorRanges) + Ranges.decode(rows[at + 2].minorRanges))
        assertEquals(Ranges.encode(both), out2.single { it.localDate == d(11, 10) }.minorRanges)
        assertEquals(out2.sortedBy { it.date }, out2)
    }

    @Test
    fun aDayLeftWithNothingStaysEmptyUnlessAnotherSessionKeepsIt() {
        // The user's case: Saturday's lesson moved on by the plan, on a day with nothing else.
        val (plan, rows) = plan(PlanSettings(startDate = d(11, 1), scheduleMode = ScheduleMode.INTERVAL, every = 1, includeMinor = false))
        val at = 4 // Thursday 5 November, a lesson and a major review not written
        val moved = rows.move(plan, at, Item.NEW, earlier = false, MoveWay.PLAN, today = d(11, 5))!!
        assertEquals(rows.size + 1, moved.size)
        assertEquals(d(11, 5), moved[at].localDate)
        assertTrue(moved[at].isEmptyDay(plan))
        assertEquals(rows[at].lesson, moved[at + 1].lesson)
        // Only to the next day: the same, and that day has both lessons.
        val alone = rows.move(plan, at, Item.NEW, earlier = false, MoveWay.DAY, today = d(11, 5))!!
        assertTrue(alone[at].isEmptyDay(plan))
        assertEquals(d(11, 6), alone[at + 1].localDate)
        assertEquals(joinPassages(listOf(rows[at].lesson), listOf(rows[at + 1].lesson), backward = false), alone.single { it.localDate == d(11, 6) }.lessonParts)

        // An empty day is no session: the calendar of days does not count it, nor are its lessons missed.
        val facts = planFacts(plan, moved)
        assertTrue(facts.days.none { it.date == d(11, 5) })

        // A lesson studied again on a day whose own was recited already has a session apart: taking it out takes that away.
        val twice = rows.toMutableList().apply { set(4, get(4).copy(newDone = true)) }.repeat(plan, 3, Item.NEW, RepeatWay.WITH_NEXT)!!
        assertEquals(2, twice.count { it.localDate == d(11, 5) })
        val copy = twice.indexOfLast { it.localDate == d(11, 5) }
        val option = Repeats.removeOptions(plan, twice, copy, d(11, 4)).single { it.item == Item.NEW }
        assertTrue(option.sessionGoes)
        assertEquals(rows.size, Repeats.remove(plan, twice, copy, Item.NEW, d(11, 4))!!.size)

        // Without dates there is no day to keep.
        val (undated, undatedRows) = plan(PlanSettings(startDate = d(11, 1), scheduleMode = ScheduleMode.ANYTIME, includeMinor = false))
        assertTrue(Repeats.removeOptions(undated, undatedRows, 0, d(11, 1)).single { it.item == Item.NEW }.sessionGoes)
    }

    @Test
    fun anEmptyDayGivesWayToAVacationOrASession() {
        val (plan, rows) = plan(PlanSettings(startDate = d(11, 1), scheduleMode = ScheduleMode.INTERVAL, every = 1, includeMinor = false))
        val emptied = Repeats.remove(plan, rows, 4, Item.NEW, d(11, 5))!!
        assertTrue(emptied[4].isEmptyDay(plan))
        val main = emptied.filter { it.hasMain(plan) }
        // A vacation over it takes the day.
        val off = plan.copy(vacations = Vacation.encode(listOf(Vacation(d(11, 5), d(11, 5)))))
        assertTrue(withMainDates(off, emptied, main.map { it.localDate }, d(11, 3)).none { it.localDate == d(11, 5) })
        // A lesson moved onto it fills it: the empty row goes.
        val dates = main.map { it.localDate }.toMutableList().apply { set(3, d(11, 5)) }
        val filled = withMainDates(plan, emptied, dates, d(11, 3))
        assertEquals(1, filled.count { it.localDate == d(11, 5) })
        assertFalse(filled.single { it.localDate == d(11, 5) }.isEmptyDay(plan))
        // Otherwise it keeps its day.
        assertTrue(withMainDates(plan, emptied, main.map { it.localDate }, d(11, 3)).single { it.localDate == d(11, 5) }.isEmptyDay(plan))

        // «تأجيل» leaves the days it moves from, empty, when nothing else is there.
        val postponed = rows.filterNot { it.localDate == d(11, 2) || it.localDate == d(11, 3) }.mapIndexed { i, r -> r.copy(idx = i) }
        val days = listOf(d(11, 1), d(11, 2), d(11, 3)).map { it.toEpochDay() }
        val kept = withEmptyDays(1, postponed, days)
        assertEquals(rows.size, kept.size)
        assertEquals(kept.indices.toList(), kept.map { it.idx })
        assertEquals(kept.sortedBy { it.date }, kept)
        assertFalse(kept[0].isEmptyDay(plan))
        assertTrue(kept[1].isEmptyDay(plan) && kept[2].isEmptyDay(plan))
        assertEquals(kept, withEmptyDays(1, kept, days))
    }
}
