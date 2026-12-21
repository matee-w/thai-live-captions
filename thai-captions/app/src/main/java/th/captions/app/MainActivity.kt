package th.captions.app

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import th.captions.app.audio.Status
import th.captions.app.data.Settings
import th.captions.app.ui.AppRoot
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val cfg = Configuration(newBase.resources.configuration)
        cfg.setLocale(Locale(Settings.language(newBase)))
        super.attachBaseContext(newBase.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.navigationBarColor = android.graphics.Color.BLACK
        val app = application as App
        keepScreenOnWhileListening(app)
        setContent { AppRoot(app, onLanguageChanged = { recreate() }) }
    }

    /**
     * Keeps the screen awake while captions run, and for 5 minutes after they stop so the
     * last words can still be read. After that the tablet's normal sleep timeout applies.
     */
    private fun keepScreenOnWhileListening(app: App) {
        lifecycleScope.launch {
            var wasActive = false
            app.engine.state
                .map { it.status == Status.RUNNING || it.status == Status.LOADING || it.status == Status.STOPPING }
                .distinctUntilChanged()
                .collectLatest { active ->
                    if (active) {
                        wasActive = true
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        if (wasActive) delay(KEEP_ON_AFTER_STOP_MS)
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as App
        val canRecord = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (app.settings.autoStart && canRecord && app.models.isReady(app.settings.model) &&
            app.engine.state.value.status.let { it == Status.IDLE || it == Status.ERROR }) {
            app.startCaptions()
        }
    }

    override fun onStop() {
        super.onStop()
        // Captions only run while the app is on screen.
        if (!isChangingConfigurations) (application as App).engine.stop()
    }

    private companion object {
        const val KEEP_ON_AFTER_STOP_MS = 5 * 60_000L
    }
}
