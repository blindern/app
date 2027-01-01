package no.foreningenbs.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

private const val DAYS = 8

@Composable
fun LaundryScreen(modifier: Modifier) {
    if (!AppModel.isLoggedIn) {
        LoginScreen(modifier, Tab.Laundry, "Bestill vasketid", "Logg inn for å se ledige maskiner og bestille.")
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = rememberNow().toLocalDate()
    val pager = key(today) { rememberPagerState { DAYS } }
    var roomId by remember { mutableStateOf(Store.prefs.getString("laundryRoom", null) ?: "nordfloy") }
    var laundry by remember { mutableStateOf<Laundry?>(null) }
    var failed by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Selection?>(null) }
    var top by remember { mutableStateOf(ListTop(Clock.now().hour, 0)) }
    val room = laundry?.rooms?.find { it.id == roomId }

    suspend fun load() {
        failed = !AppModel.attempt(context, silent = true) { laundry = Api.laundry() }
    }

    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                load()
                delay(20_000)
            }
        }
    }

    Refreshable(modifier, { load() }) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
                ScreenTitle("Vaskeri")
                val names = mapOf("vestfloy" to "Vestfløy", "nordfloy" to "Nordfløy")
                Choice(names.keys.toList(), roomId, names::getValue) {
                    roomId = it
                    Store.prefs.edit { putString("laundryRoom", it) }
                }
                laundry?.notice?.let {
                    Text(
                        it, Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(Sun)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        color = Roof, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    )
                }
                DayStrip(today, pager.targetPage) { scope.launch { pager.animateScrollToPage(it) } }
                if (room != null) MachineHeader(room.washers)
            }
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = DAYS) { page ->
                val date = today.plusDays(page.toLong()).toString()
                SlotList(room, room?.slots.orEmpty().filter { it.start.startsWith(date) }, failed, pager.currentPage == page, top, { top = it }) {
                    selected = it
                }
            }
        }
    }
    selected?.let { (start, machines) ->
        val slot = room?.slots?.find { it.start == start }
        if (slot != null) BookingSheet(room, slot, machines, today, { selected = null }) { load() }
    }
}

/** An hour, and the machines to begin with there. */
private data class Selection(val start: String, val machines: List<Int>)

/** The hour at the top of the list, and how far into it. The same for all days and rooms. */
private data class ListTop(val hour: Int, val offset: Int)

@Composable
private fun SlotList(
    room: LaundryRoom?, slots: List<Slot>, failed: Boolean, isShown: Boolean,
    top: ListTop, scrolled: (ListTop) -> Unit, open: (Selection) -> Unit,
) {
    val list = rememberLazyListState()
    val hours by rememberUpdatedState(slots.map { it.time.hour })
    val save by rememberUpdatedState {
        hours.getOrNull(list.firstVisibleItemIndex)?.let { scrolled(ListTop(it, list.firstVisibleItemScrollOffset)) }
    }

    if (isShown) DisposableEffect(list) {
        // The list can still be moving when another day is picked.
        onDispose { if (list.isScrollInProgress) save() }
    }
    if (isShown) LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.drop(1).filter { !it }.collect { save() }
    }
    // Some days start later or end earlier, and then show the closest hour.
    LaunchedEffect(top, hours) {
        val index = hours.indexOfFirst { it >= top.hour }
        when {
            hours.isEmpty() -> {}
            index < 0 -> list.requestScrollToItem(hours.lastIndex)
            else -> list.requestScrollToItem(index, if (hours[index] == top.hour) top.offset else 0)
        }
    }
    LazyColumn(
        // Screen readers must not wander into the other days.
        Modifier.fillMaxSize().then(if (isShown) Modifier else Modifier.clearAndSetSemantics {}), list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
    ) {
        when {
            room == null -> item { if (failed) Notice("Får ikke hentet vasketidene", "Dra ned for å prøve igjen.") else Loading() }
            slots.isEmpty() -> item { Notice("Ingen tider å bestille", "Velg en annen dag.") }
            else -> {
                itemsIndexed(slots, { _, slot -> slot.start }) { index, slot ->
                    SlotRow(room, slot, index == 0, index == slots.lastIndex) { open(Selection(slot.start, it)) }
                }
                item { Faults(room) }
            }
        }
    }
}

