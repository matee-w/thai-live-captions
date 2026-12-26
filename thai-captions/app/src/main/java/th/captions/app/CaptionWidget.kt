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

/** Home screen button, also for the lock screen where the device allows widgets there: one tap opens the app and starts captions. Narrow sizes show only the microphone. */
class CaptionWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { show(ctx, manager, it) }

    override fun onAppWidgetOptionsChanged(ctx: Context, manager: AppWidgetManager, id: Int, options: Bundle) = show(ctx, manager, id)

    companion object {
        /** Below this width (dp) the name would be cut off. */
        private const val TEXT_WIDTH = 150

        /** The microphone and the gap beside it (dp). */
        private const val ICON_SPACE = 56

        /** Both side paddings (dp). */
        private const val PADDING = 16

        /** Room for the app's name at its full size (dp, sp). */
        private const val NAME_WIDTH = 120
        private const val NAME_SIZE = 18f

        private fun show(ctx: Context, manager: AppWidgetManager, id: Int) {
            val texts = Settings.localized(ctx)
            val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val views = RemoteViews(ctx.packageName, R.layout.widget).apply {
                setTextViewText(R.id.widget_title, texts.getString(R.string.app_name))
                setTextViewText(R.id.widget_hint, texts.getString(R.string.widget_hint))
                setContentDescription(android.R.id.background, texts.getString(R.string.widget_desc))
                // Some launchers report no size at first.
                setViewVisibility(R.id.widget_text, if (width in 1 until TEXT_WIDTH) View.GONE else View.VISIBLE)
                // Where there is room, as much space after the text as the microphone takes before it, so that the
                // text is in the middle of the widget. Otherwise it is in the middle of what is left.
                val res = ctx.resources
                val name = NAME_WIDTH * res.configuration.fontScale
                val room = width >= PADDING + 2 * ICON_SPACE + name
                setViewPadding(R.id.widget_text, 0, 0, if (room) (ICON_SPACE * res.displayMetrics.density).toInt() else 0, 0)
                // In a narrow widget the name gets smaller rather than cut off.
                val fit = if (width > 0) ((width - PADDING - ICON_SPACE) / name).coerceIn(0.5f, 1f) else 1f
                setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, NAME_SIZE * fit)
                setOnClickPendingIntent(android.R.id.background, MainActivity.startIntent(ctx))
            }
            manager.updateAppWidget(id, views)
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
