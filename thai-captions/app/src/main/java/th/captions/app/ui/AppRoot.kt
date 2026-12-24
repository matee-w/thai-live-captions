package th.captions.app.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import th.captions.app.App
import th.captions.app.asr.ModelId
import th.captions.app.data.Orientation
import th.captions.app.data.Session

sealed interface Screen {
    data object Captions : Screen
    data object History : Screen
    data class HistoryDetail(val session: Session) : Screen
    data object Settings : Screen
}

@Composable
fun AppRoot(app: App, onLanguageChanged: () -> Unit) {
    val settings = app.settings
    var readyTick by remember { mutableIntStateOf(0) }
    val modelReady = remember(settings.model, readyTick) { app.models.isReady(settings.model) }
    var screen by remember { mutableStateOf<Screen>(Screen.Captions) }

    // Kept here so the list is still at the same place after reading a transcript.
    val historyList = rememberLazyListState()

    val activity = LocalContext.current as Activity
    LaunchedEffect(settings.orientation) {
        activity.requestedOrientation = when (settings.orientation) {
            Orientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            Orientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            Orientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }

    LaunchedEffect(app.startRequested) {
        if (!app.startRequested) return@LaunchedEffect
        // Without a model the download comes first, and starting by itself after that would be a surprise.
        if (modelReady) screen = Screen.Captions else app.startRequested = false
    }

    AppTheme(settings.theme) {
        Box(Modifier.fillMaxSize().background(captionColors(settings.theme).background)) {
            if (!modelReady) {
                // Cancel goes back to another model that is already installed, if any.
                val fallback = ModelId.entries.firstOrNull { it != settings.model && app.models.isReady(it) }
                SetupScreen(app.models, settings.model, onReady = { readyTick++ },
                    onCancel = fallback?.let { f -> { settings.updateModel(f) } })
                return@Box
            }
            BackHandler(enabled = screen != Screen.Captions) {
                screen = when (screen) { is Screen.HistoryDetail -> Screen.History; else -> Screen.Captions }
            }
            when (val s = screen) {
                Screen.Captions -> CaptionScreen(app, onHistory = { screen = Screen.History }, onSettings = { screen = Screen.Settings })
                Screen.History -> HistoryScreen(app.history, historyList, onOpen = { screen = Screen.HistoryDetail(it) }, onBack = { screen = Screen.Captions })
                is Screen.HistoryDetail -> HistoryDetailScreen(app, s.session, onBack = { screen = Screen.History })
                Screen.Settings -> SettingsScreen(settings, app.models, app.fonts, app.accelerator, onBack = { screen = Screen.Captions }, onLanguageChanged = onLanguageChanged)
            }
        }
    }
}
