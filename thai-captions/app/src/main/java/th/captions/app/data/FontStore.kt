package th.captions.app.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/** Keeps the one caption font the user imported from a .ttf/.otf file. */
class FontStore(private val ctx: Context) {
    private val file = File(ctx.filesDir, "fonts/custom.ttf")

    fun exists() = file.exists()

    fun typeface(): Typeface? = if (file.exists()) runCatching { Typeface.Builder(file).build() }.getOrNull() else null

    /** Copies the picked file in and checks Android can load it. Returns its display name, or null if it isn't a usable font. */
    fun import(uri: Uri): String? {
        val tmp = File(ctx.filesDir, "fonts/import.tmp")
        tmp.parentFile?.mkdirs()
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return null
            runCatching { Typeface.Builder(tmp).build() }.getOrNull() ?: return null
            if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true) }
            displayName(uri)
        } catch (e: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }

    private fun displayName(uri: Uri): String =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }?.substringBeforeLast('.') ?: "font"
}
