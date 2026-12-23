package th.captions.app.data

import android.content.Context
import th.captions.app.asr.ModelId
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Speech model files (licences are listed in Settings, About), kept in app-private storage.
 * A model is ready when all its files are present with the expected sizes.
 * Sources, in order: already installed → pushed with adb to the app's external files dir → downloaded once.
 */
class ModelManager(private val ctx: Context) {
    val root = File(ctx.filesDir, "models")

    class Spec(val base: String, val files: Map<String, Long>) {
        val totalBytes get() = files.values.sum()
    }

    fun dir(id: ModelId) = File(root, id.dirName)

    fun isReady(id: ModelId) = SPECS.getValue(id).files.all { (n, sz) -> File(dir(id), n).length() == sz }

    fun sizeMb(id: ModelId) = (SPECS.getValue(id).totalBytes / 1_000_000).toInt()

    /** Deletes files of models this version no longer offers. */
    fun removeUnused() {
        val used = ModelId.entries.map { it.dirName }
        root.listFiles { f -> f.isDirectory && f.name !in used }?.forEach { it.deleteRecursively() }
    }

    /** Copies model files pushed with adb, if all are there. */
    fun importFromExternal(id: ModelId): Boolean {
        val ext = ctx.getExternalFilesDir("models/${id.dirName}") ?: return false
        val spec = SPECS.getValue(id)
        if (!spec.files.all { (n, sz) -> File(ext, n).length() == sz }) return false
        dir(id).mkdirs()
        spec.files.keys.forEach { n -> File(ext, n).copyTo(File(dir(id), n), overwrite = true) }
        return isReady(id)
    }

    /** Blocking download with progress (bytes done, bytes total). */
    fun download(id: ModelId, onProgress: (Long, Long) -> Unit) {
        val spec = SPECS.getValue(id)
        val dir = dir(id).apply { mkdirs() }
        val total = spec.totalBytes
        var done = spec.files.entries.sumOf { (n, sz) -> if (File(dir, n).length() == sz) sz else 0L }
        for ((name, size) in spec.files) {
            val dst = File(dir, name)
            if (dst.length() == size) continue
            // A large file goes on from where an interrupted download stopped.
            val tmp = File(dir, "$name.part").apply { if (length() >= size) delete() }
            val have = tmp.length()
            val conn = URL("${spec.base}/$name").openConnection() as HttpURLConnection
            conn.connectTimeout = 15000; conn.readTimeout = 30000; conn.instanceFollowRedirects = true
            if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
            try {
                val resumed = have > 0 && conn.responseCode == 206
                check(resumed || conn.responseCode == 200) { "HTTP ${conn.responseCode} for $name" }
                conn.inputStream.use { input ->
                    FileOutputStream(tmp, resumed).use { out ->
                        if (resumed) done += have
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val r = input.read(buf); if (r < 0) break
                            out.write(buf, 0, r); done += r; onProgress(done, total)
                        }
                    }
                }
            } finally { conn.disconnect() }
            val got = tmp.length()
            if (got > size) tmp.delete()
            check(got == size) { "Size mismatch for $name: $got != $size" }
            check(tmp.renameTo(dst)) { "Could not save $name" }
        }
    }

    companion object {
        val SPECS = mapOf(
            ModelId.PAXA_INT8 to Spec(
                "https://huggingface.co/pythainlp/pythaiasr-paxa-poopeyasr-50m-onnx/resolve/main",
                linkedMapOf(
                    "config.json" to 1_109L,
                    "front.fp32.onnx" to 1_615_657L,
                    "pos.fp32.onnx" to 1_146_067L,
                    "cut.fp32.onnx" to 5_254_751L,
                    "frame_encoder.int8.onnx" to 14_459_287L,
                    "syllable_reader.int8.onnx" to 34_775_520L,
                ),
            ),
            ModelId.OPENTHAI_EDGE to Spec(
                "https://huggingface.co/iapp/OpenThai2.1-ASR-Edge-20261205/resolve/3791e157165e9f72d1c7010858de5228203be860/onnx",
                linkedMapOf(
                    "tokenizer.model" to 41_929L,
                    "decoder_joint.onnx" to 25_941_828L,
                    "encoder.onnx" to 115_283_854L,
                ),
            ),
            ModelId.VISAI to Spec(
                "https://huggingface.co/pythainlp/pythaiasr-visai-openspeech-streaming-flash-preview-onnx/resolve/b35abbf0f09cd01d791ca58be16138ba3caad6d6",
                linkedMapOf(
                    "tokenizer.model" to 437_113L,
                    "frontend.fp32.onnx" to 1_147_710L,
                    "encoder_chunk_c14.int8.onnx" to 266_346_058L,
                ),
            ),
        )
    }
}