@Composable
private fun DayStrip(today: LocalDate, selected: Int, select: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        for (page in 0..<DAYS) {
            val day = today.plusDays(page.toLong())
            val isSelected = page == selected
            val colors = MaterialTheme.colorScheme
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (isSelected) colors.onSurface else Color.Transparent)
                    .selectable(isSelected, role = Role.Tab) { select(page) }
                    .semantics { contentDescription = day.text("EEEE d. MMMM") }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val color = if (isSelected) colors.surface else colors.onSurface
                Text(day.weekday, color = color.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
                Text(day.dayOfMonth.toString(), color = color, fontWeight = FontWeight.SemiBold)
            }
        }
    }

/** The hour, and then one column for each machine. A cell can cover several of them. */
@Composable
private fun MachineColumns(spans: List<Int>, modifier: Modifier, hourAndCells: @Composable () -> Unit) {
    val density = LocalDensity.current
    // The columns can't grow with the text.
    val limited = Density(density.density, density.fontScale.coerceAtMost(1.2f))
    Layout({ CompositionLocalProvider(LocalDensity provides limited, hourAndCells) }, modifier.padding(horizontal = 10.dp)) { measurables, constraints ->
        val gap = 4.dp.toPx()
        val cellsStart = 54.dp.toPx() + gap
        val column = (constraints.maxWidth - cellsStart + gap) / spans.sum()
        val edges = spans.runningFold(cellsStart) { x, span -> x + column * span }
        val starts = listOf(0f) + edges.dropLast(1)
        val ends = listOf(cellsStart) + edges.drop(1)
        val placeables = measurables.mapIndexed { i, cell -> cell.measure(constraints.copy(0, (ends[i] - starts[i] - gap).roundToInt())) }
        val height = placeables.maxOf { it.height }
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { i, cell -> cell.place(starts[i].roundToInt(), (height - cell.height) / 2) }
        }
    }
}

