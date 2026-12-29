package com.sallo.hifz

import com.sallo.hifz.common.PlanText
import com.sallo.hifz.data.Item
import com.sallo.hifz.data.MoveWay
import com.sallo.hifz.data.OneDay
import com.sallo.hifz.data.PlanEntity
import com.sallo.hifz.data.RepeatWay
import com.sallo.hifz.data.Repeats
import com.sallo.hifz.data.SessionEntity
import com.sallo.hifz.data.isEmptyDay
import com.sallo.hifz.data.joinPassages
import com.sallo.hifz.data.planStats
import com.sallo.hifz.data.toEntity
import com.sallo.hifz.data.withMainDates
import com.sallo.hifz.data.withMajor
import com.sallo.hifz.plan.MajorMode
import com.sallo.hifz.plan.MemUnit
import com.sallo.hifz.plan.PlanBuilder
import com.sallo.hifz.plan.PlanSettings
import com.sallo.hifz.plan.PlanTemplate
import com.sallo.hifz.plan.PortionSpec
import com.sallo.hifz.plan.RangeSpec
import com.sallo.hifz.plan.RangeType
import com.sallo.hifz.plan.ScheduleMode
import com.sallo.hifz.plan.TrackSchedule
import com.sallo.hifz.plan.Tracks
import com.sallo.hifz.quran.Quran
import com.sallo.hifz.quran.RangeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** «مربع واحد»: what moves to a day goes in with what the day has. */
class OneDayTest {
    private fun d(day: Int) = LocalDate.of(2026, 12, day)
    private fun r(surah: Int, from: Int, to: Int) = Quran.index(surah, from)..Quran.index(surah, to)

    private fun plan(settings: PlanSettings): Pair<PlanEntity, List<SessionEntity>> =
        settings.toEntity(1, 0, PlanTemplate.MY_TABLE) to
            PlanBuilder.build(settings).mapIndexed { i, row -> row.toEntity(1, i).copy(id = i + 1L) }

    /** The user's plan: lessons every day from Al-Inshiqaq backward, a generated major review every other day. Row i is 1 + i December. */
    private val daily = PlanSettings(
        startDate = d(1),
        scheduleMode = ScheduleMode.WEEKDAYS,
        weekdays = DayOfWeek.entries.toSet(),
        newPortion = PortionSpec(MemUnit.AYAH, 10.0, RangeSpec(RangeType.SURAHS, 84, 60)),
        includeMinor = false,
        majorMode = MajorMode.RANGE,
        separateSchedules = true,
        majorSchedule = TrackSchedule(ScheduleMode.INTERVAL, every = 2),
    )

    private fun List<SessionEntity>.move(plan: PlanEntity, at: Int, item: Item, earlier: Boolean = false, way: MoveWay = MoveWay.DAY, today: LocalDate = this[at].localDate) =
        Repeats.move(plan, this, at, item, earlier, way, today)!!

    private fun List<SessionEntity>.on(day: LocalDate) = single { it.localDate == day }

    @Test
    fun theLessonAndReviewMovedToTheNextDayGoInWithIts() {
        val (plan, rows) = plan(daily)
        // Tuesday 1 December: Al-Inshiqaq 1-9 and a major review; Wednesday: 10-17, and no major review.
        assertEquals("الانشقاق 1-9", PlanText.lesson(rows[0]))
        assertEquals("الانشقاق 10-17", PlanText.lesson(rows[1]))
        val option = Repeats.moveOptions(plan, rows, 0, d(1)).single { it.item == Item.NEW && !it.earlier }
        assertEquals("الانشقاق 1-17", option.dayMerged)
        assertNull(Repeats.moveOptions(plan, rows, 0, d(1)).single { it.item == Item.MAJOR && !it.earlier }.dayMerged)

        for (order in listOf(listOf(Item.NEW, Item.MAJOR), listOf(Item.MAJOR, Item.NEW))) {
            val out = order.fold(rows) { table, item -> table.move(plan, 0, item) }
            assertEquals(rows.size, out.size)
            assertEquals(rows.map { it.date }, out.map { it.date })
            assertTrue(out[0].isEmptyDay(plan))
            val wednesday = out.on(d(2))
            assertEquals("الانشقاق 1-17", PlanText.lesson(wednesday))
            assertEquals(rows[0].majorParts, wednesday.majorParts)
            assertTrue(wednesday.has(Item.NEW) && wednesday.has(Item.MAJOR))
            for (k in 2 until rows.size) assertEquals(rows[k], out[k])
        }

        // A review onto a day with its own: one review of both.
        val (own, dailyRows) = plan(daily.copy(majorSchedule = TrackSchedule(ScheduleMode.INTERVAL, every = 1)))
        val both = dailyRows.move(own, 4, Item.MAJOR)
        assertEquals(dailyRows.size, both.size)
        assertEquals(joinPassages(dailyRows[4].majorParts, dailyRows[5].majorParts, backward = false), both.on(d(6)).majorParts)
    }

