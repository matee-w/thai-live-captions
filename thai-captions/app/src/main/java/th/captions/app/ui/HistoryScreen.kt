package th.captions.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import th.captions.app.App
import th.captions.app.R
import th.captions.app.data.History
import th.captions.app.data.Session
import java.text.DateFormat

@Composable
private fun Header(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ " + stringResource(R.string.back), fontSize = 18.sp) }
            Text(title, fontSize = 22.sp, modifier = Modifier.padding(start = 8.dp).weight(1f))
            actions()
        }
    }
}

private fun fmtDuration(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)

@Composable
fun HistoryScreen(history: History, onOpen: (Session) -> Unit, onBack: () -> Unit) {
    val sessions = remember { history.list() }
    val locale = LocalConfiguration.current.locales[0]
    val df = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.history), onBack)
        if (sessions.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.history_empty), fontSize = 20.sp, color = MaterialTheme.colorScheme.onBackground)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(sessions, key = { it.file.name }) { s ->
                    Column(Modifier.fillMaxWidth().clickable { onOpen(s) }.padding(horizontal = 24.dp, vertical = 14.dp)) {
                        Text("${df.format(s.startedAt)} · ${fmtDuration(s.durationSec)}", fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                        Text(s.preview, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
fun HistoryDetailScreen(app: App, session: Session, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val text = remember(session) { session.text }
    val locale = LocalConfiguration.current.locales[0]
    val df = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    var confirmDelete by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            saved = true
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header("${df.format(session.startedAt)} · ${fmtDuration(session.durationSec)}", onBack) {
            if (saved) Text(stringResource(R.string.saved), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 8.dp))
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                ctx.startActivity(Intent.createChooser(send, null))
            }) { Text(stringResource(R.string.share), fontSize = 18.sp) }
            TextButton(onClick = { saveLauncher.launch(session.file.name) }) { Text(stringResource(R.string.save_txt), fontSize = 18.sp) }
            TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.delete), fontSize = 18.sp, color = MaterialTheme.colorScheme.error) }
        }
        Text(
            text,
            fontSize = app.settings.fontSp.sp * 0.75f,
            lineHeight = app.settings.fontSp.sp * 1.1f,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_confirm)) },
            confirmButton = { TextButton(onClick = { app.history.delete(session); confirmDelete = false; onBack() }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
