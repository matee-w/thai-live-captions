package th.captions.app.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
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

/** Window widths (dp) of the tablet the controls were laid out on, a Galaxy Tab S4. */
private const val TABLET_LANDSCAPE = 1138f
private const val TABLET_PORTRAIT = 711f
/** Any smaller and the buttons are hard to hit. */
private const val MIN_SCALE = 0.7f
/** Narrowest portrait toolbar, before scaling, that has every button in one row, and with their names. */
private const val ICONS_WIDTH = 510f
private const val NAMES_WIDTH = 680f

/** Size of the controls relative to the tablet, so they take a similar share of a phone's screen. */
private fun controlScale(widthDp: Float, landscape: Boolean): Float =
    if (landscape) (widthDp / TABLET_LANDSCAPE).coerceIn(MIN_SCALE, 1f)
    else minOf((widthDp / TABLET_PORTRAIT).coerceIn(MIN_SCALE, 1f), widthDp / ICONS_WIDTH)

/**
 * Captions with one gesture model: tap anywhere to start, press and hold anywhere to stop.
 * A stray tap while running only reminds you how to stop, so it can't end a conversation by accident.
 * A status bar shows what the app is doing: under the toolbar in portrait, inside it in landscape,
 * where height is scarce.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CaptionScreen(app: App, onHistory: () -> Unit, onSettings: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    // From the space there really is, not the device configuration, which can lag behind a rotation.
    val landscape = maxWidth > maxHeight
    val scale = controlScale(maxWidth.value, landscape)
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
    LaunchedEffect(app.startRequested) {
        if (!app.startRequested) return@LaunchedEffect
        while (engine.ending) delay(50)
        app.startRequested = false
        if (engine.state.value.status.let { it == Status.IDLE || it == Status.ERROR }) start()
    }
    val startLabel = stringResource(R.string.start)
    val stopLabel = stringResource(R.string.stop)
    val gesture = Modifier.combinedClickable(
        onClickLabel = if (idle) startLabel else null,
        onLongClickLabel = if (active) stopLabel else null,
        onLongClick = if (active) ({
            // Stop first, so the mic does not record the vibration.
            engine.stop(); haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }) else null,
        onClick = { if (idle) start() else if (active) holdHint++ },
    )
    val font = rememberCaptionFont(settings, app.fonts)
    val controls: @Composable () -> Unit = { Scaled(scale) {
        if (landscape) {
            LandscapeBar(app, state, onHistory, onSettings) { roomy, modifier ->
                StatusBar(state, settings.autoStopSec, permissionDenied, holdHint > 0, gesture, modifier, merged = true, showLevel = roomy)
            }
        } else {
            Toolbar(app, state, onHistory, onSettings)
            StatusBar(state, settings.autoStopSec, permissionDenied, holdHint > 0, gesture, Modifier.fillMaxWidth(), shortNote = scale < 1f)
        }
    } }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        if (settings.split) {
            CaptionPane(state, settings.fontSp, font, colors, scale, Modifier.weight(1f).fillMaxWidth().rotate(180f).then(gesture))
            controls()
            CaptionPane(state, settings.fontSp, font, colors, scale, Modifier.weight(1f).fillMaxWidth().then(gesture))
        } else {
            controls()
            CaptionPane(state, settings.fontSp, font, colors, scale, Modifier.weight(1f).fillMaxWidth().then(gesture))
        }
    }
}

/** Draws [content] smaller, text and touch areas alike. */
@Composable
private fun Scaled(scale: Float, content: @Composable () -> Unit) {
    if (scale == 1f) return content()
    val d = LocalDensity.current
    // A large system font would push buttons off a small screen. Captions have their own size buttons.
    CompositionLocalProvider(LocalDensity provides Density(d.density * scale, minOf(d.fontScale, 1.1f)), content = content)
}

