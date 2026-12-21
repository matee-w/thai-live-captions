package th.captions.app.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

enum class InputKind { BUILTIN, WIRED, USB, BLUETOOTH }

data class InputDevice(val id: Int, val kind: InputKind, val name: String)

object AudioInputs {
    /** Microphones the app can record from, built-in first. */
    fun list(ctx: Context): List<InputDevice> {
        val am = ctx.getSystemService(AudioManager::class.java)
        val out = am.getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { d ->
            val kind = when (d.type) {
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> InputKind.BUILTIN
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> InputKind.WIRED
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> InputKind.USB
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> InputKind.BLUETOOTH
                else -> null
            } ?: return@mapNotNull null
            InputDevice(d.id, kind, d.productName?.toString().orEmpty())
        }
        // Tablets often list several built-in mics; keep one.
        val builtin = out.firstOrNull { it.kind == InputKind.BUILTIN }
        return listOfNotNull(builtin) + out.filter { it.kind != InputKind.BUILTIN }
    }

    fun find(ctx: Context, id: Int): AudioDeviceInfo? =
        ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == id }
}
