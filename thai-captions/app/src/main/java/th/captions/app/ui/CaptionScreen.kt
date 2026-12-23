package th.captions.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import th.captions.app.App
import th.captions.app.R
import th.captions.app.audio.AudioInputs
import th.captions.app.audio.CaptionState
import th.captions.app.audio.InputKind
import th.captions.app.audio.Status
import th.captions.app.data.Orientation
import th.captions.app.data.Settings

// Status bar colours, chosen for at least 4.5:1 contrast with their text.
private val BAR_IDLE = Color(0xFF263238)
private val BAR_LISTENING = Color(0xFF1B5E20)
private val BAR_LOADING = Color(0xFFFFB300)
private val BAR_ERROR = Color(0xFFC62828)
private val AMBER = Color(0xFFFFC107)

/** How long after a drag the captions go back to following the newest line. */
private const val RESUME_FOLLOW_MS = 5000L

/**
 * Captions with one gesture model: tap anywhere to start, press and hold anywhere to stop.
 * A stray tap while running only reminds you how to stop, so it can't end a conversation by accident.
 * A status bar under the toolbar shows what the app is doing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CaptionScreen(app: App, onHistory: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val settings = app.settings
    val engine = app.engine
    val state by engine.state.collectAsState()
    val colors = captionColors(settings.theme)
    var permissionDenied by remember { mutableStateOf(false) }
    var holdHint by remember { mutableIntStateOf(0) }
    LaunchedEffect(holdHint) { if (holdHint > 0) { delay(2500); holdHint = 0 } }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        permissionDenied = !ok
        if (ok) app.startCaptions()
    }
    val idle = state.status == Status.IDLE || state.status == Status.ERROR
    val active = state.status == Status.RUNNING || state.status == Status.LOADING
    val start = {
        permissionDenied = false
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) app.startCaptions()
        else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val startLabel = stringResource(R.string.start)
    val stopLabel = stringResource(R.string.stop)
    val gesture = Modifier.combinedClickable(
        onClickLabel = if (idle) startLabel else null,
        onLongClickLabel = if (active) stopLabel else null,
        onLongClick = if (active) ({ haptics.performHapticFeedback(HapticFeedbackType.LongPress); engine.stop() }) else null,
        onClick = { if (idle) start() else if (active) holdHint++ },
    )
    val font = rememberCaptionFont(settings, app.fonts)
    val toolbar: @Composable () -> Unit = { Toolbar(app, state, onHistory, onSettings) }
    val bar: @Composable () -> Unit = { StatusBar(state, settings.autoStopSec, permissionDenied, holdHint > 0, gesture) }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        if (settings.split) {
            CaptionPane(state, settings.fontSp, font, colors, Modifier.weight(1f).fillMaxWidth().rotate(180f).then(gesture))
            toolbar()
            bar()
            CaptionPane(state, settings.fontSp, font, colors, Modifier.weight(1f).fillMaxWidth().then(gesture))
        } else {
            toolbar()
            bar()
            CaptionPane(state, settings.fontSp, font, colors, Modifier.weight(1f).fillMaxWidth().then(gesture))
        }
    }
}

@Composable
private fun StatusBar(state: CaptionState, autoStopSec: Int, permissionDenied: Boolean, holdHint: Boolean, gesture: Modifier) {
    val time = "%d:%02d".format(state.elapsedSec / 60, state.elapsedSec % 60)
    val lagging = state.status == Status.RUNNING && state.lagMs > 1500
    val bg by animateColorAsState(
        when {
            permissionDenied || state.status == Status.ERROR -> BAR_ERROR
            state.status == Status.LOADING -> BAR_LOADING
            state.status == Status.RUNNING -> BAR_LISTENING
            else -> BAR_IDLE
        }, label = "bar",
    )
    val fg = if (state.status == Status.LOADING) Color.Black else Color.White

    Row(
        gesture.fillMaxWidth().heightIn(min = 72.dp).background(bg).padding(horizontal = 20.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Left: what is happening now.
        when {
            permissionDenied -> Title(stringResource(R.string.mic_permission), fg, Modifier.weight(1f))
            state.status == Status.ERROR -> Title(stringResource(R.string.error, state.error ?: ""), fg, Modifier.weight(1f))
            state.status == Status.LOADING -> {
                CircularProgressIndicator(Modifier.size(28.dp), color = fg, strokeWidth = 3.dp)
                Title(stringResource(R.string.loading), fg, Modifier.weight(1f))
            }
            state.status == Status.STOPPING -> Title(stringResource(R.string.stopping), fg, Modifier.weight(1f))
            state.status == Status.RUNNING -> {
                PulsingDot()
                Title(stringResource(R.string.status_listening), fg)
                Text(time, color = fg, fontSize = 24.sp)
                LevelMeter(state.level)
                Spacer(Modifier.weight(1f))
            }
            else -> {
                Icon(painterResource(R.drawable.ic_mic), null, tint = fg, modifier = Modifier.size(28.dp))
                Title(stringResource(R.string.tap_anywhere), fg, Modifier.weight(1f))
            }
        }
        // Right: how to stop, or why it stopped.
        val (note, noteColor) = when {
            lagging -> stringResource(R.string.lag_warning, state.lagMs / 1000f) to AMBER
            state.status == Status.RUNNING && holdHint -> stringResource(R.string.hold_to_stop_hint) to AMBER
            state.status == Status.RUNNING -> stringResource(R.string.hold_to_stop) to fg.copy(alpha = 0.85f)
            state.status == Status.ERROR -> stringResource(R.string.tap_to_retry) to fg
            state.status == Status.IDLE && state.autoStopped -> stringResource(R.string.auto_stopped, autoStopSec) to AMBER
            state.status == Status.IDLE && state.elapsedSec > 0 -> stringResource(R.string.stopped_after, time) to fg.copy(alpha = 0.7f)
            else -> null to fg
        }
        note?.let {
            Text(it, color = noteColor, fontSize = if (holdHint) 22.sp else 19.sp,
                fontWeight = if (holdHint) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 420.dp))
        }
    }
}

@Composable
private fun Title(text: String, color: Color, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun PulsingDot() {
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(1f, 0.25f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    Box(Modifier.size(16.dp).alpha(a).background(Color(0xFFFF5252), CircleShape))
}

/** Five bars that light up with loudness, so you can see the mic is hearing something. */
@Composable
private fun LevelMeter(level: Float) {
    val shown by animateFloatAsState(level, tween(120), label = "level")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 0 until 5) {
            val on = shown > 0.25f + i * 0.13f
            Box(Modifier.width(7.dp).height((10 + i * 5).dp)
                .background(if (on) Color.White else Color.White.copy(alpha = 0.25f), RoundedCornerShape(2.dp)))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Toolbar(app: App, state: CaptionState, onHistory: () -> Unit, onSettings: () -> Unit) {
    val settings = app.settings
    val running = state.status == Status.RUNNING || state.status == Status.LOADING
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        // FlowRow wraps onto a second line on narrow screens.
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.align(Alignment.CenterVertically)) { MicPicker(app, enabled = !running) }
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
                RotationLockButton(settings)
                IconButton(onClick = onSettings, enabled = !running) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings), Modifier.size(28.dp),
                        tint = if (!running) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                }
            }
        }
    }
}

