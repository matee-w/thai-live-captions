package th.captions.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.ViewConfiguration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import th.captions.app.asr.Accelerator
import th.captions.app.asr.ModelId
import th.captions.app.asr.Recognizer
import th.captions.app.data.History
import java.io.File
import java.util.Date
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class Status { IDLE, LOADING, RUNNING, STOPPING, ERROR }

data class CaptionState(
    val status: Status = Status.IDLE,
    val final: String = "",
    val partial: String = "",
    val elapsedSec: Int = 0,
    val lagMs: Int = 0,
    val error: String? = null,
    /** True when the last session ended by itself after the silence timeout. */
    val autoStopped: Boolean = false,
    /** Mic loudness for the level meter, 0 (≤ -60 dBFS) to 1 (0 dBFS). */
    val level: Float = 0f,
)

/**
 * Mic → speech model → captions. Capture and recognition run on two threads joined by a queue,
 * so a slow step never drops audio; the queue length is shown as lag.
 */
class CaptionEngine(private val ctx: Context, private val modelsDir: File, private val history: History, private val accelerator: Accelerator) {
    private val _state = MutableStateFlow(CaptionState())
    val state: StateFlow<CaptionState> = _state

    private var asr: Recognizer? = null
    private var asrKey: Triple<ModelId, Int, Boolean>? = null
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null

    /** The session that just ended, so starting again within [RESUME_MS] carries on with it. */
    private class Previous(val startedAt: Date, val durationSec: Int, val text: String, val endedAt: Long)
    @Volatile private var previous: Previous? = null

    fun start(model: ModelId, inputId: Int, noiseSuppression: Boolean, threads: Int, gpu: Boolean, autoStopSec: Int, spaceAfterMs: Int, lineAfterMs: Int) {
        if (worker?.isAlive == true) return
        running.set(true)
        // A transcript deleted from the history must not come back, so then this is a new session.
        val resumed = previous?.takeIf { SystemClock.elapsedRealtime() - it.endedAt <= RESUME_MS && history.exists(it.startedAt) }
        previous = null
        _state.value = CaptionState(status = Status.LOADING, final = resumed?.text.orEmpty(), elapsedSec = resumed?.durationSec ?: 0)
        worker = Thread({ run(resumed, model, inputId, noiseSuppression, threads, gpu && model.gpuCapable, autoStopSec, spaceAfterMs, lineAfterMs) }, "captions").apply { start() }
    }

    /** The last session is still closing the microphone, so [start] would do nothing yet. */
    val ending get() = !running.get() && worker?.isAlive == true

    fun stop() {
        if (running.compareAndSet(true, false)) _state.value = _state.value.copy(status = Status.STOPPING)
    }

    fun clear() {
        if (worker?.isAlive == true) return
        previous = null
        _state.value = CaptionState()
    }

    /** Saves a finished session and remembers it in case captions start again right away. */
    private fun save(startedAt: Date, durationSec: Int, text: String) {
        history.save(startedAt, durationSec, text)
        previous = if (text.isBlank()) null else Previous(startedAt, durationSec, text, SystemClock.elapsedRealtime())
    }

