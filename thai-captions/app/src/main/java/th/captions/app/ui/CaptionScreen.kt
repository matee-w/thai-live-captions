package th.captions.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import th.captions.app.App
import th.captions.app.R
import th.captions.app.audio.AudioInputs
import th.captions.app.audio.CaptionState
import th.captions.app.audio.InputKind
import th.captions.app.audio.Status

private val GREEN = Color(0xFF2E7D32)
private val RED = Color(0xFFD32F2F)

@Composable
fun CaptionScreen(app: App, onHistory: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val settings = app.settings
    val engine = app.engine
    val state by engine.state.collectAsState()
    val colors = captionColors(settings.theme)
    var permissionDenied by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        permissionDenied = !ok
        if (ok) app.startCaptions()
    }
    val idle = state.status == Status.IDLE || state.status == Status.ERROR
    val start = {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) app.startCaptions()
        else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val onStartStop = {
        when (state.status) {
            Status.RUNNING, Status.LOADING -> engine.stop()
            Status.STOPPING -> Unit
            else -> start()
        }
    }

    val font = rememberCaptionFont(settings, app.fonts)
    val startLabel = stringResource(R.string.start)
    val toolbar: @Composable () -> Unit = { Toolbar(app, state, onStartStop, onHistory, onSettings, permissionDenied) }
    // While idle the whole caption area is the start target (with ripple and a TalkBack label).
    val tapToStart = if (idle) Modifier.clickable(onClickLabel = startLabel, role = Role.Button) { start() } else Modifier

    Column(Modifier.fillMaxSize().background(colors.background)) {
        if (settings.split) {
            CaptionPane(state, settings.fontSp, font, colors, Modifier.weight(1f).fillMaxWidth().rotate(180f).then(tapToStart))
            toolbar()
            CaptionPane(state, settings.fontSp, font, colors, Modifier.weight(1f).fillMaxWidth().then(tapToStart))
        } else {
            toolbar()
            CaptionPane(state, settings.fontSp, font, colors, Modifier.weight(1f).fillMaxWidth().then(tapToStart))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Toolbar(
    app: App, state: CaptionState, onStartStop: () -> Unit,
    onHistory: () -> Unit, onSettings: () -> Unit, permissionDenied: Boolean,
) {
    val settings = app.settings
    val colors = captionColors(settings.theme)
    val running = state.status == Status.RUNNING || state.status == Status.LOADING
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        // FlowRow wraps onto a second line in portrait.
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onStartStop,
                enabled = state.status != Status.STOPPING,
                colors = ButtonDefaults.buttonColors(containerColor = if (running) RED else GREEN, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 28.dp),
                modifier = Modifier.height(80.dp).widthIn(min = 220.dp).align(Alignment.CenterVertically),
            ) {
                when (state.status) {
                    Status.RUNNING -> { Box(Modifier.size(26.dp).background(Color.White, RoundedCornerShape(4.dp))); Spacer(Modifier.width(14.dp)) }
                    Status.IDLE, Status.ERROR -> { Icon(Icons.Filled.PlayArrow, null, Modifier.size(44.dp)); Spacer(Modifier.width(6.dp)) }
                    else -> Unit
                }
                Text(
                    when (state.status) {
                        Status.LOADING -> stringResource(R.string.loading)
                        Status.STOPPING -> stringResource(R.string.stopping)
                        Status.RUNNING -> stringResource(R.string.stop)
                        else -> stringResource(R.string.start)
                    },
                    fontSize = 30.sp, fontWeight = FontWeight.Bold,
                )
            }
            if (state.status == Status.RUNNING || state.elapsedSec > 0) {
                Text("%d:%02d".format(state.elapsedSec / 60, state.elapsedSec % 60), fontSize = 22.sp, color = colors.text,
                    modifier = Modifier.align(Alignment.CenterVertically))
            }
            Box(Modifier.align(Alignment.CenterVertically)) { MicPicker(app, enabled = !running) }
            val notice: Pair<String, Color>? = when {
                state.lagMs > 1500 -> stringResource(R.string.lag_warning, state.lagMs / 1000f) to Color(0xFFFFA000)
                state.status == Status.ERROR && state.error != null -> stringResource(R.string.error, state.error) to Color(0xFFFF5252)
                permissionDenied -> stringResource(R.string.mic_permission) to Color(0xFFFF5252)
                state.autoStopped && state.status == Status.IDLE -> stringResource(R.string.auto_stopped, settings.autoStopSec) to Color(0xFFFFA000)
                else -> null
            }
            notice?.let { (msg, c) ->
                Text(msg, color = c, fontSize = 17.sp, maxLines = 2, modifier = Modifier.align(Alignment.CenterVertically).widthIn(max = 360.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.CenterVertically)) {
                if (!running && state.final.isNotEmpty()) {
                    TextButton(onClick = { app.engine.clear() }) { Text(stringResource(R.string.clear), fontSize = 18.sp) }
                }
                OutlinedButton(onClick = { settings.updateFont(settings.fontSp - 6f) }) { Text("A−", fontSize = 18.sp) }
                OutlinedButton(onClick = { settings.updateFont(settings.fontSp + 6f) }) { Text("A+", fontSize = 22.sp) }
                FilterChip(selected = settings.split, onClick = { settings.updateSplit(!settings.split) },
                    label = { Text(stringResource(R.string.split_view), fontSize = 16.sp) })
                TextButton(onClick = onHistory, enabled = !running) { Text(stringResource(R.string.history), fontSize = 18.sp) }
                TextButton(onClick = onSettings, enabled = !running) { Text(stringResource(R.string.settings), fontSize = 18.sp) }
            }
        }
    }
}