    @Test
    fun aDayAlreadySplitIsOneAgain() {
        val (plan, rows) = plan(daily)
        // The user's screenshot: Wednesday's lesson, its own review deleted, and a second box with the review moved there.
        val lesson = rows[2].copy(majorStart = null, majorEnd = null, majorLead = "", tracks = Tracks.NEW or Tracks.PREP)
        val review = SessionEntity(id = 900, planId = 1, idx = 0, date = lesson.date, lessonStart = -1, lessonEnd = -1, minorRanges = "", tracks = Tracks.MAJOR)
            .withMajor(listOf(Quran.surahRange(109).first..Quran.surahRange(114).last, Quran.surahRange(70).first..Quran.surahRange(74).last))
        val split = (rows.take(2) + lesson + review + rows.drop(3)).mapIndexed { i, s -> s.copy(idx = i) }
        val out = OneDay(plan).merged(split)
        assertEquals(rows.size, out.size)
        assertEquals(out.indices.toList(), out.map { it.idx })
        val day = out.on(d(3))
        assertEquals(lesson.id, day.id)
        assertEquals(lesson.lesson, day.lesson)
        assertEquals("الكافرون - الناس، المعارج - المدثر", PlanText.major(day))
        assertTrue(day.has(Item.MAJOR))
        // Nothing more to do after that.
        assertSame(out, OneDay(plan).merged(out))
        assertSame(rows, OneDay(plan).merged(rows))

        // Two lessons on a day, moved there or studied again by an older version, with a note on each.
        val moved = rows[0].copy(id = 901, date = rows[1].date, note = "تعبان", majorStart = null, majorEnd = null, tracks = Tracks.NEW)
        val two = OneDay(plan).merged(listOf(rows[1].copy(note = "صباح"), moved))
        assertEquals("الانشقاق 1-17", PlanText.lesson(two.single()))
        assertEquals("صباح\nتعبان", two.single().note)
    }

    @Test
    fun whatWasRecitedKeepsItsOwnTick() {
        val (plan, rows) = plan(daily)
        // Tomorrow's lesson brought to today after today's was recited: one tick cannot stand for both.
        val done = rows.toMutableList().apply { set(4, get(4).copy(newDone = true, newGrade = 95)) }
        val option = Repeats.moveOptions(plan, done, 5, d(5)).single { it.item == Item.NEW && it.earlier }
        assertNull(option.dayMerged)
        val out = done.move(plan, 5, Item.NEW, earlier = true, today = d(5))
        val today = out.filter { it.localDate == d(5) }
        assertEquals(2, today.size)
        assertEquals(done[4], today[0])
        assertEquals(rows[5].lesson, today[1].lesson)
        assertFalse(today[1].newDone)
        // Its review still goes in with the day's session, which has none.
        val (own, all) = plan(daily.copy(majorSchedule = TrackSchedule(ScheduleMode.INTERVAL, every = 3)))
        val ticked = all.toMutableList().apply { set(2, get(2).copy(newDone = true)) }
        val review = ticked.move(own, 3, Item.MAJOR, earlier = true, today = d(3))
        assertEquals(all[3].majorParts, review.on(d(3)).majorParts)
        assertTrue(review.on(d(3)).newDone)

        // Mistakes counted before it was put off stay with it.
        val hard = rows.toMutableList().apply { set(0, get(0).copy(newGrade = 40, newMistakes = 7)) }
        val later = hard.move(plan, 0, Item.NEW).on(d(2))
        assertEquals("الانشقاق 1-17", PlanText.lesson(later))
        assertEquals(7, later.newMistakes)
        assertFalse(later.newDone)
    }

