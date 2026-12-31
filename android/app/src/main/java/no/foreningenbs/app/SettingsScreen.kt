package no.foreningenbs.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var anyOn by remember { mutableStateOf(ReminderKind.entries.any { it.isOn }) }
    var isAllowed by remember { mutableStateOf(true) }
    var isExact by remember { mutableStateOf(true) }
    fun check() {
        isAllowed = Reminders.isAllowed(context)
        isExact = Reminders.isExact(context)
    }
    LifecycleResumeEffect(Unit) {
        check()
        onPauseOrDispose {}
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { check() }

    Scaffold { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Icon(painterResource(R.drawable.ic_arrow_back), "Tilbake") }
                    ScreenTitle("Innstillinger")
                }
            }
            item {
                CardColumn {
                    Text("Påminnelser", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    ReminderKind.entries.filter { it != ReminderKind.Laundry || AppModel.isLoggedIn }.forEachIndexed { index, kind ->
                        if (index > 0) HorizontalDivider()
                        ReminderSwitch(kind) {
                            anyOn = ReminderKind.entries.any { it.isOn }
                            AppModel.updateReminders(context)
                            RefreshWorker.start(context)
                            if (it && !isAllowed && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (anyOn && !isAllowed) TextButton({
                        context.open(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }) { Text("Varsler er slått av for appen. Åpne innstillingene.") }
                    if (anyOn && isAllowed && !isExact && Build.VERSION.SDK_INT >= 31) TextButton({
                        context.open(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
                        )
                    }) { Text("Påminnelser kan komme for sent. Gi appen lov til å bruke alarmer.") }
                }
            }
            if (AppModel.isLoggedIn) {
                item {
                    CardColumn {
                        AppModel.me?.let {
                            Dim("Innlogget som")
                            Text(it.name)
                        }
                        TextButton({ scope.launch { AppModel.logout(context) } }) { Text("Logg ut") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderSwitch(kind: ReminderKind, changed: (Boolean) -> Unit) {
    var isOn by remember { mutableStateOf(kind.isOn) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).toggleable(isOn, role = Role.Switch) {
            isOn = it
            kind.isOn = it
            changed(it)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(top = 8.dp, end = 12.dp, bottom = 8.dp)) {
            Text(kind.title)
            Dim(kind.detail)
        }
        Switch(isOn, null)
    }
}
