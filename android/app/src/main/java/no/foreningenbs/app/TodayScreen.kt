package no.foreningenbs.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import kotlinx.coroutines.launch

@Composable
fun TodayScreen(modifier: Modifier, openHours: () -> Unit, openSettings: () -> Unit) {
    val now = rememberNow()
    val context = LocalContext.current
    val plan = AppModel.plan
    Refreshable(modifier, { AppModel.refresh(context) }) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ScreenTitle(now.toLocalDate().text("EEEE d. MMMM").capitalized()) {
                    IconButton(openSettings) { Icon(painterResource(R.drawable.ic_settings), "Innstillinger") }
                }
            }
            item {
                val kitchen = plan?.kitchen(now)
                when {
                    kitchen != null -> KitchenCard(kitchen, now, openHours.takeIf { plan.hours.isNotEmpty() })
                    AppModel.offline -> Notice("Får ikke hentet menyen", "Dra ned for å prøve igjen.")
                    else -> Loading()
                }
            }
            items(AppModel.bookings.filter { !it.isDone(now) }, key = { it.id }) { BookingCard(it, now) }
            val events = plan?.events(now).orEmpty().take(3)
            if (events.isNotEmpty()) item {
                CardColumn {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val color = MaterialTheme.colorScheme.primary
                            Icon(painterResource(R.drawable.ic_celebration), null, Modifier.padding(end = 8.dp).size(20.dp), color)
                            Text("Arrangementer", color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        for (event in events) Column {
                            Dim(event.at(now))
                            Text(event.title, fontWeight = FontWeight.Medium)
                            event.place?.let { Dim(it) }
                        }
                    }
                }
            }
            item { LinksCard() }
        }
    }
}

@Composable
private fun KitchenCard(kitchen: Kitchen, now: LocalDateTime, openHours: (() -> Unit)?) = CardColumn(color = Sun) {
    CompositionLocalProvider(LocalContentColor provides Roof) {
        Text(kitchen.label)
        Text(kitchen.dish, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif)
        if (kitchen.detail.isNotEmpty()) Text(kitchen.detail)
        Text(kitchen.status, Modifier.padding(top = 6.dp))
        if (kitchen.today.meals.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            DayBar(kitchen.today, now)
        }
        for (meal in kitchen.today.meals.filter { !it.isInHall }) {
            Text("${meal.name} ${meal.hours}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
        if (openHours != null) Row(
            Modifier.clickable(onClick = openHours).heightIn(min = 48.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Vanlige åpningstider", fontWeight = FontWeight.SemiBold)
            Icon(painterResource(R.drawable.ic_chevron_right), null)
        }
    }
}

@Composable
private fun BookingCard(booking: Booking, now: LocalDateTime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asks by remember { mutableStateOf(false) }
    val start = booking.time
    CardColumn {
        Text(
            when {
                now >= start.plusHours(1) -> "Tørk nå, til ${start.plusHours(2).clock}"
                now >= start && booking.checkedIn -> "Vasker nå, til ${start.plusHours(1).clock}"
                now >= start -> "Vasketiden din er nå"
                else -> "Vasketid ${start.toLocalDate().relativeTo(now.toLocalDate())} ${start.clock}"
            },
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
        val dryers = when (booking.dryers) {
            0 -> "Ingen tørketrommel"
            1 -> "1 tørketrommel fra ${start.plusHours(1).clock}"
            else -> "${booking.dryers} tørketromler fra ${start.plusHours(1).clock}"
        }
        Dim("${booking.roomName}, ${machines(booking.machines)}. $dryers")
        if (booking.canCheckIn(now)) {
            Button(
                { scope.launch { AppModel.checkIn(context, booking.id) } },
                Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp),
            ) { Text("Jeg er her") }
        }
        if (!booking.checkedIn) {
            FilledTonalButton(
                { asks = true }, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp), colors = quietButton(),
            ) { Text("Gi fra meg tiden") }
        }
    }
    if (asks) AlertDialog(
        onDismissRequest = { asks = false },
        title = { Text("Gi fra deg tiden ${start.clock}?") },
        confirmButton = {
            TextButton({
                asks = false
                scope.launch { AppModel.release(context, booking.id) }
            }) { Text("Gi fra meg tiden") }
        },
        dismissButton = { TextButton({ asks = false }) { Text("Avbryt") } },
    )
}

private class Shortcut(val name: String, val icon: Int, val url: String)

private val shortcuts = listOf(
    Shortcut("Hjemmesiden", R.drawable.ic_home, "https://www.blindern-studenterhjem.no/"),
    Shortcut("Internsiden", R.drawable.ic_lock, "https://foreningenbs.no/intern/"),
    Shortcut("Wiki", R.drawable.ic_menu_book, "https://foreningenbs.no/confluence/"),
    Shortcut("Småbruket", R.drawable.ic_cottage, "https://foreningenbs.no/smaabruket/"),
    Shortcut("Slack", R.drawable.ic_forum, "https://foreningenbs.no/slack/"),
)

@Composable
private fun LinksCard() = CardColumn {
    val context = LocalContext.current
    shortcuts.forEachIndexed { index, link ->
        if (index > 0) HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().clickable { context.open(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }.heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(link.icon), null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Text(link.name, Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_open_in_new), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun Context.open(intent: Intent) = try {
    startActivity(intent)
} catch (_: ActivityNotFoundException) {
    AppModel.error = "Telefonen har ingen app som kan åpne dette."
}
