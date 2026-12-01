@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sallo.hifz.ui.table

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import com.sallo.hifz.quran.Quran
import com.sallo.hifz.quran.RangeParser
import com.sallo.hifz.quran.Ranges
import com.sallo.hifz.data.MoveOptions
import com.sallo.hifz.data.MoveWay
import com.sallo.hifz.data.RemoveOptions
import com.sallo.hifz.data.RepeatOptions
import com.sallo.hifz.data.RepeatWay
import androidx.compose.material3.Surface
import com.sallo.hifz.ui.components.OptionRow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import com.sallo.hifz.common.Plurals
import com.sallo.hifz.plan.Overviews
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sallo.hifz.data.Item
import com.sallo.hifz.data.SessionEntity
import com.sallo.hifz.dates.DateText
import com.sallo.hifz.dates.Hijri
import com.sallo.hifz.plan.GradeLevel
import com.sallo.hifz.plan.GradeScale
import com.sallo.hifz.plan.PlanSettings
import com.sallo.hifz.plan.PlanStats
import com.sallo.hifz.quran.RangeFormatter
import com.sallo.hifz.ui.components.Hint
import com.sallo.hifz.ui.components.PickDateDialog
import com.sallo.hifz.ui.components.SurahButton
import com.sallo.hifz.ui.components.SurahPickerDialog
import com.sallo.hifz.ui.theme.LocalTracks
import java.time.LocalDate
import java.util.Locale

/** Text the user typed, or null when it is empty or the same as the generated text. */
private fun override(text: String, generated: String): String? =
    text.trim().takeIf { it.isNotEmpty() && it != generated }

