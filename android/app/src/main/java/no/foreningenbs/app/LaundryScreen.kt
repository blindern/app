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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
import kotlinx.coroutines.launch

@Composable
fun LaundryScreen(modifier: Modifier) {
    val context = LocalContext.current
    val today = rememberNow().toLocalDate()
    var date by remember(today) { mutableStateOf(today) }
    var roomId by remember { mutableStateOf(Store.prefs.getString("laundryRoom", null) ?: "nordfloy") }
    var shown by remember(AppModel.isLoggedIn) { mutableStateOf<Schedule?>(null) }
    var failed by remember(date) { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Slot?>(null) }
    val list = rememberLazyListState()
    val position = remember { HourPosition(list) }
    val room = shown?.room(roomId)
    val isCurrent = shown?.date == date

    suspend fun load() {
        val day = date
        val done = AppModel.attempt(context, silent = true) {
            val rooms = Api.laundry(day)
            if (day == date) {
                val isNewDay = shown?.date != day
                shown = Schedule(day, rooms)
                if (isNewDay) position.restore(shown?.room(roomId)?.slots.orEmpty())
            }
        }
        if (day == date) failed = !done
    }

    fun keepHour(change: () -> Unit) {
        if (shown?.date == date) position.save(shown?.room(roomId)?.slots.orEmpty())
        change()
        if (shown?.date == date) position.restore(shown?.room(roomId)?.slots.orEmpty())
    }

    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(date, AppModel.isLoggedIn) {
        if (AppModel.isLoggedIn) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                load()
                delay(20_000)
            }
        }
    }

    Refreshable(modifier, { if (AppModel.isLoggedIn) load() }) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
                ScreenTitle("Vaskeri")
                if (!AppModel.isLoggedIn) {
                    LoginPrompt("Vasketider", "Logg inn for å se ledige maskiner og bestille.")
                    return@Column
                }
                val names = mapOf("vestfloy" to "Vestfløy", "nordfloy" to "Nordfløy")
                Choice(names.keys.toList(), roomId, names::getValue) {
                    keepHour { roomId = it }
                    Store.prefs.edit { putString("laundryRoom", it) }
                }
                DayStrip(today, date) { keepHour { date = it } }
                Dim("Prøveversjon: Bestillingene er ikke ekte ennå.", Modifier.padding(bottom = 10.dp))
            }
            if (AppModel.isLoggedIn) LazyColumn(
                Modifier.fillMaxSize().alpha(if (isCurrent || failed) 1f else 0.5f), list,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            ) {
                when {
                    failed && !isCurrent -> item { Notice("Får ikke hentet vasketidene", "Dra ned for å prøve igjen.") }
                    room == null -> item { Loading() }
                    room.slots.isEmpty() -> item { Notice("Ingen tider å bestille", "Velg en annen dag.") }
                    else -> itemsIndexed(room.slots, { _, slot -> slot.time.hour }) { index, slot ->
                        val top = if (index == 0) 20.dp else 0.dp
                        val bottom = if (index == room.slots.lastIndex) 20.dp else 0.dp
                        Column(
                            Modifier.clip(RoundedCornerShape(top, top, bottom, bottom))
                                .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp),
                        ) {
                            if (index > 0) HorizontalDivider()
                            SlotRow(room, slot, isCurrent) { selected = slot }
                        }
                    }
                }
            }
        }
    }
    val slot = selected
    if (slot != null && room != null) BookingSheet(room, slot, today, { selected = null }) { load() }
}

private class Schedule(val date: LocalDate, private val rooms: List<LaundryRoom>) {
    fun room(id: String) = rooms.find { it.id == id }
}

/** Keeps the same hour at the top when the room or day changes, as some days start later or end earlier. */
private class HourPosition(private val list: LazyListState) {
    private var hour: Int? = null
    private var offset = 0

    fun save(slots: List<Slot>) {
        val top = slots.getOrNull(list.firstVisibleItemIndex)?.time?.hour ?: return
        val wanted = hour
        // This day doesn't reach the hour, so keep it for the next one.
        if (wanted != null && (wanted < top && !list.canScrollBackward || wanted > top && !list.canScrollForward)) return
        hour = top
        offset = list.firstVisibleItemScrollOffset
    }

    fun restore(slots: List<Slot>) {
        val wanted = hour ?: return
        val index = slots.indexOfFirst { it.time.hour >= wanted }
        when {
            slots.isEmpty() -> return
            index < 0 -> list.requestScrollToItem(slots.lastIndex)
            else -> list.requestScrollToItem(index, if (slots[index].time.hour == wanted) offset else 0)
        }
    }
}

@Composable
private fun DayStrip(today: LocalDate, date: LocalDate, select: (LocalDate) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        for (offset in 0L..7L) {
            val day = today.plusDays(offset)
            val isSelected = day == date
            val colors = MaterialTheme.colorScheme
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (isSelected) colors.onSurface else Color.Transparent)
                    .selectable(isSelected, role = Role.Tab) { select(day) }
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
private fun SlotRow(room: LaundryRoom, slot: Slot, isCurrent: Boolean, open: () -> Unit) {
    val mine = slot.mine
    val isOpen = slot.free > 0 || mine != null
    Row(
        Modifier.fillMaxWidth().clickable(isOpen && isCurrent, onClick = open).heightIn(min = 64.dp).alpha(if (isOpen) 1f else 0.5f),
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
                    slot.free == 0 -> "Fullt"
                    slot.free == 1 -> "1 ledig"
                    else -> "${slot.free} ledige"
                },
            )
        }
        if (slot.unclaimed > 0 && mine == null) {
            Button(open, enabled = isCurrent) { Text("Kapre") }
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
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(), Arrangement.spacedBy(16.dp)) {
            Column {
                Text(
                    "${start.toLocalDate().relativeTo(today).capitalized()} ${start.clock}–${start.plusHours(1).clock}",
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                )
                Dim("${room.name}, $available av ${room.washers} ledige")
            }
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
    }
}
