package com.sallo.hifz

import com.sallo.hifz.data.Item
import com.sallo.hifz.data.MoveWay
import com.sallo.hifz.data.PlanEntity
import com.sallo.hifz.data.Repeats
import com.sallo.hifz.data.SessionEntity
import com.sallo.hifz.data.isEmptyDay
import com.sallo.hifz.data.toEntity
import com.sallo.hifz.data.withVanishedDays
import com.sallo.hifz.data.withoutVacationDays
import com.sallo.hifz.plan.MajorMode
import com.sallo.hifz.plan.PlanBuilder
import com.sallo.hifz.plan.PlanSettings
import com.sallo.hifz.plan.PlanTemplate
import com.sallo.hifz.plan.ScheduleMode
import com.sallo.hifz.plan.TrackSchedule
import com.sallo.hifz.plan.Tracks
import com.sallo.hifz.plan.Vacation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class EmptyDaysTest {
    private fun d(day: Int) = LocalDate.of(2026, 12, day)

    private fun plan(settings: PlanSettings): Pair<PlanEntity, List<SessionEntity>> =
        settings.toEntity(1, 0, PlanTemplate.MY_TABLE) to
            PlanBuilder.build(settings).mapIndexed { i, r -> r.toEntity(1, i).copy(id = i + 1L) }

    /** The user's plan: a lesson every day, a generated major review every other day, no minor review. Row i is 1 + i December. */
    private val daily = PlanSettings(
        startDate = d(1),
        scheduleMode = ScheduleMode.WEEKDAYS,
        weekdays = DayOfWeek.entries.toSet(),
        includeMinor = false,
        majorMode = MajorMode.RANGE,
        separateSchedules = true,
        majorSchedule = TrackSchedule(ScheduleMode.INTERVAL, every = 2),
    )

    private fun List<SessionEntity>.without(vararg days: LocalDate) =
        filterNot { it.localDate in days }.mapIndexed { i, r -> r.copy(idx = i) }

    @Test
    fun mondayStaysWhenEverythingOnItMovesToTuesday() {
        val (plan, rows) = plan(daily)
        val monday = d(21)
        val at = 20
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        assertEquals(monday, rows[at].localDate)
        assertTrue(rows[at].hasLesson && rows[at].has(Item.MAJOR))
        fun List<SessionEntity>.later(item: Item, way: MoveWay): List<SessionEntity> =
            Repeats.move(plan, this, at, item, earlier = false, way, today = monday)!!
        for (lesson in MoveWay.entries) {
            for (review in MoveWay.entries) {
                val both = listOf(
                    rows.later(Item.NEW, lesson).later(Item.MAJOR, review),
                    rows.later(Item.MAJOR, review).later(Item.NEW, lesson),
                )
                for (out in both) {
                    val left = out.single { it.localDate == monday }
                    assertTrue("$lesson $review", left.isEmptyDay(plan))
                    val tuesday = out.single { it.localDate == d(22) }
                    assertEquals(rows[at].lesson.first, tuesday.lessonParts.first().first)
                    // By the plan the review goes to the review's own next day, Wednesday.
                    assertEquals(review == MoveWay.DAY, tuesday.has(Item.MAJOR))
                    assertEquals(out.indices.toList(), out.map { it.idx })
                }
            }
        }
    }

    @Test
    fun aDayThatVanishedComesBackEmpty() {
        val (plan, rows) = plan(daily)
        // Monday's row went away in an older version; today is Tuesday.
        val table = rows.without(d(21))
        val back = withVanishedDays(plan, table, d(22))
        assertEquals(table.size + 1, back.size)
        assertEquals(d(21), back[20].localDate)
        assertTrue(back[20].isEmptyDay(plan))
        assertEquals(0L, back[20].id)
        assertEquals(back.indices.toList(), back.map { it.idx })
        assertEquals(table.map { it.copy(idx = 0) }, back.filterNot { it.isEmptyDay(plan) }.map { it.copy(idx = 0) })
        // Once it is back there is nothing more to do.
        assertSame(back, withVanishedDays(plan, back, d(22)))
        assertSame(rows, withVanishedDays(plan, rows, d(22)))
        // Two days in a row, and another one later.
        val more = withVanishedDays(plan, rows.without(d(10), d(11), d(14)), d(22))
        assertEquals(listOf(d(10), d(11), d(14)), more.filter { it.isEmptyDay(plan) }.map { it.localDate })
        // A day still to come is not one that passed.
        val ahead = rows.without(d(24))
        assertSame(ahead, withVanishedDays(plan, ahead, d(22)))
    }

    @Test
    fun onlyThePlansOwnDaysComeBack() {
        // Lessons on Sunday, Tuesday and Thursday until the plan was changed to every day on the 13th.
        val (_, old) = plan(daily.copy(weekdays = setOf(DayOfWeek.SUNDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), includeMajor = false, separateSchedules = false))
        val (plan, rows) = plan(daily.copy(startDate = d(13), includeMajor = false, separateSchedules = false))
        val changed = (old.filter { it.localDate < d(13) } + rows).mapIndexed { i, r -> r.copy(idx = i, id = i + 1L) }
        assertSame(changed, withVanishedDays(plan, changed, d(22)))
        assertEquals(listOf(d(17)), withVanishedDays(plan, changed.without(d(17)), d(22)).filter { it.isEmptyDay(plan) }.map { it.localDate })

        // A vacation's days are its own.
        val (own, all) = plan(daily)
        val off = own.copy(vacations = Vacation.encode(listOf(Vacation(d(15), d(16)))))
        val gone = all.without(d(15), d(16), d(18))
        assertEquals(listOf(d(18)), withVanishedDays(off, gone, d(22)).filter { it.isEmptyDay(off) }.map { it.localDate })

        // Without dates there are no days.
        val (undated, sessions) = plan(daily.copy(scheduleMode = ScheduleMode.ANYTIME))
        assertSame(sessions, withVanishedDays(undated, sessions, d(22)))
    }

    @Test
    fun aVacationTakesAnEmptyDay() {
        val (plan, rows) = plan(daily)
        val back = withVanishedDays(plan, rows.without(d(20), d(21)), d(22))
            .map { if (it.localDate == d(20)) it.copy(note = "تعبان") else it }
        val off = plan.copy(vacations = Vacation.encode(listOf(Vacation(d(20), d(21)))))
        val out = withoutVacationDays(off, back)
        // A note written on the day keeps it.
        assertEquals(listOf(d(20)), out.filter { it.isEmptyDay(off) }.map { it.localDate })
        assertEquals(out.indices.toList(), out.map { it.idx })
    }

    @Test
    fun aReviewWaitingToBeWrittenIsNoEmptyDay() {
        val (plan, rows) = plan(
            daily.copy(
                weekdays = setOf(DayOfWeek.SUNDAY, DayOfWeek.TUESDAY),
                majorMode = MajorMode.MANUAL,
                majorSchedule = TrackSchedule(ScheduleMode.WEEKDAYS, setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)),
            ),
        )
        val monday = rows.first { it.localDate.dayOfWeek == DayOfWeek.MONDAY }
        assertEquals(Tracks.MAJOR, monday.tracks)
        assertFalse(monday.isEmptyDay(plan))
        // On a lessons' day the lesson is what went.
        val tuesday = rows.indexOfFirst { it.localDate.dayOfWeek == DayOfWeek.TUESDAY }
        val out = Repeats.move(plan, rows, tuesday, Item.NEW, earlier = false, MoveWay.PLAN, rows[tuesday].localDate)!!
        assertTrue(out[tuesday].isEmptyDay(plan))
    }
}
