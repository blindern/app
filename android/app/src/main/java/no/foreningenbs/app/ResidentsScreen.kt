package no.foreningenbs.app

import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.Collator
import java.util.Locale

@Composable
fun ResidentsScreen(modifier: Modifier) {
    val context = LocalContext.current
    var residents by remember { mutableStateOf<List<Resident>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<Resident?>(null) }

    suspend fun load() {
        failed = !AppModel.attempt(context, silent = true) {
            val order = Collator.getInstance(Locale.forLanguageTag("nb-NO"))
            residents = Api.residents().sortedWith(compareBy(order) { it.name })
        }
    }
    LaunchedEffect(AppModel.isLoggedIn) {
        residents = null
        selected = null
        if (AppModel.isLoggedIn) load()
    }

    val words = search.split(' ').filter { it.isNotEmpty() }
    val matches = residents.orEmpty().filter { resident ->
        val text = (resident.groups + resident.name).joinToString(" ")
        words.all { text.contains(it, ignoreCase = true) }
    }
    Refreshable(modifier, { if (AppModel.isLoggedIn) load() }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item { ScreenTitle("Beboere") }
            if (!AppModel.isLoggedIn) {
                item { LoginPrompt("Beboere", "Logg inn for å finne navn og telefonnummer.") }
                return@LazyColumn
            }
            item {
                OutlinedTextField(
                    search, { search = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    placeholder = { Text("Navn eller gruppe") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    shape = MaterialTheme.shapes.extraLarge, singleLine = true,
                )
            }
            if (residents == null) item {
                if (failed) Notice("Får ikke hentet beboerne", "Dra ned for å prøve igjen.") else Loading()
            } else if (matches.isEmpty()) item {
                Notice("Ingen treff", "Prøv et annet navn.")
            }
            items(matches, key = { it.username }) { resident ->
                Column(
                    Modifier.fillMaxWidth().clickable { selected = resident }.heightIn(min = 60.dp).padding(vertical = 8.dp),
                    Arrangement.Center,
                ) {
                    Text(resident.name)
                    if (resident.groups.isNotEmpty()) Dim(resident.groups.joinToString())
                }
                HorizontalDivider()
            }
        }
    }
    selected?.let { ResidentSheet(it) { selected = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResidentSheet(resident: Resident, close: () -> Unit) {
    val context = LocalContext.current
    val phone = resident.phone
    ModalBottomSheet(close) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
            Column {
                Text(resident.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (resident.groups.isNotEmpty()) Dim(resident.groups.joinToString())
                Dim(phone ?: "Ikke registrert telefonnummer")
            }
            if (phone != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ContactButton("Ring", R.drawable.ic_call, Modifier.weight(1f)) {
                        context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                    }
                    ContactButton("Melding", R.drawable.ic_sms, Modifier.weight(1f)) {
                        context.open(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")))
                    }
                }
                FilledTonalButton({
                    context.open(
                        Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                            .putExtra(ContactsContract.Intents.Insert.NAME, resident.name)
                            .putExtra(ContactsContract.Intents.Insert.PHONE, phone),
                    )
                }, Modifier.fillMaxWidth().heightIn(min = 52.dp), colors = quietButton()) { Text("Lagre som kontakt") }
            }
        }
    }
}

@Composable
private fun ContactButton(text: String, icon: Int, modifier: Modifier, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 52.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null)
            Text(text, Modifier.padding(start = 8.dp))
        }
    }
