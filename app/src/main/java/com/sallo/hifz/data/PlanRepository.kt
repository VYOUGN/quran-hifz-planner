package com.sallo.hifz.data

import androidx.room.withTransaction
import com.sallo.hifz.plan.Missed
import com.sallo.hifz.plan.PlanBuilder
import com.sallo.hifz.plan.PlanSettings
import com.sallo.hifz.plan.PlanTemplate
import com.sallo.hifz.plan.ScheduleMode
import com.sallo.hifz.plan.Vacation
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** All reads and writes of plans and their rows. [onChanged] runs after every write. */
class PlanRepository(private val db: AppDatabase, private val onChanged: () -> Unit) {
    private val dao = db.planDao()

    val plans: Flow<List<PlanEntity>> = dao.plansFlow()
    val allSessions: Flow<List<SessionEntity>> = dao.allSessionsFlow()

    fun plan(id: Long): Flow<PlanEntity?> = dao.planFlow(id)
    fun sessions(planId: Long): Flow<List<SessionEntity>> = dao.sessionsFlow(planId)

    suspend fun allPlans(): List<PlanEntity> = dao.plans()
    suspend fun getPlan(id: Long): PlanEntity? = dao.plan(id)
    suspend fun getSessions(planId: Long): List<SessionEntity> = dao.sessions(planId)
    suspend fun getSession(id: Long): SessionEntity? = dao.session(id)

    suspend fun createPlan(settings: PlanSettings, template: PlanTemplate): Long {
        val rows = PlanBuilder.build(settings)
        val id = db.withTransaction {
            val id = dao.insertPlan(settings.toEntity(0, System.currentTimeMillis(), template))
            dao.insertSessions(rows.mapIndexed { i, row -> row.toEntity(id, i) })
            id
        }
        onChanged()
        return id
    }

    /** Name, template label and the prep column: nothing that changes the rows. */
    suspend fun updatePlanInfo(plan: PlanEntity) {
        dao.updatePlan(plan)
        onChanged()
    }

    /**
     * Keeps the first [keep] rows as they are and rebuilds the rest from [settings]. A major review
     * written by hand stays on the same row number. The days that passed since the last of [keep]
     * without a recitation stay, empty.
     */
    suspend fun regenerate(plan: PlanEntity, settings: PlanSettings, template: PlanTemplate, keep: Int) {
        db.withTransaction {
            val old = dao.sessions(plan.id)
            val kept = old.take(keep)
            val drafts = PlanBuilder.extend(
                keptLessons = kept.flatMap { it.lessonParts },
                lastMajor = kept.lastOrNull { it.majorRange != null }?.majorRange,
                s = settings,
            )
            val handWritten = if (settings.hasAutoMajor) emptyMap() else old.associate { it.idx to it.majorText }
            dao.deleteSessionsFrom(plan.id, keep)
            dao.insertSessions(
                drafts.mapIndexed { j, row ->
                    row.toEntity(plan.id, keep + j).copy(majorText = handWritten[keep + j])
                },
            )
            dao.updatePlan(settings.toEntity(plan.id, plan.createdAt, template))
            if (settings.hasDates && keep > 0) {
                val passed = old.drop(keep).map { it.localDate }.filter {
                    it < LocalDate.now() && it < settings.startDate && settings.calendar.vacationOn(it) == null
                }
                val rows = dao.sessions(plan.id)
                saveRows(plan.id, rows, withEmptyDays(plan.id, rows, passed.map { it.toEpochDay() }))
            }
        }
        onChanged()
    }

    /**
     * Puts right the tables older versions left: the days before [today] that vanished when their lesson
     * was moved come back, empty ([withVanishedDays]), and a day split over several sessions is one
     * again ([OneDay]). Nothing changes once they are right.
     */
    suspend fun repairDays(today: LocalDate) {
        var changed = false
        for (plan in dao.plans()) {
            db.withTransaction {
                val rows = dao.sessions(plan.id)
                val whole = OneDay(plan).merged(withVanishedDays(plan, rows, today))
                if (whole != rows) {
                    saveRows(plan.id, rows, whole)
                    changed = true
                }
            }
        }
        if (changed) onChanged()
    }

    suspend fun updateSession(session: SessionEntity) = updateSessions(listOf(session))

    suspend fun updateSessions(sessions: List<SessionEntity>) {
        dao.updateSessions(sessions)
        onChanged()
    }

