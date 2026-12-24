package th.captions.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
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

        private fun show(ctx: Context, manager: AppWidgetManager, id: Int) {
            val texts = Settings.localized(ctx)
            val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val views = RemoteViews(ctx.packageName, R.layout.widget).apply {
                setTextViewText(R.id.widget_title, texts.getString(R.string.app_name))
                setTextViewText(R.id.widget_hint, texts.getString(R.string.widget_hint))
                setContentDescription(android.R.id.background, texts.getString(R.string.widget_desc))
                // Some launchers report no size at first.
                setViewVisibility(R.id.widget_text, if (width in 1 until TEXT_WIDTH) View.GONE else View.VISIBLE)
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