@Composable
fun RowSheet(
    row: RowUi,
    scale: GradeScale,
    showHijri: Boolean,
    /** The plan's tracks have their own days, so postponing plans the following days again. */
    separateDays: Boolean,
    onDismiss: () -> Unit,
    onSave: (SessionEntity) -> Unit,
    onPostpone: (LocalDate) -> Unit,
    /**
     * «إعادة» for the lesson and reviews of the row as the sheet has it (a major review written here
     * counts before it is saved); empty when it is not a session to repeat.
     */
    repeatsFor: (SessionEntity) -> List<RepeatOptions> = { emptyList() },
    /** A review studied again on a day of its own, while every track keeps the plan's days: postponing moves only it. */
    extraSession: Boolean = false,
    onRepeat: (SessionEntity, RepeatOptions, RepeatWay) -> Unit = { _, _, _ -> },
    /** «تقديم» of the row as the sheet has it: its lesson or review brought to today, when it is the next one. */
    /** «قدّم» and «أخّر» for each lesson and review of the row as the sheet has it. */
    movesFor: (SessionEntity) -> List<MoveOptions> = { emptyList() },
    onMove: (SessionEntity, MoveOptions, MoveWay) -> Unit = { _, _, _ -> },
    /** «احذف من اليوم» for today's session as the sheet has it. */
    removesFor: (SessionEntity) -> List<RemoveOptions> = { emptyList() },
    onRemove: (SessionEntity, RemoveOptions) -> Unit = { _, _ -> },
) {
    val s = row.session
    var texts by remember { mutableStateOf(row.items.associate { it.item to if (it.empty) "" else it.text }) }
    var done by remember { mutableStateOf(Item.entries.associateWith { s.done(it) }) }
    var grades by remember { mutableStateOf(Item.entries.associateWith { s.score(it) }) }
    var note by remember { mutableStateOf(s.note.orEmpty()) }
    var counts by remember { mutableStateOf(Item.entries.associateWith { s.mistakes(it) to s.alerts(it) }) }
    var postponing by remember { mutableStateOf(false) }
    var repeating by remember { mutableStateOf<Item?>(null) }
    // «اختر المقطع»: passages picked by surah and ayah are stored as ranges, so they get their pages.
    var picked by remember { mutableStateOf(emptyMap<Item, IntRange>()) }
    var typing by remember { mutableStateOf(emptySet<Item>()) }
    var choosing by remember { mutableStateOf<Item?>(null) }

    fun result(): SessionEntity {
        var out = s.copy(note = note.trim().ifEmpty { null })
        for (item in row.items.filterNot { it.offDay }) {
            val text = texts[item.item].orEmpty()
            val range = picked[item.item]
            out = when (item.item) {
                Item.NEW -> if (range != null) {
                    out.copy(lessonStart = range.first, lessonEnd = range.last, newText = null)
                } else {
                    out.copy(newText = override(text, item.generated))
                }.copy(newDone = done.getValue(Item.NEW), newGrade = grades.getValue(Item.NEW))
                Item.MINOR -> if (range != null) {
                    out.copy(minorRanges = Ranges.encode(listOf(range)), minorText = null)
                } else {
                    out.copy(minorText = override(text, item.generated))
                }.copy(minorDone = done.getValue(Item.MINOR), minorGrade = grades.getValue(Item.MINOR))
                Item.MAJOR -> if (range != null) {
                    out.copy(majorStart = range.first, majorEnd = range.last, majorLead = "", majorText = null)
                } else {
                    out.copy(majorText = if (item.generated.isNotEmpty()) override(text, item.generated) else text.trim().ifEmpty { null })
                }.copy(majorDone = done.getValue(Item.MAJOR), majorGrade = grades.getValue(Item.MAJOR))
                Item.PREP -> out.copy(prepText = override(text, item.generated), prepDone = done.getValue(Item.PREP), prepGrade = grades.getValue(Item.PREP))
            }
            val (mistakes, alerts) = counts.getValue(item.item)
            out = out.withCounts(item.item, mistakes, alerts)
        }
        return out
    }
    // Only the texts change what can be repeated: the row's ticks and counts are its own.
    val repeats = remember(texts) { repeatsFor(result()) }
    val moves = remember(texts) { movesFor(result()) }
    var moving by remember { mutableStateOf<MoveOptions?>(null) }
    val removes = remember(texts) { removesFor(result()) }
    var removing by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(
                    if (row.hasDate) DateText.long(row.date) else row.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (showHijri && row.hasDate) Hint(Hijri.of(row.date).long)
            }
            row.items.filterNot { it.offDay }.forEach { item ->
                ItemEditor(
                    item = item.item,
                    text = texts[item.item].orEmpty(),
                    onText = { texts = texts + (item.item to it) },
                    done = done.getValue(item.item),
                    onDone = { done = done + (item.item to it) },
                    scale = scale,
                    score = grades.getValue(item.item),
                    onGrade = { level ->
                        grades = grades + (item.item to (level?.score ?: 0))
                        // A passing grade ticks the item; one to repeat leaves it open.
                        if (level != null) done = done + (item.item to level.passed)
                    },
                    typing = item.item in typing,
                    onChoose = { choosing = item.item },
                    onEarlier = moves.firstOrNull { it.item == item.item && it.earlier }?.let { o -> { moving = o } },
                    onLater = moves.firstOrNull { it.item == item.item && !it.earlier }?.let { o -> { moving = o } },
                    counts = if (item.item == Item.PREP) null else counts.getValue(item.item),
                    onCounts = { counts = counts + (item.item to it) },
                )
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("ملاحظة") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (repeats.isNotEmpty()) {
                // Graded to be repeated, or many mistakes: offered up front, unless its next session already goes over it.
                fun struggled(o: RepeatOptions) =
                    grades.getValue(o.item) in 1 until GradeLevel.PASS || (counts.getValue(o.item).first ?: 0) >= MANY_MISTAKES
                val possible = repeats.filter { it.possible }
                val hard = repeats.filter { struggled(it) }
                val offer = hard.filter { it.possible && !it.repeated }
                when {
                    possible.isEmpty() -> Unit
                    offer.isNotEmpty() -> Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(manyMistakes(offer), fontWeight = FontWeight.Bold)
                            offer.forEach { o ->
                                Button(onClick = { repeating = o.item }, modifier = Modifier.fillMaxWidth()) { Text("أعد ${o.noun}") }
                            }
                        }
                    }
                    else -> OutlinedButton(onClick = { repeating = possible.first().item }, modifier = Modifier.fillMaxWidth()) {
                        Text(repeatLabel(possible))
                    }
                }
                hard.filter { it.repeated }.forEach { Hint("${it.noun} ${if (it.feminine) "معادة" else "معاد"} في الجلسة الجاية.") }
                // Why one that needs it, or the only one there is, cannot be repeated.
                val cannot = hard.filter { !it.possible } + if (possible.isEmpty()) repeats.take(1) else emptyList()
                cannot.filterNot { it.repeated }.distinct().forEach { Hint("إعادة ${it.noun}: ${it.blocked}") }
            }
            if (removes.isNotEmpty()) {
                TextButton(onClick = { removing = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("احذف من اليوم", color = MaterialTheme.colorScheme.error)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (row.hasDate) {
                    OutlinedButton(onClick = { postponing = true }, modifier = Modifier.weight(1f)) { Text("تأجيل") }
                }
                Button(onClick = { onSave(result()) }, modifier = Modifier.weight(1f)) { Text("حفظ") }
            }
            if (row.hasDate) {
                Hint(
                    if (extraSession) {
                        "التأجيل ينقل هذي الجلسة بس للتاريخ اللي تختاره."
                    } else if (separateDays) {
                        "التأجيل يرتّب هذا اليوم واللي بعده من جديد ابتداءً من التاريخ اللي تختاره، وكل مسار على أيامه."
                    } else {
                        "التأجيل ينقل هذي الجلسة واللي بعدها: هذي للتاريخ اللي تختاره، والباقي على أيام الجدول."
                    },
                )
            }
        }
    }

    if (postponing) {
        PickDateDialog(
            initial = maxOf(row.date.plusDays(1), LocalDate.now()),
            onDismiss = { postponing = false },
            onPick = {
                postponing = false
                onPostpone(it)
            },
        )
    }
    if (removing) {
        RemoveDialog(
            options = removes,
            onDismiss = { removing = false },
            onPick = { option ->
                removing = false
                onRemove(result(), option)
            },
        )
    }
    moving?.let { option ->
        MoveDialog(
            option = option,
            onDismiss = { moving = null },
            onPick = { way ->
                moving = null
                onMove(result(), option, way)
            },
        )
    }
    repeating?.let { item ->
        RepeatDialog(
            options = repeats.filter { it.possible },
            initial = item,
            onDismiss = { repeating = null },
            onPick = { option, way ->
                repeating = null
                onRepeat(result(), option, way)
            },
        )
    }
    choosing?.let { item ->
        val shown = picked[item]?.let { listOf(it) } ?: RangeParser.parse(texts[item])
        PassageDialog(
            title = "اختر ${item.label}",
            initial = shown?.let { it.minOf { r -> r.first }..it.maxOf { r -> r.last } },
            onDismiss = { choosing = null },
            onWrite = {
                choosing = null
                typing = typing + item
                picked = picked - item
            },
            onPick = { range ->
                choosing = null
                typing = typing - item
                picked = picked + (item to range)
                texts = texts + (item to RangeFormatter.format(range))
            },
        )
    }
}

