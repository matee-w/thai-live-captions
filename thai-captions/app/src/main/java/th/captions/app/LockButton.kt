package th.captions.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import th.captions.app.data.Settings

/**
 * A start button on the lock screen, for the many devices that allow no widgets there: a silent notification
 * that stays. Tapping it unlocks the device as usual, opens the app and starts captions.
 */
object LockButton {
    private const val CHANNEL = "lock_button"
    private const val ID = 1

    /** Shows or removes the button to match the setting. */
    fun refresh(ctx: Context) {
        val manager = ctx.getSystemService(NotificationManager::class.java)
        if (!Settings.lockButton(ctx)) { manager.cancel(ID); return }
        val texts = Settings.localized(ctx)
        // Low importance would be tidied away from the lock screen on many devices, so normal but without a sound.
        manager.createNotificationChannel(NotificationChannel(CHANNEL, texts.getString(R.string.lock_button), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null); enableVibration(false); setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        manager.notify(ID, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setColor(0xFF1565C0.toInt())
            .setContentTitle(texts.getString(R.string.lock_button_title))
            .setContentText(texts.getString(R.string.widget_desc))
            .setContentIntent(MainActivity.startIntent(ctx))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
            .build())
    }

    fun allowed(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
}

/** Notifications are gone after a restart or an update. Being woken is enough: [App] puts the button back. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = Unit
}