/** [merged] is the smaller, rounded version that sits inside the landscape toolbar. */
@Composable
private fun StatusBar(
    state: CaptionState, autoStopSec: Int, permissionDenied: Boolean, holdHint: Boolean, gesture: Modifier,
    modifier: Modifier, merged: Boolean = false, shortNote: Boolean = false, showLevel: Boolean = true,
) {
    val titleSize = if (merged) 19.sp else 24.sp
    val noteSize = if (merged) 15.sp else 19.sp
    val iconSize = if (merged) 22.dp else 28.dp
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
        modifier.clip(RoundedCornerShape(if (merged) 12.dp else 0.dp)).then(gesture).background(bg)
            .heightIn(min = if (merged) 52.dp else 72.dp)
            .padding(horizontal = if (merged) 14.dp else 20.dp, vertical = if (merged) 2.dp else 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (merged) 10.dp else 16.dp),
    ) {
        // Left: what is happening now.
        when {
            permissionDenied -> Title(stringResource(R.string.mic_permission), fg, titleSize, Modifier.weight(1f))
            state.status == Status.ERROR -> Title(stringResource(R.string.error, state.error ?: ""), fg, titleSize, Modifier.weight(1f))
            state.status == Status.LOADING -> {
                CircularProgressIndicator(Modifier.size(iconSize), color = fg, strokeWidth = 3.dp)
                Title(stringResource(R.string.loading), fg, titleSize, Modifier.weight(1f))
            }
            state.status == Status.STOPPING -> Title(stringResource(R.string.stopping), fg, titleSize, Modifier.weight(1f))
            state.status == Status.RUNNING -> {
                PulsingDot()
                Title(stringResource(R.string.status_listening), fg, titleSize)
                // Silent for TalkBack, which would otherwise read the row again every second.
                Text(time, color = fg, fontSize = titleSize, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
                if (showLevel) LevelMeter(state.level)
                Spacer(Modifier.weight(1f))
            }
            else -> {
                Icon(painterResource(R.drawable.ic_mic), null, tint = fg, modifier = Modifier.size(iconSize))
                Title(stringResource(R.string.tap_anywhere), fg, titleSize, Modifier.weight(1f))
            }
        }
        // Right: how to stop, or why it stopped.
        val (note, noteColor) = when {
            lagging -> stringResource(R.string.lag_warning, state.lagMs / 1000f) to AMBER
            state.status == Status.RUNNING && holdHint -> stringResource(R.string.hold_to_stop_hint) to AMBER
            state.status == Status.RUNNING -> stringResource(R.string.hold_to_stop) to fg.copy(alpha = 0.85f)
            state.status == Status.ERROR -> stringResource(R.string.tap_to_retry) to fg
            state.status == Status.IDLE && state.autoStopped && (merged || shortNote) -> stringResource(R.string.auto_stopped_short) to AMBER
            state.status == Status.IDLE && state.autoStopped -> stringResource(R.string.auto_stopped, autoStopSec) to AMBER
            state.status == Status.IDLE && state.elapsedSec > 0 -> stringResource(R.string.stopped_after, time) to fg.copy(alpha = 0.7f)
            else -> null to fg
        }
        note?.let {
            Text(it, color = noteColor, fontSize = if (holdHint && !merged) 22.sp else noteSize, lineHeight = noteSize * 1.4f,
                fontWeight = if (holdHint) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (merged) 220.dp else 420.dp))
        }
    }
}

@Composable
private fun Title(text: String, color: Color, size: TextUnit, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = modifier)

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

private val CaptionState.busy get() = status == Status.RUNNING || status == Status.LOADING || status == Status.STOPPING

/** Landscape: mic, status and buttons in one row. On narrow screens the mic and history show as icons only. */
@Composable
private fun LandscapeBar(
    app: App, state: CaptionState, onHistory: () -> Unit, onSettings: () -> Unit,
    status: @Composable (roomy: Boolean, modifier: Modifier) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            val roomy = maxWidth >= 1000.dp
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (roomy) 10.dp else 6.dp)) {
                MicPicker(app, enabled = !state.busy, iconOnly = !roomy)
                status(roomy, Modifier.weight(1f))
                ToolbarButtons(app, state, onHistory, onSettings, iconOnly = !roomy, landscape = true)
            }
        }
    }
}

/** Portrait: one row. On narrow screens the mic and history show as icons only. */
@Composable
private fun Toolbar(app: App, state: CaptionState, onHistory: () -> Unit, onSettings: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            val iconOnly = maxWidth + 24.dp < NAMES_WIDTH.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
                MicPicker(app, enabled = !state.busy, iconOnly = iconOnly)
                Spacer(Modifier.weight(1f))
                ToolbarButtons(app, state, onHistory, onSettings, iconOnly, landscape = false)
            }
        }
    }
}

