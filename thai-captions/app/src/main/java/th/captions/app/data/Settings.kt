package th.captions.app.data

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import th.captions.app.asr.ModelId
import java.util.Locale

enum class CaptionTheme { DARK, HIGH_CONTRAST, LIGHT }

/** Typeface for caption text. SYSTEM is the tablet's own Thai font; CUSTOM is a file the user imported. */
enum class CaptionFont { SYSTEM, SARABUN, NOTO_LOOPED, KANIT, PROMPT, CUSTOM }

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
    /** CPU cores for recognition; 0 = all of them. */
    var threads by mutableStateOf(prefs.getInt("threads", 4)); private set
    /** Use the GPU where it helps; see Accelerator. */
    var gpu by mutableStateOf(prefs.getBoolean("gpu", false)); private set
    var model by mutableStateOf(enumPref("model", ModelId.VISAI)); private set
    /** Seconds without new speech before captions stop by themselves; 0 = never. */
    var autoStopSec by mutableStateOf(prefs.getInt("autoStopSec", 10)); private set
    /** Silence before a space, and before a new line, in the captions. 0 = off. */
    var spaceAfterMs by mutableStateOf(prefs.getInt("spaceAfterMs", 500)); private set
    var lineAfterMs by mutableStateOf(prefs.getInt("lineAfterMs", 3000)); private set
    /** Minutes the screen stays awake after captions stop; 0 = sleep on the normal timeout right away. */
    var screenOnAfterMin by mutableStateOf(prefs.getInt("screenOnAfterMin", 5)); private set
    var orientation by mutableStateOf(enumPref("orientation", Orientation.AUTO)); private set
    var autoStart by mutableStateOf(prefs.getBoolean("autoStart", false)); private set
    /** Start button on the lock screen; see LockButton. */
    var lockButton by mutableStateOf(prefs.getBoolean("lockButton", false)); private set
    var captionFont by mutableStateOf(enumPref("captionFont", CaptionFont.SYSTEM)); private set
    var customFontName by mutableStateOf(prefs.getString("customFontName", null)); private set
    /** Bumped on every import so the screen reloads the file even if the name is the same. */
    var customFontVersion by mutableStateOf(prefs.getInt("customFontVersion", 0)); private set

    fun updateFont(v: Float) { fontSp = v.coerceIn(24f, 120f); prefs.edit().putFloat("fontSp", fontSp).apply() }
    fun updateTheme(v: CaptionTheme) { theme = v; prefs.edit().putString("theme", v.name).apply() }
    fun updateSplit(v: Boolean) { split = v; prefs.edit().putBoolean("split", v).apply() }
    fun updateLanguage(v: String) { language = v; prefs.edit().putString("language", v).commit() }
    fun updateInput(v: Int) { inputId = v; prefs.edit().putInt("inputId", v).apply() }
    fun updateNoiseSuppression(v: Boolean) { noiseSuppression = v; prefs.edit().putBoolean("noiseSuppression", v).apply() }
    fun updateThreads(v: Int) { threads = v; prefs.edit().putInt("threads", v).apply() }
    fun updateGpu(v: Boolean) { gpu = v; prefs.edit().putBoolean("gpu", v).apply() }
    fun updateModel(v: ModelId) { model = v; prefs.edit().putString("model", v.name).apply() }
    fun updateSpaceAfter(ms: Int) { spaceAfterMs = ms; prefs.edit().putInt("spaceAfterMs", ms).apply() }
    fun updateLineAfter(ms: Int) { lineAfterMs = ms; prefs.edit().putInt("lineAfterMs", ms).apply() }
    fun updateAutoStop(v: Int) { autoStopSec = v; prefs.edit().putInt("autoStopSec", v).apply() }
    fun updateScreenOnAfter(v: Int) { screenOnAfterMin = v; prefs.edit().putInt("screenOnAfterMin", v).apply() }
    fun updateOrientation(v: Orientation) { orientation = v; prefs.edit().putString("orientation", v.name).apply() }
    fun updateAutoStart(v: Boolean) { autoStart = v; prefs.edit().putBoolean("autoStart", v).apply() }
    fun updateLockButton(v: Boolean) { lockButton = v; prefs.edit().putBoolean("lockButton", v).apply() }
    fun updateCaptionFont(v: CaptionFont) { captionFont = v; prefs.edit().putString("captionFont", v.name).apply() }
    fun customFontImported(name: String) {
        customFontName = name; customFontVersion += 1; captionFont = CaptionFont.CUSTOM
        prefs.edit().putString("customFontName", name).putInt("customFontVersion", customFontVersion).putString("captionFont", CaptionFont.CUSTOM.name).apply()
    }

    companion object {
        const val DEFAULT_FONT = 60f
        fun language(ctx: Context): String =
            ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("language", "th")!!
        fun lockButton(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("lockButton", false)

        /** For texts outside the app's own screens; the app's language can differ from the device's. */
        fun localized(ctx: Context): Context =
            ctx.createConfigurationContext(Configuration().apply { setLocale(Locale(language(ctx))) })
    }
}