/** Holds the screen in its current orientation; tap again to let it rotate. Same setting as in Settings. */
@Composable
private fun RotationLockButton(settings: Settings) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val locked = settings.orientation != Orientation.AUTO
    IconToggleButton(
        checked = locked,
        onCheckedChange = { lock ->
            settings.updateOrientation(if (!lock) Orientation.AUTO else if (landscape) Orientation.LANDSCAPE else Orientation.PORTRAIT)
        },
        colors = IconButtonDefaults.iconToggleButtonColors(
            contentColor = MaterialTheme.colorScheme.primary,
            checkedContainerColor = AMBER, checkedContentColor = Color.Black,
        ),
    ) {
        Icon(painterResource(if (locked) R.drawable.ic_rotation_locked else R.drawable.ic_rotation),
            stringResource(R.string.rotation_lock), Modifier.size(26.dp))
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
            Text(label(current?.kind ?: InputKind.BUILTIN), fontSize = 16.sp)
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
    val empty = state.final.isEmpty() && state.partial.isEmpty()
    val idle = state.status == Status.IDLE || state.status == Status.ERROR

    // Follow the newest line. Dragging pauses that so earlier text can be read; it resumes shortly
    // after the finger lifts. A drag cancels a scroll in progress, so each change starts a new one.
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    var reading by remember { mutableStateOf(false) }
    LaunchedEffect(dragged, idle) {
        if (dragged) reading = true
        else if (reading && !idle) { delay(RESUME_FOLLOW_MS); reading = false }
    }
    LaunchedEffect(scroll.maxValue, reading) { if (!reading) scroll.scrollTo(scroll.maxValue) }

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
        Text(stringResource(R.string.hint_idle_hold), color = colors.partial, fontSize = 22.sp, textAlign = TextAlign.Center)
    }
}
