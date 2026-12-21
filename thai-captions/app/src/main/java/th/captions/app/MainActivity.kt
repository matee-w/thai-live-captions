package th.captions.app

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.navigationBarColor = android.graphics.Color.BLACK
        val app = application as App
        setContent { AppRoot(app, onLanguageChanged = { recreate() }) }
    }

    override fun onStart() {
        super.onStart()
        val app = application as App
        val canRecord = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (app.settings.autoStart && canRecord && app.models.isReady(app.settings.model) &&
            app.engine.state.value.status.let { it == th.captions.app.audio.Status.IDLE || it == th.captions.app.audio.Status.ERROR }) {
            app.startCaptions()
        }
    }

    override fun onStop() {
        super.onStop()
        // Captions only run while the app is on screen.
        if (!isChangingConfigurations) (application as App).engine.stop()
    }
}