    /**
     * «تأجيل»: row [fromIdx] goes to [newDate], and the ones after it follow. The days they leave before
     * [newDate] stay, empty («يوم فارغ»), when nothing else is left on them; a vacation ([keepDay] false)
     * takes them instead.
     */
    suspend fun postpone(plan: PlanEntity, fromIdx: Int, newDate: LocalDate, keepDay: Boolean = true) {
        val sessions = dao.sessions(plan.id)
        val settings = plan.toSettings()
        val from = sessions.getOrNull(fromIdx)?.date
        val left = if (keepDay && settings.hasDates && from != null) {
            sessions.map { it.date }.filter { it >= from && it < newDate.toEpochDay() }
        } else {
            emptyList()
        }
        if (settings.hasSeparateSchedules) {
            // Each track has its own days: plan everything from this row again, starting on the new date.
            val lessonRow = sessions.drop(fromIdx).firstOrNull { it.hasLesson } ?: return
            val continued = settings.copy(
                startDate = newDate,
                newPortion = settings.newPortion.copy(resume = settings.newPortion.resumeAt(lessonRow.lessonParts.first())),
            )
            regenerate(plan, continued, PlanTemplate.fromName(plan.template), fromIdx)
            if (left.isNotEmpty()) {
                db.withTransaction {
                    val rows = dao.sessions(plan.id)
                    saveRows(plan.id, rows, withEmptyDays(plan.id, rows, left))
                }
                onChanged()
            }
            return
        }
        val target = sessions.getOrNull(fromIdx) ?: return
        val main = sessions.filter { it.hasMain(plan) }
        val after = if (target.hasMain(plan)) {
            val dates = Missed.postpone(main.map { it.localDate }, main.indexOfFirst { it.id == target.id }, newDate, settings.calendar)
            withMainDates(plan, sessions, dates, LocalDate.now())
        } else {
            // A review studied again on a day of its own («إعادة»): only it moves.
            val moved = sessions.map { if (it.id == target.id) it.copy(date = newDate.toEpochDay()) else it }
            withMainDates(plan, moved, main.map { it.localDate }, LocalDate.now())
        }
        db.withTransaction { saveRows(plan.id, sessions, withEmptyDays(plan.id, after, left)) }
        onChanged()
    }


    /**
     * «إعادة»: [recited] (the row as the sheet left it) is saved, and its [item] is studied again by
     * [way] ([day]: the day picked). The item itself was recited, so it counts as done, with its grade
     * and mistakes; a lesson left open would show as missed although it was recited, and would count
     * against the streak. Returns the rows as they were, for «تراجع», or null when [way] does not fit.
     */
    suspend fun repeat(
        plan: PlanEntity,
        recited: SessionEntity,
        item: Item,
        way: RepeatWay,
        today: LocalDate,
        day: LocalDate? = null,
    ): List<SessionEntity>? {
        val edited = recited.withDone(item, true)
        val before = dao.sessions(plan.id)
        val at = before.indexOfFirst { it.id == edited.id }
        if (at < 0) return null
        val rows = before.toMutableList().apply { set(at, edited) }
        val after = Repeats.apply(plan, rows, at, item, way, today, day) ?: return null
        db.withTransaction { saveRows(plan.id, before, after) }
        onChanged()
        return before
    }

    /**
     * «قدّم» ([earlier]) or «أخّر»: [edited] (the session as the sheet left it) is saved, and its [item]
     * moves by [way]. Returns the rows as they were, for «تراجع», or null when it cannot.
     */
    suspend fun move(plan: PlanEntity, edited: SessionEntity, item: Item, earlier: Boolean, way: MoveWay, today: LocalDate): List<SessionEntity>? {
        val before = dao.sessions(plan.id)
        val at = before.indexOfFirst { it.id == edited.id }
        if (at < 0) return null
        val rows = before.toMutableList().apply { set(at, edited) }
        val after = Repeats.move(plan, rows, at, item, earlier, way, today) ?: return null
        db.withTransaction { saveRows(plan.id, before, after) }
        onChanged()
        return before
    }

    /** «احذف»: [item] goes from the session [edited]; the sessions after it stay. Returns the rows as they were. */
    suspend fun remove(plan: PlanEntity, edited: SessionEntity, item: Item, today: LocalDate): List<SessionEntity>? {
        val before = dao.sessions(plan.id)
        val at = before.indexOfFirst { it.id == edited.id }
        if (at < 0) return null
        val rows = before.toMutableList().apply { set(at, edited) }
        val after = Repeats.remove(plan, rows, at, item, today) ?: return null
        db.withTransaction { saveRows(plan.id, before, after) }
        onChanged()
        return before
    }