@Composable
private fun ToolbarButtons(app: App, state: CaptionState, onHistory: () -> Unit, onSettings: () -> Unit, iconOnly: Boolean, landscape: Boolean) {
    val settings = app.settings
    val enabled = !state.busy
    val iconTint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val smaller = stringResource(R.string.font_smaller)
    val larger = stringResource(R.string.font_larger)
    val pad = PaddingValues(horizontal = if (iconOnly) 10.dp else 18.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(if (iconOnly) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // First, so the other buttons stay where they are when it comes and goes.
        if (enabled && state.final.isNotEmpty()) {
            TextButton(onClick = { app.engine.clear() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.clear), fontSize = 18.sp, maxLines = 1)
            }
        }
        OutlinedButton(onClick = { settings.updateFont(settings.fontSp - 6f) }, contentPadding = pad,
            modifier = Modifier.semantics { contentDescription = smaller }) { Text("A−", fontSize = 18.sp) }
        OutlinedButton(onClick = { settings.updateFont(settings.fontSp + 6f) }, contentPadding = pad,
            modifier = Modifier.semantics { contentDescription = larger }) { Text("A+", fontSize = 22.sp) }
        FilterChip(selected = settings.split, onClick = { settings.updateSplit(!settings.split) },
            label = { Text(stringResource(R.string.split_view), fontSize = 16.sp, maxLines = 1) })
        if (iconOnly) {
            IconButton(onClick = onHistory, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_history), stringResource(R.string.history), Modifier.size(28.dp), tint = iconTint)
            }
        } else {
            TextButton(onClick = onHistory, enabled = enabled) { Text(stringResource(R.string.history), fontSize = 18.sp, maxLines = 1) }
        }
        RotationLockButton(settings, landscape)
        IconButton(onClick = onSettings, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings), Modifier.size(28.dp), tint = iconTint)
        }
    }
}

/** Holds the screen in its current orientation; tap again to let it rotate. Same setting as in Settings. */
@Composable
private fun RotationLockButton(settings: Settings, landscape: Boolean) {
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
private fun MicPicker(app: App, enabled: Boolean, iconOnly: Boolean = false) {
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
        val name = label(current?.kind ?: InputKind.BUILTIN)
        OutlinedButton(onClick = { devices = AudioInputs.list(ctx); open = true }, enabled = enabled,
            contentPadding = PaddingValues(horizontal = if (iconOnly) 10.dp else 18.dp)) {
            Icon(painterResource(R.drawable.ic_mic), if (iconOnly) name else null, Modifier.size(20.dp))
            if (!iconOnly) {
                Spacer(Modifier.width(6.dp))
                Text(name, fontSize = 16.sp, maxLines = 1)
            }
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
private fun CaptionPane(state: CaptionState, fontSp: Float, font: FontFamily?, colors: CaptionColors, scale: Float, modifier: Modifier) {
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
    LaunchedEffect(scroll.maxValue, reading) {
        if (reading) return@LaunchedEffect
        // Glide to a new line. From further back than one screen, jump most of the way first.
        val near = scroll.maxValue - scroll.viewportSize
        if (scroll.value < near) scroll.scrollTo(near)
        scroll.animateScrollTo(scroll.maxValue, tween(500, easing = FastOutSlowInEasing))
    }

    Box(modifier.background(colors.background).padding(horizontal = 32.dp * scale, vertical = 16.dp * scale)) {
        if (empty && idle) {
            Scaled(scale) { EmptyState(colors) }
            return@Box
        }
        val text = buildAnnotatedString {
            if (empty) {
                withStyle(SpanStyle(color = colors.partial)) {
                    append(stringResource(when (state.status) {
                        Status.RUNNING -> R.string.hint_listening
                        Status.STOPPING -> R.string.stopping
                        else -> R.string.loading
                    }))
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Half of a split landscape screen has no room for the picture.
        val showIcon = maxHeight >= 280.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (showIcon) {
                Box(Modifier.size(112.dp).background(colors.accent.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_mic), null, tint = colors.accent, modifier = Modifier.size(56.dp))
                }
                Spacer(Modifier.height(28.dp))
            }
            Text(stringResource(R.string.tap_anywhere), color = colors.text, fontSize = 36.sp, lineHeight = 50.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.hint_idle_hold), color = colors.partial, fontSize = 22.sp, lineHeight = 31.sp, textAlign = TextAlign.Center)
        }
    }
}
