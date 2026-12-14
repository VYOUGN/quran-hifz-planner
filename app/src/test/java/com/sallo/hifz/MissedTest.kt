package com.sallo.hifz

import com.sallo.hifz.plan.MemUnit
import com.sallo.hifz.plan.Missed
import com.sallo.hifz.plan.PlanBuilder
import com.sallo.hifz.plan.PlanSettings
import com.sallo.hifz.plan.PortionSpec
import com.sallo.hifz.plan.RangeSpec
import com.sallo.hifz.plan.RangeType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class MissedTest {
    /** The paper plan: Al-Asr to An-Nas, Sun/Tue/Thu from Sunday 1 November 2026. */
    private val paper = PlanSettings(
        startDate = LocalDate.of(2026, 11, 1),
        newPortion = PortionSpec(MemUnit.AYAH, 10.0, RangeSpec(RangeType.AYAHS, 103, 114, 1, 6)),
    )
    private val dates = PlanBuilder.build(paper).map { it.date }
    private fun day(d: Int) = LocalDate.of(2026, 11, d)

    @Test
    fun shiftingFromAChosenDay() {
        val moved = Missed.shift(dates, 1, day(8), paper.calendar)
        assertEquals(day(1), moved[0])
        assertEquals(listOf(day(8), day(10), day(12)), moved.subList(1, 4))
        assertEquals(dates.size, moved.size)
    }
}
