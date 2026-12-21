package th.captions.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import th.captions.app.R
import th.captions.app.data.CaptionFont
import th.captions.app.data.FontStore
import th.captions.app.data.Settings

/** The caption typeface chosen in Settings; null means the system font. */
@Composable
fun rememberCaptionFont(settings: Settings, fonts: FontStore): FontFamily? =
    remember(settings.captionFont, settings.customFontVersion) { captionFontFamily(settings.captionFont, fonts) }

fun captionFontFamily(f: CaptionFont, fonts: FontStore): FontFamily? = when (f) {
    CaptionFont.SYSTEM -> null
    CaptionFont.SARABUN -> FontFamily(Font(R.font.sarabun))
    CaptionFont.NOTO_LOOPED -> FontFamily(Font(R.font.noto_sans_thai_looped))
    CaptionFont.KANIT -> FontFamily(Font(R.font.kanit))
    CaptionFont.PROMPT -> FontFamily(Font(R.font.prompt))
    CaptionFont.CUSTOM -> fonts.typeface()?.let { FontFamily(it) }
}
