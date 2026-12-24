package th.captions.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import th.captions.app.asr.Accelerator
import th.captions.app.audio.CaptionEngine
import th.captions.app.data.FontStore
import th.captions.app.data.History
import th.captions.app.data.ModelManager
import th.captions.app.data.Settings
import java.io.File

class App : Application() {
    lateinit var settings: Settings; private set
    lateinit var history: History; private set
    lateinit var models: ModelManager; private set
    lateinit var engine: CaptionEngine; private set
    lateinit var accelerator: Accelerator; private set
    lateinit var fonts: FontStore; private set

    /** Set by the widget and the lock screen button; the caption screen starts captions and clears it. */
    var startRequested by mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        history = History(File(filesDir, "sessions")).apply { prune() }
        models = ModelManager(this).apply { removeUnused() }
        fonts = FontStore(this)
        accelerator = Accelerator(this)
        engine = CaptionEngine(this, models.root, history, accelerator)
        LockButton.refresh(this)
    }

    fun startCaptions() = engine.start(settings.model, settings.inputId, settings.noiseSuppression,
        settings.threads.takeIf { it > 0 } ?: Runtime.getRuntime().availableProcessors(), settings.gpu,
        settings.autoStopSec, settings.spaceAfterMs, settings.lineAfterMs)
}