    /** «إجازة»: adds [vacation] to the plan, and moves what is still to do out of it. */
    suspend fun addVacation(plan: PlanEntity, vacation: Vacation, today: LocalDate) =
        changeVacations(plan, vacation.start, today, pullBack = false) { (it + vacation).distinct() }

    /** Takes [vacation] off the plan; what is still to do comes back to its days. */
    suspend fun removeVacation(plan: PlanEntity, vacation: Vacation, today: LocalDate) =
        changeVacations(plan, vacation.start, today, pullBack = true) { it - vacation }

    private suspend fun changeVacations(
        plan: PlanEntity,
        from: LocalDate,
        today: LocalDate,
        pullBack: Boolean,
        change: (List<Vacation>) -> List<Vacation>,
    ) {
        val current = dao.plan(plan.id) ?: return
        val updated = current.copy(vacations = Vacation.encode(change(Vacation.decode(current.vacations)).sortedBy { it.start }))
        db.withTransaction {
            dao.updatePlan(updated)
            val settings = updated.toSettings()
            if (!settings.hasDates) return@withTransaction
            val rows = dao.sessions(plan.id)
            val main = rows.filter { it.hasMain(updated) }
            val dates = main.map { it.localDate }
            val move = Missed.afterVacation(dates, main.map { it.mainDone(updated) }, from, today, settings.calendar, pullBack)
            if (settings.hasSeparateSchedules) {
                // Each track has its own days: plan everything from that row again, around the vacation.
                if (move != null) postpone(updated, main[move.first].idx, move.second, keepDay = false)
                // A day already empty is the vacation's now.
                val left = dao.sessions(plan.id)
                saveRows(plan.id, left, withoutVacationDays(updated, left))
            } else {
                // A review studied again on a day of its own leaves the vacation even when no lesson moves.
                val moved = move?.let { (first, start) -> Missed.shift(dates, first, start, settings.calendar) } ?: dates
                saveRows(plan.id, rows, withMainDates(updated, rows, moved, today))
            }
        }
        onChanged()
    }

    /** «تراجع»: puts the plan's rows back exactly as they were. */
    suspend fun restore(planId: Long, rows: List<SessionEntity>) {
        db.withTransaction {
            dao.deleteSessionsFrom(planId, 0)
            dao.insertSessions(rows)
        }
        onChanged()
    }

    /** Every plan with its rows, for «حفظ نسخة احتياطية». */
    suspend fun exportPlans(): List<PlanBackup> = dao.plans().map { PlanBackup(it, dao.sessions(it.id)) }

    /** «استرجاع نسخة»: the plans of a backup, added to the ones here or [replace]-ing them all. */
    suspend fun importPlans(backups: List<PlanBackup>, replace: Boolean) {
        db.withTransaction {
            if (replace) {
                for (p in dao.plans()) {
                    dao.deleteSessionsFrom(p.id, 0)
                    dao.deletePlan(p.id)
                }
            }
            for (b in backups) {
                val id = dao.insertPlan(b.plan.copy(id = 0))
                dao.insertSessions(b.sessions.map { it.copy(id = 0, planId = id) })
            }
        }
        onChanged()
    }

    suspend fun deletePlan(id: Long) {
        db.withTransaction {
            dao.deleteSessionsFrom(id, 0)
            dao.deletePlan(id)
        }
        onChanged()
    }

    /**
     * Writes [after] (the plan's rows as they become, renumbered) over [before], inside a transaction:
     * the rows from the first one whose place changed are written again, and the others only when they changed.
     */
    private suspend fun saveRows(planId: Long, before: List<SessionEntity>, after: List<SessionEntity>) {
        val n = maxOf(before.size, after.size)
        val from = (0 until n).firstOrNull { it >= before.size || it >= after.size || after[it].id != before[it].id } ?: n
        val changed = after.take(from).filterIndexed { i, r -> r != before[i] }
        if (changed.isNotEmpty()) dao.updateSessions(changed)
        if (from < n) {
            dao.deleteSessionsFrom(planId, before.getOrNull(from)?.idx ?: after[from].idx)
            dao.insertSessions(after.drop(from))
        }
    }
}
