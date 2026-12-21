package th.captions.app

import android.app.Application
import th.captions.app.audio.CaptionEngine
import th.captions.app.data.History
import th.captions.app.data.ModelManager
import th.captions.app.data.Settings

class App : Application() {
    lateinit var settings: Settings; private set
    lateinit var history: History; private set
    lateinit var models: ModelManager; private set
    lateinit var engine: CaptionEngine; private set

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        history = History(this)
        models = ModelManager(this)
        engine = CaptionEngine(this, models.root, history)
    }

    fun startCaptions() = engine.start(settings.model, settings.inputId, settings.noiseSuppression, settings.threads, settings.autoStopSec)
}
