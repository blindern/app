package no.foreningenbs.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

private enum class Filter(val title: String) { All("Alt"), Menu("Meny"), Events("Arrangementer") }

@Composable
fun PlanScreen(modifier: Modifier) {
    val context = LocalContext.current
    val today = rememberNow().toLocalDate().toString()
    var filter by rememberSaveable { mutableStateOf(Filter.All) }
    val months = AppModel.plan?.days.orEmpty()
        .filter { day ->
            val food = day.dishes.isNotEmpty() || day.text.isNotEmpty()
            val events = day.newEvents(today).isNotEmpty()
            day.date >= today && when (filter) {
                Filter.All -> food || events
                Filter.Menu -> food
                Filter.Events -> events
            }
        }
        .groupBy { it.day.withDayOfMonth(1) }

    Refreshable(modifier, { AppModel.refresh(context) }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item { ScreenTitle("Plan") }
            item { Choice(Filter.entries, filter, { it.title }) { filter = it } }
            if (AppModel.plan == null) item {
                if (AppModel.offline) Notice("Får ikke hentet planen", "Dra ned for å prøve igjen.") else Loading()
            }
            for ((month, days) in months) {
                item("month/$month") {
                    Text(
                        month.text("LLLL yyyy").capitalized(), Modifier.padding(top = 20.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                }
                items(days, key = { it.date }) { DayRow(it, filter, today) }
            }
        }
    }
}

@Composable
private fun DayRow(day: Day, filter: Filter, today: String) = CardColumn(Modifier.padding(bottom = 6.dp)) {
    Row {
        Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Dim(day.day.weekday)
            Text(day.day.dayOfMonth.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.padding(start = 14.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            val colors = MaterialTheme.colorScheme
            if (filter != Filter.Events && (day.dishes.isNotEmpty() || day.text.isNotEmpty())) {
                Entry(R.drawable.ic_restaurant, "Middag", colors.onSurfaceVariant, Modifier.padding(horizontal = 10.dp)) {
                    if (day.dishes.isNotEmpty()) Text(
                        day.dish, style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold,
                    )
                    if (day.text.isNotEmpty()) Dim(day.text)
                }
            }
            if (filter != Filter.Menu) for (event in day.newEvents(today)) Entry(
                R.drawable.ic_celebration, "Arrangement", colors.primary,
                Modifier.clip(RoundedCornerShape(12.dp)).background(colors.primaryContainer).padding(10.dp, 8.dp),
            ) {
                Text(event.title, color = colors.primary, fontWeight = FontWeight.SemiBold)
                val end = LocalDate.parse(event.to).text("EEEE d. MMMM").takeIf { event.to > event.from }?.let { "til $it" }
                val detail = listOfNotNull(event.time?.asClock, end, event.place).joinToString().capitalized()
                if (detail.isNotEmpty()) Dim(detail)
                event.info?.let { Dim(it) }
            }
        }
    }
}

@Composable
private fun Entry(icon: Int, kind: String, tint: Color, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(icon), kind, Modifier.padding(top = 3.dp).size(18.dp), tint)
        Column(content = content)
    }

@Composable
fun <T> Choice(options: List<T>, selected: T, title: (T) -> String, select: (T) -> Unit) =
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { select(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                icon = {},
            ) { Text(title(option), maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, LocalTextStyle.current.fontSize)) }
        }
    }