@Composable
private fun MachineHeader(washers: List<Machine>) =
    MachineColumns(washers.map { 1 }, Modifier.padding(bottom = 6.dp).clearAndSetSemantics {}) {
        val colors = MaterialTheme.colorScheme
        Text("Maskin", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        for (washer in washers) Text(
            washer.number.toString(), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
            color = if (washer.fault == null) colors.onSurfaceVariant else colors.primary,
            textDecoration = if (washer.fault == null) null else TextDecoration.LineThrough,
        )
    }

@Composable
private fun Faults(room: LaundryRoom) = Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
    val faults = room.washers.map { "Vaskemaskin" to it } + room.dryers.map { "Tørketrommel" to it }
    for ((kind, machine) in faults) machine.fault?.let { note ->
        Text(
            "$kind ${machine.number} er ute av drift" + if (note.isEmpty()) "" else ": $note",
            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The same person on machines next to each other is one wide cell. */
private class Cell(val first: Int, val booking: SlotBooking?, val isBroken: Boolean, var span: Int = 1) {
    val isFree get() = booking == null && !isBroken
    val text
        get() = when {
            booking == null -> ""
            booking.mine -> "Deg"
            span == 1 -> booking.name.substringBefore(' ')
            else -> booking.name
        }
    val state get() = if (booking == null) if (isBroken) "ute av drift" else "ledig" else if (booking.mine) "din" else booking.name
}

private fun cells(room: LaundryRoom, slot: Slot) = buildList<Cell> {
    for (washer in room.washers) {
        val booking = slot.bookings.find { it.machine == washer.number }
        val last = lastOrNull()
        if (booking != null && last?.booking?.name == booking.name && last.booking.mine == booking.mine) last.span++
        else add(Cell(washer.number, booking, washer.fault != null))
    }
}

@Composable
private fun SlotRow(room: LaundryRoom, slot: Slot, isFirst: Boolean, isLast: Boolean, open: (List<Int>) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val top = if (isFirst) 20.dp else 0.dp
    val bottom = if (isLast) 20.dp else 0.dp
    val cells = cells(room, slot)
    MachineColumns(
        cells.map { it.span },
        Modifier.clip(RoundedCornerShape(top, top, bottom, bottom)).background(colors.surfaceContainer)
            .padding(top = top / 3, bottom = bottom / 3).alpha(if (slot.open) 1f else 0.6f),
    ) {
        Box(
            Modifier.fillMaxWidth().height(48.dp).clickable { open(if (slot.open) room.available(slot) else slot.mine) }
                .semantics { contentDescription = "${slot.hours}, hele timen" },
            Alignment.CenterStart,
        ) { Text(slot.hours, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        for (cell in cells) {
            val isMine = cell.booking?.mine == true
            val shape = RoundedCornerShape(9.dp)
            val fill = when {
                isMine -> colors.primary
                cell.booking != null -> colors.surfaceContainerHighest
                cell.isBroken -> colors.surfaceContainerHighest.copy(alpha = 0.35f)
                else -> Color.Transparent
            }
            val machines = ranges((cell.first..<cell.first + cell.span).toList())
            Box(
                Modifier.fillMaxWidth().height(48.dp).padding(vertical = 2.dp).clip(shape).background(fill)
                    .then(if (cell.isFree) Modifier.border(1.5.dp, colors.surfaceContainerHighest, shape) else Modifier)
                    .clickable(cell.isFree || cell.booking != null) {
                        open(if (cell.isFree && slot.open) slot.mine + cell.first else slot.mine)
                    }
                    .semantics { contentDescription = "${slot.hours}, maskin $machines, ${cell.state}" },
                Alignment.Center,
            ) {
                Text(
                    cell.text, Modifier.padding(horizontal = 3.dp).clearAndSetSemantics {}, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (isMine) colors.onPrimary else colors.onSurface, style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isMine) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookingSheet(
    room: LaundryRoom, slot: Slot, machines: List<Int>, today: LocalDate, close: () -> Unit, changed: suspend () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(machines) }
    var working by remember { mutableStateOf(false) }
    val start = slot.time
    val mine = slot.mine
    val available = room.available(slot)
    // Someone else may have taken a machine after it was picked.
    val picked = selected.filter { it in available }.sorted()

    fun run(change: suspend () -> Unit) {
        working = true
        scope.launch {
            change()
            changed()
            close()
        }
    }

    ModalBottomSheet(close) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text(
                    "${start.toLocalDate().relativeTo(today).capitalized()} ${start.clock}–${start.plusHours(1).clock}",
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                )
                Dim(room.name)
            }
            if (slot.open && available.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (machine in room.washers.map { it.number }) {
                        val colors = MaterialTheme.colorScheme
                        val isPicked = machine in picked
                        val isAvailable = machine in available
                        Box(
                            Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(16.dp))
                                .alpha(if (isAvailable) 1f else 0.35f)
                                .background(if (isPicked) colors.primary else colors.primaryContainer)
                                .toggleable(isPicked, isAvailable, Role.Checkbox) {
                                    selected = if (it) picked + machine else picked - machine
                                }
                                .semantics { contentDescription = "Maskin $machine" },
                            Alignment.Center,
                        ) {
                            Text(
                                machine.toString(), style = MaterialTheme.typography.titleLarge,
                                color = if (isPicked) colors.onPrimary else colors.onSurface,
                            )
                        }
                    }
                }
                val drying = if (start.hour == 23) "Vaskeriet stenger 00.00, så tørk følger ikke med."
                else "Tørketromlene er dine ${start.plusHours(1).clock}–${start.plusHours(2).clock}."
                Dim(
                    if (picked.isEmpty()) "Trykk på de ledige maskinene du vil ha."
                    else "$drying Start maskinene innen ${start.plusMinutes(10).clock}.",
                )
                val broken = room.washers.filter { it.fault != null && it.number in mine }.map { it.number }
                if (broken.isNotEmpty()) Text("Maskin ${ranges(broken)} er ute av drift.", color = MaterialTheme.colorScheme.primary)
                if (picked.isNotEmpty() && picked != mine) Button(
                    { run { AppModel.book(context, "${room.id}/${slot.start}", picked) } },
                    Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !working,
                ) { Text(if (mine.isEmpty()) "Bestill ${machines(picked.size)}" else "Endre til maskin ${ranges(picked)}") }
                if (mine.isNotEmpty()) FilledTonalButton(
                    { run { AppModel.release(context, "${room.id}/${slot.start}") } },
                    Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !working, colors = quietButton(),
                ) { Text("Gi fra meg tiden") }
            }
            if (slot.bookings.isNotEmpty()) Column {
                Text(
                    "Bestilt av", Modifier.padding(bottom = 6.dp),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
                for ((name, own) in slot.bookings.groupBy { it.name }) {
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f))
                        Dim("Maskin ${ranges(own.map { it.machine })}")
                    }
                }
            } else if (!slot.open) Dim("Ingen har bestilt.")
        }
    }
}
