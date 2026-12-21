package th.captions.bench

import java.io.File

object Models {
    val names = listOf("paxa-int8", "paxa-int4", "typhoon-int8")

    fun expectedFiles(name: String): List<String> = when (name) {
        "paxa-int8", "paxa-int4" -> {
            val p = name.substringAfter('-')
            listOf("front.fp32.onnx", "pos.fp32.onnx", "cut.fp32.onnx", "frame_encoder.$p.onnx", "syllable_reader.$p.onnx", "config.json").map { "paxa/$it" }
        }
        "typhoon-int8" -> listOf("encoder.int8.onnx", "decoder_joint.int8.onnx", "tokenizer.model").map { "typhoon/$it" }
        else -> error("unknown model $name")
    }

    fun isPresent(name: String, modelsDir: File) = expectedFiles(name).all { File(modelsDir, it).exists() }

    fun create(name: String, modelsDir: File, threads: Int): StreamingAsr = when (name) {
        "paxa-int8" -> PaxaAsr(File(modelsDir, "paxa"), "int8", threads)
        "paxa-int4" -> PaxaAsr(File(modelsDir, "paxa"), "int4", threads)
        "typhoon-int8" -> TyphoonAsr(File(modelsDir, "typhoon"), "int8", threads)
        else -> error("unknown model $name")
    }
}