@Composable
private fun MicPicker(app: App, enabled: Boolean) {
    val ctx = LocalContext.current
    val settings = app.settings
    var open by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf(AudioInputs.list(ctx)) }
    @Composable fun label(kind: InputKind?) = when (kind) {
        InputKind.BUILTIN -> stringResource(R.string.mic_builtin)
        InputKind.WIRED -> stringResource(R.string.mic_wired)
        InputKind.USB -> stringResource(R.string.mic_usb)
        InputKind.BLUETOOTH -> stringResource(R.string.mic_bluetooth)
        null -> stringResource(R.string.mic_default)
    }
    val current = devices.firstOrNull { it.id == settings.inputId }
    Box {
        OutlinedButton(onClick = { devices = AudioInputs.list(ctx); open = true }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(label(current?.kind), fontSize = 16.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(label(null)) }, onClick = { settings.updateInput(-1); open = false })
            devices.filter { it.kind != InputKind.BUILTIN }.forEach { d ->
                DropdownMenuItem(
                    text = { Text(label(d.kind) + if (d.name.isNotBlank()) " · ${d.name}" else "") },
                    onClick = { settings.updateInput(d.id); open = false },
                )
            }
            HorizontalDivider()
            Text(stringResource(R.string.mic_tip), Modifier.padding(12.dp).widthIn(max = 320.dp), fontSize = 14.sp)
        }
    }
}

@Composable
private fun CaptionPane(state: CaptionState, fontSp: Float, font: FontFamily?, colors: CaptionColors, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    val empty = state.final.isEmpty() && state.partial.isEmpty()
    val idle = state.status == Status.IDLE || state.status == Status.ERROR

    Box(modifier.background(colors.background).padding(horizontal = 32.dp, vertical = 16.dp)) {
        if (empty && idle) {
            EmptyState(colors)
            return@Box
        }
        val text = buildAnnotatedString {
            if (empty) {
                withStyle(SpanStyle(color = colors.partial)) {
                    append(stringResource(if (state.status == Status.RUNNING) R.string.hint_listening else R.string.loading))
                }
            } else {
                withStyle(SpanStyle(color = colors.text)) { append(state.final) }
                // Thai has no true italic, so words still being recognised are shown dimmer, not slanted.
                withStyle(SpanStyle(color = colors.partial)) { append(state.partial) }
            }
        }
        Text(text, fontSize = fontSp.sp, lineHeight = (fontSp * 1.45f).sp, fontFamily = font,
            modifier = Modifier.fillMaxSize().verticalScroll(scroll))
        if (idle) {
            Text(
                stringResource(R.string.tap_to_restart), color = colors.partial, fontSize = 18.sp,
                modifier = Modifier.align(Alignment.BottomCenter).background(colors.background.copy(alpha = 0.85f)).padding(8.dp),
            )
        }
    }
}

/** What an idle, empty screen shows: the whole area is tappable, so this is a prompt, not another button. */
@Composable
private fun EmptyState(colors: CaptionColors) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(112.dp).background(colors.accent.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_mic), null, tint = colors.accent, modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(28.dp))
        Text(stringResource(R.string.tap_anywhere), color = colors.text, fontSize = 36.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.hint_idle), color = colors.partial, fontSize = 22.sp, textAlign = TextAlign.Center)
    }
}