@Composable
private fun ItemEditor(
    item: Item,
    text: String,
    onText: (String) -> Unit,
    done: Boolean,
    onDone: (Boolean) -> Unit,
    scale: GradeScale,
    score: Int,
    onGrade: (GradeLevel?) -> Unit,
    /** Written by hand instead of picked. */
    typing: Boolean,
    onChoose: () -> Unit,
    /** «قدّم» and «أخّر», or null where the item cannot move (preparation, or no dates). */
    onEarlier: (() -> Unit)? = null,
    onLater: (() -> Unit)? = null,
    /** Mistakes and alerts («عدد الأخطاء»); null for preparation, which is not recited. */
    counts: Pair<Int?, Int?>?,
    onCounts: (Pair<Int?, Int?>) -> Unit,
) {
    val c = LocalTracks.current.of(item)
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.5.dp, c.main.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.label, style = MaterialTheme.typography.titleSmall, color = c.main, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("تم", style = MaterialTheme.typography.bodyMedium)
            Checkbox(checked = done, onCheckedChange = onDone)
        }
        if (typing) {
            OutlinedTextField(
                value = text,
                onValueChange = onText,
                placeholder = if (item == Item.MAJOR) ({ Text("مثلاً: الرحمن - الواقعة") }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = onChoose) { Text("اختر من السور والآيات") }
        } else {
            PassageField(text, onChoose)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val selected = scale.levelOf(score)
            scale.levels.forEach { level ->
                FilterChip(
                    selected = level == selected,
                    onClick = { onGrade(if (level == selected) null else level) },
                    label = { Text(level.label) },
                )
            }
        }
        if (counts != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CountStepper("أخطاء", counts.first, Modifier.weight(1f)) { onCounts(it to counts.second) }
                CountStepper("تنبيهات", counts.second, Modifier.weight(1f)) { onCounts(counts.first to it) }
            }
        }
        if (onEarlier != null || onLater != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onEarlier?.let { OutlinedButton(onClick = it, modifier = Modifier.weight(1f)) { Text("قدّم") } }
                onLater?.let { OutlinedButton(onClick = it, modifier = Modifier.weight(1f)) { Text("أخّر") } }
            }
        }
    }
}

