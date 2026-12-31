package no.foreningenbs.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.lifecycleScope
import java.time.LocalDateTime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppModel.load()
        handle(intent)
        setContent { BlindernTheme { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            AppModel.refresh(applicationContext)
            RefreshWorker.start(applicationContext)
        }
    }

    private fun handle(intent: Intent) {
        val callback = intent.data ?: return
        intent.data = null
        lifecycleScope.launch {
            // The code only works once, so turning the phone must not stop it.
            withContext(NonCancellable) { AppModel.finishLogin(applicationContext, callback) }
        }
    }
}

@Composable
fun rememberNow(): LocalDateTime {
    val now by produceState(Clock.now(), AppModel.plan) {
        while (true) {
            value = Clock.now()
            delay(20_000)
        }
    }
    return now
}

@Composable
private fun Root() {
    var showsSettings by rememberSaveable { mutableStateOf(false) }
    var showsHours by rememberSaveable { mutableStateOf(false) }
    if (showsSettings) {
        BackHandler { showsSettings = false }
        SettingsScreen { showsSettings = false }
    } else if (showsHours) {
        BackHandler { showsHours = false }
        HoursScreen { showsHours = false }
    } else {
        BackHandler(AppModel.tab != Tab.Today) { AppModel.tab = Tab.Today }
        Scaffold(bottomBar = {
            NavigationBar {
                for (tab in Tab.entries) {
                    NavigationBarItem(
                        selected = AppModel.tab == tab,
                        onClick = { AppModel.tab = tab },
                        icon = { Icon(painterResource(tab.icon), null) },
                        label = { Text(tab.title) },
                    )
                }
            }
        }) { padding ->
            val modifier = Modifier.padding(bottom = padding.calculateBottomPadding())
            when (AppModel.tab) {
                Tab.Today -> TodayScreen(modifier, { showsHours = true }) { showsSettings = true }
                Tab.Plan -> PlanScreen(modifier)
                Tab.Laundry -> LaundryScreen(modifier)
                Tab.Residents -> ResidentsScreen(modifier)
            }
        }
    }
    AppModel.error?.let { error ->
        AlertDialog(
            onDismissRequest = { AppModel.error = null },
            confirmButton = { TextButton({ AppModel.error = null }) { Text("OK") } },
            text = { Text(error) },
        )
    }
}
