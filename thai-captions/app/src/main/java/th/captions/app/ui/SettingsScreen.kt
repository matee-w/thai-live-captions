package th.captions.app.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import th.captions.app.BuildConfig
import th.captions.app.CaptionWidget
import th.captions.app.LockButton
import th.captions.app.R
import th.captions.app.asr.Accelerator
import th.captions.app.asr.ModelId
import th.captions.app.data.CaptionFont
import th.captions.app.data.CaptionTheme
import th.captions.app.data.FontStore
import th.captions.app.data.ModelManager
import th.captions.app.data.Orientation
import th.captions.app.data.Settings
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SettingsScreen(settings: Settings, models: ModelManager, fonts: FontStore, accelerator: Accelerator, onBack: () -> Unit, onLanguageChanged: () -> Unit) {
    val fg = MaterialTheme.colorScheme.onBackground
    val ctx = LocalContext.current
    val captionFont = rememberCaptionFont(settings, fonts)
    val importFailed = stringResource(R.string.font_import_failed)
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = fonts.import(uri)
            if (name != null) settings.customFontImported(name) else Toast.makeText(ctx, importFailed, Toast.LENGTH_LONG).show()
        }
    }
    val locale = LocalConfiguration.current.locales[0]
    var notifyAllowed by remember { mutableStateOf(LockButton.allowed(ctx)) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifyAllowed = LockButton.allowed(ctx); LockButton.refresh(ctx)
    }
    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹ " + stringResource(R.string.back), fontSize = 18.sp) }
                Text(stringResource(R.string.settings), fontSize = 22.sp, modifier = Modifier.padding(start = 8.dp))
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Group(stringResource(R.string.group_speech)) {
                Section(stringResource(R.string.model), stringResource(R.string.model_desc)) {
                    @Composable fun label(id: ModelId, name: Int): String {
                        val base = stringResource(name)
                        return if (models.isReady(id)) base else base + " · " + stringResource(R.string.needs_download, models.sizeMb(id))
                    }
                    Choice(listOf(
                        ModelId.VISAI to label(ModelId.VISAI, R.string.model_visai),
                        ModelId.PAXA_INT8 to label(ModelId.PAXA_INT8, R.string.model_paxa),
                        ModelId.OPENTHAI_EDGE to label(ModelId.OPENTHAI_EDGE, R.string.model_openthai),
                    ), settings.model) { settings.updateModel(it) }
                }
                Section(stringResource(R.string.noise_suppression), stringResource(R.string.noise_suppression_desc)) {
                    Switch(checked = settings.noiseSuppression, onCheckedChange = { settings.updateNoiseSuppression(it) })
                }
            }
            Group(stringResource(R.string.group_start_stop)) {
                Section(stringResource(R.string.auto_start), stringResource(R.string.auto_start_desc)) {
                    Switch(checked = settings.autoStart, onCheckedChange = { settings.updateAutoStart(it) })
                }
                Section(stringResource(R.string.auto_stop), stringResource(R.string.auto_stop_desc)) {
                    Choice(listOf(0 to stringResource(R.string.off)) + listOf(5, 10, 20, 30).map { it to stringResource(R.string.seconds, it) },
                        settings.autoStopSec) { settings.updateAutoStop(it) }
                }
                Section(stringResource(R.string.screen_on_after), stringResource(R.string.screen_on_after_desc)) {
                    Choice(listOf(0 to stringResource(R.string.off)) + listOf(1, 2, 5, 10, 30).map { it to stringResource(R.string.minutes, it) },
                        settings.screenOnAfterMin) { settings.updateScreenOnAfter(it) }
                }
                if (CaptionWidget.canAdd(ctx)) Section(stringResource(R.string.widget), stringResource(R.string.widget_desc)) {
                    OutlinedButton(onClick = { CaptionWidget.add(ctx) }) { Text(stringResource(R.string.widget_add), fontSize = 18.sp) }
                }
                Section(stringResource(R.string.lock_button), stringResource(R.string.lock_button_desc)) {
                    Switch(checked = settings.lockButton, onCheckedChange = { on ->
                        settings.updateLockButton(on); LockButton.refresh(ctx); notifyAllowed = LockButton.allowed(ctx)
                        if (on && !notifyAllowed && Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    })
                    if (settings.lockButton && !notifyAllowed) Text(stringResource(R.string.lock_button_blocked), fontSize = 16.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            Group(stringResource(R.string.group_text)) {
                Section(stringResource(R.string.caption_font), stringResource(R.string.caption_font_desc)) {
                    val options = buildList {
                        add(CaptionFont.SYSTEM to stringResource(R.string.font_system))
                        add(CaptionFont.SARABUN to stringResource(R.string.font_sarabun))
                        add(CaptionFont.NOTO_LOOPED to stringResource(R.string.font_noto_looped))
                        add(CaptionFont.KANIT to stringResource(R.string.font_kanit))
                        add(CaptionFont.PROMPT to stringResource(R.string.font_prompt))
                        if (fonts.exists()) add(CaptionFont.CUSTOM to (settings.customFontName ?: "font"))
                    }
                    Choice(options, settings.captionFont) { settings.updateCaptionFont(it) }
                    OutlinedButton(onClick = { pickFont.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/vnd.ms-opentype", "application/octet-stream")) }) {
                        Text(stringResource(R.string.font_import), fontSize = 18.sp)
                    }
                }
                Section(stringResource(R.string.font_size)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Slider(value = settings.fontSp, onValueChange = { settings.updateFont(it) }, valueRange = 24f..120f, modifier = Modifier.weight(1f))
                        Text("${settings.fontSp.toInt()}", fontSize = 18.sp, color = fg, modifier = Modifier.padding(start = 16.dp))
                    }
                    // Live preview in the chosen font and size.
                    Text(stringResource(R.string.font_preview), fontSize = settings.fontSp.sp, lineHeight = (settings.fontSp * 1.45f).sp, fontFamily = captionFont, color = fg)
                }
                Section(stringResource(R.string.theme)) {
                    Choice(listOf(
                        CaptionTheme.DARK to stringResource(R.string.theme_dark),
                        CaptionTheme.HIGH_CONTRAST to stringResource(R.string.theme_hc),
                        CaptionTheme.LIGHT to stringResource(R.string.theme_light),
                    ), settings.theme) { settings.updateTheme(it) }
                }
                Section(stringResource(R.string.space_after), stringResource(R.string.space_after_desc)) {
                    Choice(listOf(0 to stringResource(R.string.off), 500 to stringResource(R.string.seconds_text, "0.5"),
                        1000 to stringResource(R.string.seconds, 1), 1500 to stringResource(R.string.seconds_text, "1.5"),
                        2000 to stringResource(R.string.seconds, 2)),
                        settings.spaceAfterMs) { settings.updateSpaceAfter(it) }
                }
                Section(stringResource(R.string.line_after), stringResource(R.string.line_after_desc)) {
                    Choice(listOf(0 to stringResource(R.string.off)) + listOf(2, 3, 4, 5, 8).map { it * 1000 to stringResource(R.string.seconds, it) },
                        settings.lineAfterMs) { settings.updateLineAfter(it) }
                }
            }
            Group(stringResource(R.string.group_app)) {
                Section(stringResource(R.string.orientation), stringResource(R.string.orientation_desc)) {
                    Choice(listOf(
                        Orientation.AUTO to stringResource(R.string.orientation_auto),
                        Orientation.LANDSCAPE to stringResource(R.string.orientation_landscape),
                        Orientation.PORTRAIT to stringResource(R.string.orientation_portrait),
                    ), settings.orientation) { settings.updateOrientation(it) }
                }
                Section(stringResource(R.string.language)) {
                    Choice(listOf("th" to "ไทย", "en" to "English"), settings.language) {
                        if (it != settings.language) { settings.updateLanguage(it); onLanguageChanged() }
                    }
                }
            }
            Group(stringResource(R.string.group_performance)) {
                Section(stringResource(R.string.threads), stringResource(R.string.threads_desc)) {
                    val cores = Runtime.getRuntime().availableProcessors()
                    Choice(listOf(2, 4, 6).filter { it < cores || it == settings.threads }.map { it to "$it" } + (0 to stringResource(R.string.threads_all, cores)),
                        settings.threads) { settings.updateThreads(it) }
                }
                Section(stringResource(R.string.gpu), stringResource(R.string.gpu_desc)) {
                    val capable = settings.model.gpuCapable
                    Switch(checked = settings.gpu, onCheckedChange = { on -> if (on) accelerator.forget(); settings.updateGpu(on) })
                    val r = accelerator.result
                    if (settings.gpu) Text(
                        when {
                            !capable -> stringResource(R.string.gpu_not_for_model)
                            r.outcome == Accelerator.Outcome.UNTESTED -> stringResource(R.string.gpu_untested)
                            r.outcome == Accelerator.Outcome.GPU -> stringResource(R.string.gpu_in_use, r.gpuMs, r.cpuMs)
                            r.outcome == Accelerator.Outcome.SLOWER -> stringResource(R.string.gpu_slower, r.gpuMs, r.cpuMs)
                            else -> stringResource(R.string.gpu_failed)
                        }, fontSize = 16.sp, color = fg)
                }
            }
            Group(stringResource(R.string.about)) {
                Text(stringResource(R.string.designed_by, "Matee Witawasiri"), fontSize = 18.sp, color = fg)
                val released = remember(locale) {
                    LocalDate.parse(BuildConfig.RELEASE_DATE).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
                }
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), fontSize = 18.sp, color = fg)
                Text(stringResource(R.string.released, released), fontSize = 16.sp, color = fg)
                Text(stringResource(R.string.about_text), fontSize = 16.sp, color = fg)
            }
        }
    }
}

/** Related settings under one heading, in a box of their own. */
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 4.dp).semantics { heading() })
        Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f), RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
    }
}

@Composable
private fun Section(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
        subtitle?.let { Text(it, fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)) }
        content()
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun <T> Choice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        options.forEach { (v, label) ->
            FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(label, fontSize = 18.sp) })
        }
    }
}
