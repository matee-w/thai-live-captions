package th.captions.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import th.captions.app.data.Settings

/**
 * Home screen button, also for the lock screen where the device allows widgets there: one tap opens the app and
 * starts captions. Tall sizes have the microphone above the text, low ones beside it, narrow ones no text.
 */
class CaptionWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { show(ctx, manager, it) }

    override fun onAppWidgetOptionsChanged(ctx: Context, manager: AppWidgetManager, id: Int, options: Bundle) = show(ctx, manager, id)

    companion object {
        // Sizes in dp, and sp for text; they match the two layouts.
        private const val PADDING = 16
        /** The microphone and the gap beside it, in the low layout. */
        private const val ICON_SPACE = 56
        /** Below these widths the text would be cut off. */
        private const val LOW_TEXT_WIDTH = 150
        private const val TALL_TEXT_WIDTH = 110
        /** Room for each sp of text size: width of the two texts, and height of a line. */
        private const val NAME_WIDTH = 6.7f
        private const val HINT_WIDTH = 5.6f
        private const val LINE_HEIGHT = 1.4f

        private fun show(ctx: Context, manager: AppWidgetManager, id: Int) {
            // Launchers give the size upright as smallest width and largest height, and the other way round for landscape.
            val size = manager.getAppWidgetOptions(id)
            val upright = views(ctx, size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
            val landscape = views(ctx, size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
            manager.updateAppWidget(id, RemoteViews(landscape, upright))
        }

        /** Some launchers report no size (0) at first; that gets the low layout with text. */
        private fun views(ctx: Context, width: Int, height: Int): RemoteViews {
            val texts = Settings.localized(ctx)
            val res = ctx.resources
            val scale = res.configuration.fontScale
            val tall = width >= TALL_TEXT_WIDTH && height >= PADDING + 74 + 64 * scale
            return RemoteViews(ctx.packageName, if (tall) R.layout.widget_tall else R.layout.widget).apply {
                setTextViewText(R.id.widget_title, texts.getString(R.string.app_name))
                setTextViewText(R.id.widget_hint, texts.getString(R.string.widget_hint))
                setContentDescription(android.R.id.background, texts.getString(R.string.widget_desc))
                setOnClickPendingIntent(android.R.id.background, MainActivity.startIntent(ctx))

                // Text gets smaller rather than cut off.
                val nameSize = if (tall) 24f else 18f
                val hintSize = if (tall) 16f else 14f
                val name = nameSize * NAME_WIDTH * scale
                val beside = width - PADDING - if (tall) 0 else ICON_SPACE
                // Low layout: space after the text to balance the microphone brings it to the middle of the widget,
                // unless the name would get much smaller for it.
                val balance = if (!tall && beside - ICON_SPACE >= name * 0.75f) ICON_SPACE else 0
                val room = beside - balance
                val low = if (!tall && height > 0) (height - PADDING) / ((nameSize + hintSize) * LINE_HEIGHT * scale) else 1f
                fun fit(needed: Float) = (if (width > 0) minOf(room / needed, low) else low).coerceIn(0.3f, 1f)
                setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, nameSize * fit(name))
                setTextViewTextSize(R.id.widget_hint, TypedValue.COMPLEX_UNIT_SP, hintSize * fit(hintSize * HINT_WIDTH * scale))
                if (!tall) {
                    setViewVisibility(R.id.widget_text, if (width in 1 until LOW_TEXT_WIDTH) View.GONE else View.VISIBLE)
                    setViewPadding(R.id.widget_text, 0, 0, (balance * res.displayMetrics.density).toInt(), 0)
                }
            }
        }

        private fun component(ctx: Context) = ComponentName(ctx, CaptionWidget::class.java)

        /** Redraws the widgets, for a change of language. */
        fun refresh(ctx: Context) {
            val manager = AppWidgetManager.getInstance(ctx) ?: return
            manager.getAppWidgetIds(component(ctx)).forEach { show(ctx, manager, it) }
        }

        fun canAdd(ctx: Context) = AppWidgetManager.getInstance(ctx)?.isRequestPinAppWidgetSupported == true

        /** Asks the launcher to add the widget; the user confirms there. */
        fun add(ctx: Context) { AppWidgetManager.getInstance(ctx)?.requestPinAppWidget(component(ctx), null, null) }
    }
}
