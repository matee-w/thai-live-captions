package th.captions.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import th.captions.app.asr.ModelId

enum class CaptionTheme { DARK, HIGH_CONTRAST, LIGHT }

/** AUTO follows the tablet's own rotation lock. */
enum class Orientation { AUTO, LANDSCAPE, PORTRAIT }

/** App settings, backed by SharedPreferences and observable from Compose. */
class Settings(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private inline fun <reified E : Enum<E>> enumPref(key: String, def: E): E =
        runCatching { enumValueOf<E>(prefs.getString(key, def.name)!!) }.getOrDefault(def)

    var fontSp by mutableStateOf(prefs.getFloat("fontSp", DEFAULT_FONT)); private set
    var theme by mutableStateOf(enumPref("theme", CaptionTheme.DARK)); private set
    var split by mutableStateOf(prefs.getBoolean("split", false)); private set
    var language by mutableStateOf(prefs.getString("language", "th")!!); private set
    var inputId by mutableStateOf(prefs.getInt("inputId", -1)); private set
    var noiseSuppression by mutableStateOf(prefs.getBoolean("noiseSuppression", false)); private set
    var threads by mutableStateOf(prefs.getInt("threads", 4)); private set
    var model by mutableStateOf(enumPref("model", ModelId.PAXA_INT8)); private set
    /** Seconds without new speech before captions stop by themselves; 0 = never. */
    var autoStopSec by mutableStateOf(prefs.getInt("autoStopSec", 10)); private set
    var orientation by mutableStateOf(enumPref("orientation", Orientation.AUTO)); private set
    var autoStart by mutableStateOf(prefs.getBoolean("autoStart", false)); private set

    fun updateFont(v: Float) { fontSp = v.coerceIn(24f, 120f); prefs.edit().putFloat("fontSp", fontSp).apply() }
    fun updateTheme(v: CaptionTheme) { theme = v; prefs.edit().putString("theme", v.name).apply() }
    fun updateSplit(v: Boolean) { split = v; prefs.edit().putBoolean("split", v).apply() }
    fun updateLanguage(v: String) { language = v; prefs.edit().putString("language", v).commit() }
    fun updateInput(v: Int) { inputId = v; prefs.edit().putInt("inputId", v).apply() }
    fun updateNoiseSuppression(v: Boolean) { noiseSuppression = v; prefs.edit().putBoolean("noiseSuppression", v).apply() }
    fun updateThreads(v: Int) { threads = v; prefs.edit().putInt("threads", v).apply() }
    fun updateModel(v: ModelId) { model = v; prefs.edit().putString("model", v.name).apply() }
    fun updateAutoStop(v: Int) { autoStopSec = v; prefs.edit().putInt("autoStopSec", v).apply() }
    fun updateOrientation(v: Orientation) { orientation = v; prefs.edit().putString("orientation", v.name).apply() }
    fun updateAutoStart(v: Boolean) { autoStart = v; prefs.edit().putBoolean("autoStart", v).apply() }

    companion object {
        const val DEFAULT_FONT = 60f
        fun language(ctx: Context): String =
            ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("language", "th")!!
    }
}