    @SuppressLint("MissingPermission")
    private fun run(resumed: Previous?, model: ModelId, inputId: Int, noiseSuppression: Boolean, threads: Int, gpu: Boolean, autoStopSec: Int, spaceAfterMs: Int, lineAfterMs: Int) {
        val am = ctx.getSystemService(AudioManager::class.java)
        var rec: AudioRecord? = null
        var ns: NoiseSuppressor? = null
        var bt = false
        val startedAt = resumed?.startedAt ?: Date()
        try {
            val key = Triple(model, threads, gpu)
            val engine = asr?.takeIf { asrKey == key } ?: run {
                asr?.close(); asr = null
                model.create(modelsDir, threads, accelerator.takeIf { gpu }).also { asr = it; asrKey = key }
            }
            engine.reset()

            val device = if (inputId >= 0) AudioInputs.find(ctx, inputId) else null
            if (device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) { bt = true; startBluetooth(am, device) }

            val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SR))
            check(rec.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not be opened" }
            device?.let { rec.preferredDevice = it }
            if (noiseSuppression && NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }

            val queue = LinkedBlockingQueue<FloatArray>()
            val r = rec
            val level = java.util.concurrent.atomic.AtomicInteger(0)
            val capture = Thread({
                val buf = ShortArray(PIECE)
                r.startRecording()
                while (running.get()) {
                    var got = 0
                    while (got < PIECE && running.get()) { val n = r.read(buf, got, PIECE - got); if (n <= 0) break; got += n }
                    if (got > 0) {
                        val piece = FloatArray(got) { buf[it] / 32768f }
                        var sum = 0.0
                        for (x in piece) sum += x * x
                        val db = 10 * Math.log10(sum / got + 1e-10)
                        level.set(((db + 60) / 60).coerceIn(0.0, 1.0).times(1000).toInt())
                        queue.put(piece)
                    }
                }
                r.stop()
            }, "capture").apply { start() }

            val t0 = SystemClock.elapsedRealtime() - (resumed?.durationSec ?: 0) * 1000L
            // stop() may have been called while loading; don't overwrite its status.
            if (running.get()) _state.value = _state.value.copy(status = Status.RUNNING)
            // Silence = no change in the recognised text, counted in audio time. Background noise
            // in a café is never quiet, so the text is a better signal than loudness.
            val autoStopSamples = autoStopSec.toLong() * SR
            var sinceChange = 0L
            var lastText = ""
            var autoStopped = false
            var pauseReached = 0L
            val pauses = PauseFormatter(spaceAfterMs * SR / 1000L, lineAfterMs * SR / 1000L)
            val quiet = QuietCheck()
            val stopNoise = StopNoise((ViewConfiguration.getLongPressTimeout() + 300L) * SR / 1000)
            // A resumed session goes on below its earlier text.
            val joint = if (lineAfterMs > 0) "\n" else "  "
            fun afterEarlier(text: String, partial: String = "") = when {
                resumed == null -> text
                text.isEmpty() && partial.isEmpty() -> resumed.text
                else -> resumed.text + joint + text
            }
            while (running.get() || queue.isNotEmpty()) {
                val piece = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                var cap = engine.accept(piece)
                quiet.add(piece)
                val now = cap.final + cap.partial
                if (now != lastText) { lastText = now; sinceChange = 0; pauseReached = 0 } else sinceChange += piece.size
                for (g in engine.gaps) if (quiet.isPause(g.samples, g.behind, over = true)) pauses.onSilence(cap.final.take(g.pos), g.samples)
                // Word times are exact where the model has them; otherwise go by unchanged text.
                val step = pauses.nextStep(pauseReached)
                val silence = engine.silence
                val paused = if (silence == null) sinceChange >= step else silence >= step && quiet.isPause(silence, engine.undecoded)
                if (paused) engine.confirmSilence(step)?.let {
                    cap = it
                    pauses.onSilence(it.final, step)
                    pauseReached = step
                }
                stopNoise.onText(cap.final, cap.partial, piece.size)
                if (autoStopSamples > 0 && sinceChange - engine.undecoded >= autoStopSamples && running.get()) {
                    autoStopped = true
                    running.set(false)
                }
                val noise = StopNoise.isBareVowel(cap.final + cap.partial)
                val shown = if (noise) "" else pauses.format(cap.final)
                val partial = if (noise) "" else if (shown.lastOrNull()?.isWhitespace() == true) cap.partial.trimStart() else cap.partial
                val st = _state.value
                _state.value = st.copy(
                    final = afterEarlier(shown, partial), partial = partial,
                    elapsedSec = ((SystemClock.elapsedRealtime() - t0) / 1000).toInt(),
                    lagMs = queue.size * PIECE * 1000 / SR,
                    level = level.get() / 1000f,
                )
            }
            capture.join()
            val text = afterEarlier(pauses.format(stopNoise.clean(engine.finish())).trimEnd())
            val dur = ((SystemClock.elapsedRealtime() - t0) / 1000).toInt()
            save(startedAt, dur, text)
            _state.value = _state.value.copy(status = Status.IDLE, final = text, partial = "", lagMs = 0, level = 0f, elapsedSec = dur, autoStopped = autoStopped)
        } catch (t: Throwable) {
            Log.e("Captions", "engine failed", t)
            // Keep what was already captioned.
            val st = _state.value
            runCatching { save(startedAt, st.elapsedSec, (st.final + st.partial).trimEnd()) }
            _state.value = st.copy(status = Status.ERROR, final = st.final + st.partial, partial = "", level = 0f, error = t.message ?: t.javaClass.simpleName)
        } finally {
            running.set(false)
            ns?.release()
            rec?.release()
            if (bt) stopBluetooth(am)
        }
    }

    @Suppress("DEPRECATION")
    private fun startBluetooth(am: AudioManager, device: AudioDeviceInfo) {
        if (Build.VERSION.SDK_INT >= 31) {
            am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                ?.let { am.setCommunicationDevice(it) }
        } else {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.startBluetoothSco(); am.isBluetoothScoOn = true
            // SCO takes a moment to connect.
            val until = SystemClock.elapsedRealtime() + 3000
            while (!am.isBluetoothScoOn && SystemClock.elapsedRealtime() < until) Thread.sleep(100)
            Thread.sleep(500)
        }
    }

    @Suppress("DEPRECATION")
    private fun stopBluetooth(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
        else { am.isBluetoothScoOn = false; am.stopBluetoothSco(); am.mode = AudioManager.MODE_NORMAL }
    }

    fun release() { stop(); worker?.join(3000); asr?.close(); asr = null }

    companion object {
        const val SR = 16000
        const val PIECE = 1600 // 100 ms
        /** Starting again this soon after stopping keeps the text on screen and carries on with it. */
        const val RESUME_MS = 5000L
    }
}
