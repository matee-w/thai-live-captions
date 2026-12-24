package th.captions.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import th.captions.app.audio.Status
import th.captions.app.data.Settings
import th.captions.app.ui.AppRoot
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        // Only the language. A full copy would also fix the orientation and size of this moment,
        // and on some phones the app would then not notice being turned.
        val cfg = Configuration()
        cfg.setLocale(Locale(Settings.language(newBase)))
        super.attachBaseContext(newBase.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.navigationBarColor = android.graphics.Color.BLACK
        val app = application as App
        keepScreenOnWhileListening(app)
        // Not when Android rebuilds the screen or reopens it from the recent apps.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) onRequest(intent)
        setContent { AppRoot(app, onLanguageChanged = { CaptionWidget.refresh(this); LockButton.refresh(this); recreate() }) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        onRequest(intent)
    }

    private fun onRequest(intent: Intent) {
        if (intent.action == ACTION_START) (application as App).startRequested = true
    }

    /**
     * Keeps the screen awake while captions run, and for a set time after they stop (Settings,
     * default 5 minutes) so the last words can still be read. Then the normal sleep timeout applies.
     */
    private fun keepScreenOnWhileListening(app: App) {
        lifecycleScope.launch {
            var wasActive = false
            app.engine.state
                .map { it.status == Status.RUNNING || it.status == Status.LOADING || it.status == Status.STOPPING }
                .distinctUntilChanged()
                .combine(snapshotFlow { app.settings.screenOnAfterMin }) { active, min -> active to min }
                .collectLatest { (active, min) ->
                    if (active) {
                        wasActive = true
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        if (wasActive) delay(min * 60_000L)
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
        // Newer Android versions let it be swiped away; it comes back after using the app.
        LockButton.refresh(this)
        // Captions only run while the app is on screen.
        if (!isChangingConfigurations) (application as App).engine.stop()
    }

    companion object {
        const val ACTION_START = "th.captions.app.START"

        /** Opens the app and starts captions. */
        fun startIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(ctx, 0,
            Intent(ctx, MainActivity::class.java).setAction(ACTION_START)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
