package th.captions.app.asr

import ai.onnxruntime.*
import ai.onnxruntime.providers.NNAPIFlags
import java.io.File
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.util.EnumSet

object Ort {
    val env: OrtEnvironment = OrtEnvironment.getEnvironment()

    fun session(file: File, threads: Int): OrtSession = session(file, threads) {}

    /** Opens [file] through NNAPI, which needs every input size fixed: [dims] gives the ones the model leaves open. */
    fun nnapiSession(file: File, threads: Int, dims: Map<String, Long>): OrtSession = session(file, threads) {
        dims.forEach { (name, size) -> setSymbolicDimensionValue(name, size) }
        // What the GPU cannot do goes to ONNX Runtime's own CPU code, which is faster than NNAPI's.
        addNnapi(EnumSet.of(NNAPIFlags.CPU_DISABLED, NNAPIFlags.USE_FP16))
    }

    private fun session(file: File, threads: Int, more: OrtSession.SessionOptions.() -> Unit): OrtSession {
        require(file.exists()) { "Missing model file: ${file.absolutePath}" }
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            more()
        }
        return env.createSession(file.absolutePath, opts)
    }

    fun f32(data: FloatArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)
    fun i64(data: LongArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(data), shape)
    fun i32(data: IntArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, IntBuffer.wrap(data), shape)
    fun scalarI64(v: Long): OnnxTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(v)), longArrayOf())

    /** Runs a session, copies every output to a float array, and closes all tensors. */
    fun run(sess: OrtSession, inputs: Map<String, OnnxTensor>): List<Pair<FloatArray, LongArray>> {
        try {
            sess.run(inputs).use { res ->
                return (0 until res.size()).map { i ->
                    val t = res.get(i) as OnnxTensor
                    val shape = t.info.shape
                    val arr = when (t.info.type) {
                        OnnxJavaType.FLOAT -> t.floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }
                        OnnxJavaType.INT64 -> t.longBuffer.let { b -> FloatArray(b.remaining()) { b.get(it).toFloat() } }
                        OnnxJavaType.INT32 -> t.intBuffer.let { b -> FloatArray(b.remaining()) { b.get(it).toFloat() } }
                        else -> FloatArray(0)
                    }
                    arr to shape
                }
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    fun inputShape(sess: OrtSession, name: String): LongArray =
        (sess.inputInfo[name]!!.info as TensorInfo).shape.map { if (it < 0) 1L else it }.toLongArray()
}
