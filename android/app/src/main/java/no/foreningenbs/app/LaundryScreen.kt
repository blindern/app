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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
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
    var rooms by remember { mutableStateOf<List<LaundryRoom>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Slot?>(null) }
    var top by remember { mutableStateOf(ListTop(Clock.now().hour, 0)) }
    val room = rooms?.find { it.id == roomId }

    suspend fun load() {
        failed = !AppModel.attempt(context, silent = true) { rooms = Api.laundry() }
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
                DayStrip(today, pager.targetPage) { scope.launch { pager.animateScrollToPage(it) } }
                Dim("Prøveversjon: Bestillingene er ikke ekte ennå.", Modifier.padding(bottom = 10.dp))
            }
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = DAYS) { page ->
                val date = today.plusDays(page.toLong()).toString()
                SlotList(room, room?.slots.orEmpty().filter { it.start.startsWith(date) }, failed, pager.currentPage == page, top, { top = it }) {
                    selected = it
                }
            }
        }
    }
    val slot = selected?.let { old -> room?.slots?.find { it.start == old.start } ?: old }
    if (slot != null && room != null) BookingSheet(room, slot, today, { selected = null }) { load() }
}

/** The hour at the top of the list, and how far into it. The same for all days and rooms. */
private data class ListTop(val hour: Int, val offset: Int)

@Composable
private fun SlotList(
    room: LaundryRoom?, slots: List<Slot>, failed: Boolean, isShown: Boolean,
    top: ListTop, scrolled: (ListTop) -> Unit, open: (Slot) -> Unit,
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
            else -> itemsIndexed(slots, { _, slot -> slot.start }) { index, slot ->
                CardItem(index, slots.lastIndex) { SlotRow(room, slot) { open(slot) } }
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

@Composable
private fun SlotRow(room: LaundryRoom, slot: Slot, open: () -> Unit) {
    val mine = slot.mine
    Row(
        Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(slot.time.clock, fontWeight = FontWeight.SemiBold)
            Dim(
                when {
                    mine != null && mine.dryers > 0 -> "Din, tørk ${slot.time.plusHours(1).clock}"
                    mine != null -> "Din"
                    slot.unclaimed == 1 -> "1 maskin er ikke tatt i bruk"
                    slot.unclaimed > 1 -> "${slot.unclaimed} maskiner er ikke tatt i bruk"
                    // Nothing more can be started after ten past.
                    slot.free == 0 -> if (Clock.now() >= slot.time.plusMinutes(10)) "I gang" else "Fullt"
                    slot.free == 1 -> "1 ledig"
                    else -> "${slot.free} ledige"
                },
            )
        }
        if (slot.unclaimed > 0 && mine == null) {
            Button(open) { Text("Kapre") }
        } else {
            Dots(room.washers, mine?.machines ?: 0, slot.free)
        }
    }
}

@Composable
private fun Dots(count: Int, mine: Int, free: Int) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    val primary = MaterialTheme.colorScheme.primary
    val taken = MaterialTheme.colorScheme.surfaceContainerHighest
    repeat(count) { index ->
        val isMine = index < mine
        val isFree = index >= count - free
        Box(
            Modifier.size(15.dp).clip(CircleShape)
                .background(if (isMine) primary else if (isFree) Color.Transparent else taken)
                .border(2.dp, if (isMine || isFree) primary else taken, CircleShape),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookingSheet(room: LaundryRoom, slot: Slot, today: LocalDate, close: () -> Unit, changed: suspend () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mine = slot.mine
    val available = slot.free + (mine?.machines ?: 0)
    // Machines in use can't be given back.
    val options = (if (mine?.checkedIn == true) mine.machines else 1)..available
    var count by remember { mutableIntStateOf(mine?.machines ?: 1) }
    var working by remember { mutableStateOf(false) }
    val start = slot.time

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
                Dim("${room.name}, $available av ${room.washers} ledige")
            }
            if (slot.free > 0 || mine != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in 1..room.washers) {
                        val colors = MaterialTheme.colorScheme
                        Box(
                            Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(16.dp))
                                .alpha(if (option in options) 1f else 0.35f)
                                .background(if (option == count) colors.primary else colors.primaryContainer)
                                .selectable(option == count, option in options, Role.RadioButton) { count = option }
                                .semantics { contentDescription = machines(option) },
                            Alignment.Center,
                        ) {
                            Text(
                                option.toString(), style = MaterialTheme.typography.titleLarge,
                                color = if (option == count) colors.onPrimary else colors.onSurface,
                            )
                        }
                    }
                }
                val dryers = minOf(count, slot.dryers)
                val dryingHour = "${start.plusHours(1).clock}–${start.plusHours(2).clock}"
                val drying = when {
                    start.hour == 23 -> "Vaskeriet stenger 00.00, så tørk følger ikke med."
                    dryers == 0 -> "Det er ingen tørketromler igjen til denne timen."
                    dryers < count -> "Bare ${if (dryers == 1) "1 tørketrommel" else "$dryers tørketromler"} $dryingHour følger med."
                    else -> "Tørk $dryingHour følger med."
                }
                Dim("$drying Start maskinen innen ${start.plusMinutes(10).clock}. Etter ${start.plusMinutes(5).clock} kan andre kapre den.")
                if (count != mine?.machines) {
                    val verb = if (mine != null) "Endre til" else if (slot.unclaimed > 0) "Kapre" else "Bestill"
                    Button(
                        { run { AppModel.book(context, "${room.id}/${slot.start}", count) } },
                        Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !working,
                    ) { Text("$verb ${machines(count)}") }
                }
                if (mine != null && !mine.checkedIn) FilledTonalButton(
                    { run { AppModel.release(context, mine.id) } },
                    Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !working, colors = quietButton(),
                ) { Text("Gi fra meg tiden") }
            }
            if (slot.bookings.isNotEmpty()) Column {
                Text(
                    "Bestilt av", Modifier.padding(bottom = 6.dp),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
                for (booking in slot.bookings) {
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Text(booking.name, Modifier.weight(1f))
                        val unused = if (slot.unclaimed > 0 && !booking.checkedIn) ", ikke tatt i bruk" else ""
                        Dim(machines(booking.machines) + unused)
                    }
                }
            }
        }
    }
}