    @Test
    fun lessonsOfTwoSurahsStayInOrder() {
        val (plan, rows) = plan(daily)
        // Al-Inshiqaq 18-25, and Al-Mutaffifin after it: the plan goes backward.
        assertEquals("الانشقاق 18-25", PlanText.lesson(rows[2]))
        val out = rows.move(plan, 2, Item.NEW)
        val day = out.on(d(4))
        assertEquals("الانشقاق 18-25، ${PlanText.lesson(rows[3])}", PlanText.lesson(day))
        assertEquals(listOf(rows[2].lesson, rows[3].lesson), day.lessonParts)
        // The plan goes on after the later one, and both count once done.
        assertEquals(rows[3].lesson, day.lesson)
        val ticked = out.map { if (it.localDate == d(4)) it.copy(newDone = true) else it }
        val size = (rows[2].lesson.last - rows[2].lesson.first + 1) + (rows[3].lesson.last - rows[3].lesson.first + 1)
        assertEquals(size, planStats(plan, ticked, d(4)).ayahs)

        // Brought earlier by the plan: after the one there.
        val earlier = rows.move(plan, 3, Item.NEW, earlier = true, way = MoveWay.PLAN, today = d(1))
        assertEquals(listOf(rows[2].lesson, rows[3].lesson), earlier.on(d(3)).lessonParts)
        assertEquals(rows[4].lesson, earlier.on(d(4)).lesson)
        assertEquals(earlier.size, earlier.map { it.date }.toSet().size)
    }

    @Test
    fun aRepeatGoesInWithTheDaysOwn() {
        val (plan, rows) = plan(daily)
        val option = Repeats.options(plan, rows, 0, d(1)).first { it.item == Item.NEW }
        assertEquals("الانشقاق 1-17", option.next!!.merged)
        val out = Repeats.apply(plan, rows, 0, Item.NEW, RepeatWay.WITH_NEXT, d(1))!!
        assertEquals(rows.size, out.size)
        assertEquals(rows[0], out[0])
        assertEquals("الانشقاق 1-17", PlanText.lesson(out[1]))
        // It is studied again there, so it cannot go in twice.
        val again = Repeats.options(plan, out, 0, d(1)).first { it.item == Item.NEW }
        assertTrue(again.repeated)
        assertFalse(again.next!!.canWith)
    }

    @Test
    fun wordsTheAppCannotReadAreJoined() {
        val (plan, rows) = plan(daily.copy(majorMode = MajorMode.MANUAL, majorSchedule = TrackSchedule(ScheduleMode.INTERVAL, every = 1)))
        fun with(first: String, second: String) =
            rows.toMutableList().apply {
                set(0, get(0).copy(majorText = first))
                set(1, get(1).copy(majorText = second))
            }.move(plan, 0, Item.MAJOR).on(d(2))
        assertEquals("نصف جزء عم، الملك", with("نصف جزء عم", "الملك").majorText)
        // Ones it can read become ayahs, with their pages.
        val read = with("الكافرون - الناس، المعارج - نوح", "الجن - المدثر")
        assertNull(read.majorText)
        assertEquals("الكافرون - الناس، المعارج - المدثر", PlanText.major(read))
    }

    @Test
    fun aSessionPostponedOntoAnotherGoesInWithIt() {
        val (plan, rows) = plan(PlanSettings(startDate = d(1), majorMode = MajorMode.RANGE))
        // A review on a day of its own, moved onto a day that has a session.
        val extra = rows[0].copy(id = 900, date = rows[1].date, lessonStart = -1, lessonEnd = -1, tracks = Tracks.MAJOR)
        val table = (rows.take(2) + extra + rows.drop(2)).mapIndexed { i, s -> s.copy(idx = i) }
        val out = withMainDates(plan, table, rows.map { it.localDate }, d(1))
        assertEquals(rows.size, out.size)
        assertEquals(rows.map { it.date }, out.map { it.date })
    }

    @Test
    fun passagesReadAsFewAsTheyCan() {
        assertEquals(listOf(r(84, 1, 15)), joinPassages(listOf(r(84, 1, 6)), listOf(r(84, 7, 15)), backward = true))
        val whole = listOf(Quran.surahRange(83), Quran.surahRange(84))
        assertEquals("المطففين - الانشقاق", RangeFormatter.formatAll(joinPassages(whole.take(1), whole.drop(1), backward = false)))
        assertEquals(whole.reversed(), joinPassages(whole.drop(1), whole.take(1), backward = true))
        assertEquals(whole, joinPassages(whole.take(1), whole.drop(1), backward = true))
        // One inside the other is not read twice.
        assertEquals(listOf(r(84, 1, 15)), joinPassages(listOf(r(84, 1, 6)), listOf(r(84, 1, 15)), backward = true))
        assertEquals(listOf(r(84, 1, 15)), joinPassages(listOf(r(84, 1, 15)), listOf(r(84, 1, 15)), backward = true))
    }
}