/** «أخطاء −  2  +»: «−» at nothing records a zero, so «no mistakes» can be said too. */
@Composable
private fun CountStepper(label: String, value: Int?, modifier: Modifier, onChange: (Int?) -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange(((value ?: 0) - 1).coerceAtLeast(0)) }, enabled = (value ?: 0) > 0, modifier = Modifier.size(36.dp)) {
            Text("−", style = MaterialTheme.typography.titleMedium)
        }
        // Not counted yet: a faded 0, so it does not read as a second minus.
        Text(
            (value ?: 0).toString(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 20.dp),
            color = when {
                value == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                value > 0 -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        IconButton(onClick = { onChange((value ?: 0) + 1) }, modifier = Modifier.size(36.dp)) {
            Text("+", style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Mistakes on a lesson or review from which «إعادة» is offered up front. */
private const val MANY_MISTAKES = 5

/** «أخطاؤك كثيرة في هذا الدرس. تبغى تعيده؟», or the items with many mistakes when there are several. */
private fun manyMistakes(items: List<RepeatOptions>): String {
    val o = items.singleOrNull() ?: return "أخطاؤك كثيرة في ${items.joinToString(" و") { it.noun }}. تبغى تعيدها؟"
    return if (o.feminine) "أخطاؤك كثيرة في هذي ${o.noun}. تبغى تعيدها؟" else "أخطاؤك كثيرة في هذا ${o.noun}. تبغى تعيده؟"
}

/** «أعد الدرس», «أعد المراجعة الكبرى», or «أعد الدرس أو المراجعة» when the choice is in the dialog. */
private fun repeatLabel(items: List<RepeatOptions>): String = when {
    items.size == 1 -> "أعد ${items[0].noun}"
    items.any { it.item == Item.NEW } -> "أعد الدرس أو المراجعة"
    else -> "أعد المراجعة"
}

/** What «في الجلسة الجاية» does to [o]'s sessions. */
private fun nextSessionText(o: RepeatOptions): String {
    val finish = if (o.finishBefore != null && o.finishAfter != null) {
        " الختم يصير ${DateText.long(o.finishAfter)} بدل ${DateText.long(o.finishBefore)}."
    } else {
        ""
    }
    return when {
        o.item == Item.NEW -> "بدل الدرس الجاي، وكل درس بعده ياخذ مكان اللي بعده.$finish"
        o.main -> "بدل المراجعة الجاية، وكل مراجعة بعدها تاخذ مكان اللي بعدها.$finish"
        o.item == Item.MAJOR -> "بدل المراجعة الكبرى الجاية، وكل مراجعة بعدها تاخذ مكان اللي بعدها، والحفظ ما يتغيّر."
        else -> "مع المراجعة الصغرى الجاية، فتصير: ${o.merged}."
    }
}

/**
 * «أعد الدرس» or a review: in its next session (for a lesson or a major review, in place of the next
 * one), or on an extra day before it. [options] are the items that can be repeated, [initial] the one
 * picked first.
 */
@Composable
private fun RepeatDialog(options: List<RepeatOptions>, initial: Item, onDismiss: () -> Unit, onPick: (RepeatOptions, RepeatWay) -> Unit) {
    var item by remember { mutableStateOf(initial) }
    val o = options.firstOrNull { it.item == item } ?: options.firstOrNull() ?: return
    var way by remember(o.item) { mutableStateOf(if (o.blocked == null) RepeatWay.NEXT_SESSION else RepeatWay.EXTRA_DAY) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("أعد ${o.noun}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (options.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        options.forEach { c ->
                            FilterChip(selected = c.item == o.item, onClick = { item = c.item }, label = { Text(c.item.label) })
                        }
                    }
                }
                Hint("اللي سمّعته في هذي الجلسة ينحسب منجز وتبقى أخطاؤه.")
                if (o.blocked == null) {
                    val day = o.nextDay?.let { " ${DateText.withWeekday(it)}" }.orEmpty()
                    OptionRow("في الجلسة الجاية$day", nextSessionText(o), way == RepeatWay.NEXT_SESSION) { way = RepeatWay.NEXT_SESSION }
                } else {
                    Hint("في الجلسة الجاية: ${o.blocked}")
                }
                o.extraDay?.let { day ->
                    OptionRow(
                        "بجلسة زيادة ${DateText.withWeekday(day)}",
                        if (o.extraJoins) "مع اللي عليك ذاك اليوم، وجدولك ما يتغيّر." else "في يوم فاضي قبل الجلسة الجاية، وجدولك ما يتغيّر.",
                        way == RepeatWay.EXTRA_DAY,
                    ) { way = RepeatWay.EXTRA_DAY }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(o, way) }) { Text(if (o.feminine) "أعدها" else "أعده") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** «احذف من اليوم»: a lesson or review taken out of today's session; the sessions after it stay. */
@Composable
private fun RemoveDialog(options: List<RemoveOptions>, onDismiss: () -> Unit, onPick: (RemoveOptions) -> Unit) {
    var item by remember { mutableStateOf(options.firstOrNull()?.item) }
    val o = options.firstOrNull { it.item == item } ?: options.firstOrNull() ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("احذف ${o.noun} من اليوم") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (options.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        options.forEach { c ->
                            FilterChip(selected = c.item == o.item, onClick = { item = c.item }, label = { Text(c.item.label) })
                        }
                    }
                }
                Text(
                    if (o.item == Item.NEW) {
                        "ينشال الدرس من جلسة اليوم، والدروس بعده على حالها، فهذا المقطع ما تحفظه في الخطة."
                    } else {
                        "تنشال ${o.noun} من جلسة اليوم، واللي بعدها على حالها."
                    },
                )
                if (o.sessionGoes) Hint("ما يبقى شي في جلسة اليوم، فتنحذف.")
                Hint("اللي سجّلته عليه اليوم ينحذف معه، وتقدر تتراجع.")
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(o) }) {
                Text(if (o.feminine) "احذفها" else "احذفه", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/**
 * «قدّم» or «أخّر» a lesson or review: to the day just before or after, or by the plan, which then moves
 * a session with it.
 */
@Composable
private fun MoveDialog(option: MoveOptions, onDismiss: () -> Unit, onPick: (MoveWay) -> Unit) {
    val o = option
    var way by remember { mutableStateOf(if (o.dayBlocked == null) MoveWay.DAY else MoveWay.PLAN) }
    val verb = when {
        o.earlier && o.feminine -> "قدّمها"
        o.earlier -> "قدّمه"
        o.feminine -> "أخّرها"
        else -> "أخّره"
    }
    val each = when {
        o.item == Item.NEW -> "درس"
        o.main -> "مراجعة"
        else -> o.noun.removePrefix("ال").replace(" ال", " ")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${if (o.earlier) "قدّم" else "أخّر"} ${o.noun}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (o.dayBlocked == null) {
                    OptionRow(
                        "${if (o.earlier) "لليوم اللي قبله" else "لليوم اللي بعده"}، ${DateText.withWeekday(o.day)}",
                        "بس ${o.noun} ${if (o.feminine) "تنتقل" else "ينتقل"}، وباقي الخطة على حالها.",
                        way == MoveWay.DAY,
                    ) { way = MoveWay.DAY }
                } else {
                    Hint(o.dayBlocked)
                }
                if (o.planBlocked == null && o.planDay != null) {
                    val finish = if (o.finishBefore != null && o.finishAfter != null && o.finishBefore != o.finishAfter) {
                        " الختم يصير ${DateText.long(o.finishAfter)} بدل ${DateText.long(o.finishBefore)}."
                    } else {
                        ""
                    }
                    OptionRow(
                        "حسب الخطة، ${DateText.withWeekday(o.planDay)}",
                        if (o.earlier) {
                            "وكل $each بعده ياخذ مكان اللي قبله، فالخطة تتقدّم جلسة.$finish"
                        } else {
                            "${if (o.feminine) "تاخذ" else "ياخذ"} مكان اللي بعده، وكل $each بعده يتأخر جلسة.$finish"
                        },
                        way == MoveWay.PLAN,
                    ) { way = MoveWay.PLAN }
                } else {
                    Hint("حسب الخطة: ${o.planBlocked}")
                }
            }
        },
        confirmButton = {
            val possible = if (way == MoveWay.DAY) o.dayBlocked == null else o.planBlocked == null && o.planDay != null
            TextButton(onClick = { onPick(way) }, enabled = possible) { Text(verb) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** The passage of a lesson or review, tapped to pick it by surah and ayah, with its pages under it. */
@Composable
private fun PassageField(text: String, onClick: () -> Unit) {
    val pages = RangeParser.parse(text)?.let { ranges ->
        ranges.joinToString("، ") { RangeFormatter.pageLabel(it, halves = false) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text.ifBlank { "اختر المقطع" },
                style = MaterialTheme.typography.bodyLarge,
                color = if (text.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            if (pages != null) Hint(pages)
        }
        Text("تغيير", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * «اختر المقطع»: from a surah and ayah to a surah and ayah, with the passage and its pages as it
 * reads. [onWrite] goes back to writing it by hand.
 */
@Composable
private fun PassageDialog(title: String, initial: IntRange?, onDismiss: () -> Unit, onWrite: () -> Unit, onPick: (IntRange) -> Unit) {
    val start = initial?.first ?: Quran.surahRange(1).first
    val end = initial?.last ?: Quran.surahRange(1).last
    var s1 by remember { mutableStateOf(Quran.surahOf(start)) }
    var a1 by remember { mutableStateOf(Quran.ayahOf(start)) }
    var s2 by remember { mutableStateOf(Quran.surahOf(end)) }
    var a2 by remember { mutableStateOf(Quran.ayahOf(end)) }
    var picking by remember { mutableStateOf<String?>(null) }
    val x = Quran.index(s1, a1)
    val y = Quran.index(s2, a2)
    val range = minOf(x, y)..maxOf(x, y)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("من")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SurahButton(s1, Modifier.weight(1f)) { picking = "s1" }
                    OutlinedButton(onClick = { picking = "a1" }) { Text("آية $a1") }
                }
                Text("إلى")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SurahButton(s2, Modifier.weight(1f)) { picking = "s2" }
                    OutlinedButton(onClick = { picking = "a2" }) { Text("آية $a2") }
                }
                Text(RangeFormatter.format(range), fontWeight = FontWeight.Bold)
                Hint(RangeFormatter.pageLabel(range, halves = false))
                TextButton(onClick = onWrite) { Text("أكتبه بنفسي") }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(range) }) { Text("تم") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
    when (val which = picking) {
        "s1", "s2" -> SurahPickerDialog(
            title = if (which == "s1") "من سورة" else "إلى سورة",
            onDismiss = { picking = null },
            onPick = { n ->
                if (which == "s1") {
                    s1 = n
                    a1 = 1
                    if (s2 < n) {
                        s2 = n
                        a2 = Quran.ayahCount(n)
                    }
                } else {
                    s2 = n
                    a2 = Quran.ayahCount(n)
                    if (s1 > n) {
                        s1 = n
                        a1 = 1
                    }
                }
                picking = null
            },
        )
        "a1", "a2" -> AyahPickerDialog(
            title = if (which == "a1") "من آية" else "إلى آية",
            count = Quran.ayahCount(if (which == "a1") s1 else s2),
            current = if (which == "a1") a1 else a2,
            onDismiss = { picking = null },
            onPick = { n ->
                if (which == "a1") a1 = n else a2 = n
                picking = null
            },
        )
    }
}

/** Ayah numbers of a surah to tap. */
@Composable
private fun AyahPickerDialog(title: String, count: Int, current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyVerticalGrid(columns = GridCells.Fixed(5), modifier = Modifier.heightIn(max = 400.dp)) {
                items((1..count).toList()) { n ->
                    Box(
                        Modifier
                            .padding(3.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (n == current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            .clickable { onPick(n) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("$n") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
fun StatsSheet(
    state: TableState,
    onCertificate: (Achievement) -> Unit,
    onOpenRow: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val stats = state.stats ?: return
    val settings = state.settings ?: return
    val averageGrade = state.averageGrade
    val word = if (settings.includeNew) "المحفوظة" else "المراجعة"
    val today = remember { LocalDate.now() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Text("الإحصائيات", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            StatLine("الجلسات المنجزة", "${stats.done} من ${stats.total}")
            if (settings.includeNew) StatLine("الآيات $word", stats.ayahs.toString())
            StatLine("الأوجه $word", String.format(Locale.US, "%.1f", stats.pages))
            StatLine("الحروف $word", String.format(Locale.US, "%,d", stats.letters))
            averageGrade?.let { StatLine(if (settings.includeNew) "متوسط تقييم الحفظ" else "متوسط تقييم المراجعة", it.label) }
            if (settings.hasDates) {
                StatLine("سلسلة الالتزام الحالية", stats.currentStreak.toString())
                StatLine("أطول سلسلة", stats.bestStreak.toString())
            }
            if (stats.isComplete) {
                StatLine("الختم", "اكتملت الخطة")
            } else {
                if (settings.hasDates) {
                    StatLine("الختم المتوقع حسب الجدول", stats.scheduledFinish?.let { DateText.long(it) } ?: "—")
                }
                StatLine("الختم المتوقع حسب سرعتك", stats.paceFinish?.let { DateText.long(it) } ?: "يظهر بعد 3 جلسات منجزة")
            }
            state.facts?.takeIf { it.calendar != null }?.let { facts ->
                SheetHeading("تقويم الالتزام")
                DaysCalendar(facts, today)
            }
            val achievements = achievementsOf(state)
            SheetHeading("الإنجازات")
            if (achievements.isEmpty()) {
                Hint("لما تكمل حفظ جزء كامل أو تكمل الخطة، تطلع هنا وتقدر تطبع شهادتها.")
            }
            achievements.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            when (a) {
                                Achievement.Whole -> if (settings.includeNew) "🎉 الخطة كاملة" else "🎉 المراجعة كاملة"
                                is Achievement.Juz -> "🌙 ${com.sallo.hifz.print.Certificate.juz(a.done.juz)}"
                            },
                            fontWeight = FontWeight.Bold,
                        )
                        val date = when (a) {
                            Achievement.Whole -> state.facts?.stats?.filter { it.done }?.maxOfOrNull { it.date }
                            is Achievement.Juz -> a.done.date
                        }
                        date?.let { Hint(DateText.long(it)) }
                    }
                    TextButton(onClick = { onCertificate(a) }) { Text("شهادة") }
                }
            }
            val mistakes = state.facts?.mistakes.orEmpty()
            if (mistakes.isNotEmpty()) {
                SheetHeading("الأخطاء")
                Overviews.average(mistakes)?.let { StatLine("متوسط الأخطاء في التسميع", String.format(Locale.US, "%.1f", it)) }
                StatLine("التسميعات المسجّلة", mistakes.sumOf { it.items }.toString())
                val top = Overviews.topMistakes(mistakes)
                if (top.isNotEmpty()) {
                    Text("أكثر الدروس أخطاءً", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    top.forEach { m ->
                        val index = state.rows.indexOfFirst { it.session.idx == m.idx }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = index >= 0) { onOpenRow(index) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.lesson, fontWeight = FontWeight.Bold)
                                Hint(DateText.withWeekday(m.date))
                            }
                            Text(Plurals.mistakes(m.mistakes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.Bold)
    }
    HorizontalDivider()
}
