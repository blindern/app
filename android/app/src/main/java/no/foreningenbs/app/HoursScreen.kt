package no.foreningenbs.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The regular hours only, as nobody registers the exceptions. */
@Composable
fun HoursScreen(close: () -> Unit) = SubScreen("Vanlige åpningstider", close) {
    items(AppModel.plan?.hours.orEmpty()) { group ->
        CardColumn {
            Text(group.days, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            group.meals.forEachIndexed { index, meal ->
                if (index > 0) HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(meal.name)
                        if (meal.isInHall) Dim("Matsalen stenger ${meal.closes.asClock}")
                    }
                    Text(meal.hours, softWrap = false)
                }
            }
        }
    }
    item {
        val context = LocalContext.current
        Dim("Tidene kan være annerledes i ferier og på enkelte dager.", Modifier.padding(horizontal = 16.dp))
        TextButton({
            context.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://foreningenbs.no/confluence/x/eQYf")))
        }) { Text("Mer om måltidene på wikien") }
    }
}
