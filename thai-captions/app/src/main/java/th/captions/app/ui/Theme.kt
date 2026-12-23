package th.captions.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import th.captions.app.data.CaptionTheme

data class CaptionColors(val background: Color, val text: Color, val partial: Color, val accent: Color)

fun captionColors(t: CaptionTheme) = when (t) {
    CaptionTheme.DARK -> CaptionColors(Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFF9A9A9A), Color(0xFF64B5F6))
    CaptionTheme.HIGH_CONTRAST -> CaptionColors(Color(0xFF000000), Color(0xFFFFEB3B), Color(0xFFB0A060), Color(0xFF00E5FF))
    CaptionTheme.LIGHT -> CaptionColors(Color(0xFFFFFFFF), Color(0xFF000000), Color(0xFF757575), Color(0xFF1565C0))
}

@Composable
fun AppTheme(t: CaptionTheme, content: @Composable () -> Unit) {
    val c = captionColors(t)
    // Selected chips use the accent colour, so what is chosen is clear at a glance.
    val scheme = if (t == CaptionTheme.LIGHT)
        lightColorScheme(primary = c.accent, secondaryContainer = c.accent, onSecondaryContainer = Color.White, background = c.background, surface = c.background, onBackground = c.text, onSurface = c.text)
    else
        darkColorScheme(primary = c.accent, onPrimary = Color.Black, secondaryContainer = c.accent, onSecondaryContainer = Color.Black, background = c.background, surface = Color(0xFF121212), onBackground = c.text, onSurface = c.text)
    MaterialTheme(colorScheme = scheme, content = content)
}
