package th.captions.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
fun HistoryScreen(history: History, listState: LazyListState, onOpen: (Session) -> Unit, onBack: () -> Unit) {
    var sessions by remember { mutableStateOf(history.list()) }
    var toDelete by remember { mutableStateOf<Session?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val df = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.history), onBack) {
            if (sessions.isNotEmpty()) TextButton(onClick = { confirmAll = true }) {
                Text(stringResource(R.string.delete_all), fontSize = 18.sp, color = MaterialTheme.colorScheme.error)
            }
        }
        Text(stringResource(R.string.history_kept, History.KEEP_DAYS), fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f), modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
        HorizontalDivider()
        if (sessions.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.history_empty), fontSize = 20.sp, color = MaterialTheme.colorScheme.onBackground)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(sessions, key = { it.file.name }) { s ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(s) }.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 14.dp)) {
                            Text("${df.format(s.startedAt)} · ${fmtDuration(s.durationSec)}", fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                            Text(s.preview, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                        }
                        IconButton(onClick = { toDelete = s }) {
                            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete), Modifier.size(26.dp),
                                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f))
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    toDelete?.let { s ->
        ConfirmDelete(stringResource(R.string.delete_confirm), "${df.format(s.startedAt)}\n${s.preview.take(60)}", stringResource(R.string.delete),
            onDismiss = { toDelete = null }) { history.delete(s); sessions = history.list(); toDelete = null }
    }
    if (confirmAll) {
        ConfirmDelete(stringResource(R.string.delete_all_confirm, sessions.size), stringResource(R.string.delete_all_warning), stringResource(R.string.delete_all),
            onDismiss = { confirmAll = false }) { history.deleteAll(); sessions = history.list(); confirmAll = false }
    }
}

@Composable
private fun ConfirmDelete(title: String, body: String?, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = body?.let { { Text(it, fontSize = 16.sp) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action, fontSize = 18.sp, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), fontSize = 18.sp) } },
    )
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
        ConfirmDelete(stringResource(R.string.delete_confirm), null, stringResource(R.string.delete),
            onDismiss = { confirmDelete = false }) { app.history.delete(session); confirmDelete = false; onBack() }
    }
}
