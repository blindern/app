package no.foreningenbs.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalDateTime

val Sun = Color(0xFFFBC957)
val Roof = Color(0xFF271C18)
private val Marker = Color(0xFFB3202C)

private val light = lightColorScheme(
    primary = Color(0xFFB3202C), onPrimary = Color.White,
    primaryContainer = Color(0xFFFBE3D6), onPrimaryContainer = Color(0xFFB3202C),
    secondary = Roof, secondaryContainer = Sun, onSecondaryContainer = Roof,
    background = Color(0xFFFFF4DA), onBackground = Roof,
    surface = Color(0xFFFFF4DA), onSurface = Roof, onSurfaceVariant = Color(0xFF75655A),
    surfaceContainer = Color(0xFFFFFDF7), surfaceContainerLow = Color(0xFFFFFDF7),
    surfaceContainerHigh = Color(0xFFFFFDF7), surfaceContainerHighest = Color(0xFFF0DFBA),
    outline = Color(0xFF75655A), outlineVariant = Color(0xFFF0DFBA),
)
private val dark = darkColorScheme(
    primary = Color(0xFFFF8A85), onPrimary = Roof,
    primaryContainer = Color(0xFF4A2A27), onPrimaryContainer = Color(0xFFFF8A85),
    secondary = Sun, secondaryContainer = Sun, onSecondaryContainer = Roof,
    background = Color(0xFF1B1411), onBackground = Color(0xFFFFF4DA),
    surface = Color(0xFF1B1411), onSurface = Color(0xFFFFF4DA), onSurfaceVariant = Color(0xFFBFAE9F),
    surfaceContainer = Color(0xFF2B211C), surfaceContainerLow = Color(0xFF2B211C),
    surfaceContainerHigh = Color(0xFF2B211C), surfaceContainerHighest = Color(0xFF443730),
    outline = Color(0xFFBFAE9F), outlineVariant = Color(0xFF443730),
)

@Composable
fun BlindernTheme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) dark else light, content = content)

/** A row in a lazy list that looks like one card. */
@Composable
fun CardItem(index: Int, last: Int, content: @Composable () -> Unit) {
    val top = if (index == 0) 20.dp else 0.dp
    val bottom = if (index == last) 20.dp else 0.dp
    Column(
        Modifier.clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp),
    ) {
        if (index > 0) HorizontalDivider()
        content()
    }
}

@Composable
fun CardColumn(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(color).padding(16.dp),
    content = content,
)

/** How far into the day from 07 to 21. */
fun Day.position(at: LocalDateTime): Float {
    val start = time("07:00")
    val total = Duration.between(start, time("21:00")).seconds.toFloat()
    return (Duration.between(start, at).seconds / total).coerceIn(0f, 1f)
}

/** The day from 07 to 21, with the meals as fields and a mark for now. */
@Composable
fun DayBar(day: Day, now: LocalDateTime) {
    val meals = day.meals.filter { it.isInHall }
    val centers = meals.map { (day.position(day.time(it.from)) + day.position(day.time(it.to))) / 2 }
    Column {
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val height = 12.dp.toPx()
            val top = (size.height - height) / 2
            val radius = CornerRadius(height / 2)
            drawRoundRect(Roof.copy(alpha = 0.13f), Offset(0f, top), Size(size.width, height), radius)
            for (meal in meals) {
                val from = day.position(day.time(meal.from)) * size.width
                val to = day.position(day.time(meal.to)) * size.width
                drawRoundRect(
                    Color.White.copy(alpha = if (meal.isDinner) 1f else 0.7f), Offset(from, top), Size(to - from, height), radius,
                )
            }
            val mark = 4.dp.toPx()
            drawRoundRect(Marker, Offset(day.position(now) * (size.width - mark), 0f), Size(mark, size.height), CornerRadius(mark / 2))
        }
        Layout(content = {
            for (meal in meals) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(meal.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(meal.hours, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }) { measurables, constraints ->
            // Each label is centered under its field, but stays inside the row and off its neighbour.
            val labels = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
            var end = constraints.maxWidth
            val places = labels.zip(centers).reversed().map { (label, center) ->
                val x = (center * constraints.maxWidth - label.width / 2).toInt().coerceAtMost(end - label.width).coerceAtLeast(0)
                end = x - 6.dp.roundToPx()
                x
            }.reversed()
            layout(constraints.maxWidth, labels.maxOfOrNull { it.height } ?: 0) {
                labels.zip(places).forEach { (label, x) -> label.place(x, 0) }
            }
        }
    }
}
