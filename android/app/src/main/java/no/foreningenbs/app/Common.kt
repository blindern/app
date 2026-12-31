package no.foreningenbs.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Refreshable(modifier: Modifier, refresh: suspend () -> Unit, content: @Composable BoxScope.() -> Unit) {
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    PullToRefreshBox(refreshing, {
        scope.launch {
            refreshing = true
            refresh()
            refreshing = false
        }
    }, modifier.statusBarsPadding(), content = content)
}

@Composable
fun ScreenTitle(title: String, action: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        action()
    }

@Composable
fun SubScreen(title: String, close: () -> Unit, content: LazyListScope.() -> Unit) = Scaffold { padding ->
    LazyColumn(
        Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(painterResource(R.drawable.ic_arrow_back), "Tilbake") }
                ScreenTitle(title)
            }
        }
        content()
    }
}

@Composable
fun Dim(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Loading() = Box(Modifier.fillMaxWidth().padding(60.dp), Alignment.Center) { CircularProgressIndicator() }

@Composable
fun Notice(title: String, text: String, action: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 60.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(text, Modifier.padding(top = 6.dp, bottom = 20.dp), textAlign = TextAlign.Center)
    action()
}

@Composable
fun LoginScreen(modifier: Modifier, tab: Tab, title: String, text: String) {
    val context = LocalContext.current
    Column(modifier.statusBarsPadding().padding(16.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenTitle(tab.title)
        Spacer(Modifier.weight(1f))
        Icon(
            painterResource(tab.icon), null, Modifier.padding(bottom = 12.dp).size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            text, Modifier.padding(top = 6.dp, bottom = 20.dp), textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
        Button({ Login.start(context) }, Modifier.width(220.dp).heightIn(min = 52.dp)) { Text("Logg inn") }
        Spacer(Modifier.weight(1.4f))
    }
}

@Composable
fun quietButton() = ButtonDefaults.filledTonalButtonColors(
    MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
)
