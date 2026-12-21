package th.captions.bench

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Benchmark screen.
 *  Models:  /sdcard/Android/data/th.captions.bench/files/models/{paxa,typhoon}/
 *  WAVs:    /sdcard/Android/data/th.captions.bench/files/wav/ (16 kHz PCM16 .wav files)
 */
class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var log: TextView
    private lateinit var live: TextView
    private lateinit var modelSpin: Spinner
    private lateinit var threadSpin: Spinner
    private lateinit var wavSpin: Spinner
    private lateinit var micBtn: Button
    private val micRunning = AtomicBoolean(false)

    private val modelsDir get() = File(getExternalFilesDir(null), "models")
    private val wavDir get() = File(getExternalFilesDir(null), "wav")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelsDir.mkdirs(); wavDir.mkdirs()

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24); setBackgroundColor(Color.BLACK) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modelSpin = spinner(Models.names)
        threadSpin = spinner(listOf("1", "2", "4"), selected = 1)
        wavSpin = spinner(wavFiles().map { it.name }.ifEmpty { listOf("(no wav)") })
        val fileBtn = Button(this).apply { text = "Run WAV"; setOnClickListener { runWav() } }
        val allBtn = Button(this).apply { text = "Run all"; setOnClickListener { runAll() } }
        micBtn = Button(this).apply { text = "Live mic"; setOnClickListener { toggleMic() } }
        listOf(label("Model"), modelSpin, label("Threads"), threadSpin, label("WAV"), wavSpin, fileBtn, allBtn, micBtn).forEach { row.addView(it) }
        root.addView(HorizontalScrollView(this).apply { addView(row) })

        live = TextView(this).apply { textSize = 30f; setTextColor(Color.WHITE); minLines = 2 }
        root.addView(live, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        log = TextView(this).apply { textSize = 13f; setTextColor(Color.rgb(170, 255, 170)); typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        root.addView(ScrollView(this).apply { addView(log) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        append("Models dir: ${modelsDir.absolutePath}\nWAV dir:    ${wavDir.absolutePath}\n")
        Models.names.forEach { append("  $it: " + (if (Models.isPresent(it, modelsDir)) "found" else "MISSING ${Models.expectedFiles(it)}")) }

        // adb shell am start -n th.captions.bench/.MainActivity --es run all [--es models paxa-int8,typhoon-int8] [--es threads 1,2,4]
        intent.getStringExtra("run")?.let {
            val models = intent.getStringExtra("models")?.split(',') ?: Models.names
            val threads = intent.getStringExtra("threads")?.split(',')?.map { t -> t.trim().toInt() } ?: listOf(1, 2, 4)
            runAll(models, threads)
        }
    }

    private fun spinner(items: List<String>, selected: Int = 0) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected)
    }
    private fun label(t: String) = TextView(this).apply { text = "  $t "; setTextColor(Color.LTGRAY) }
    private fun wavFiles() = wavDir.listFiles { f -> f.name.endsWith(".wav", true) }?.sortedBy { it.name } ?: emptyList()
    private fun threads() = threadSpin.selectedItem.toString().toInt()
    private fun append(s: String) { android.util.Log.i("ASRBench", s); ui.post { log.append(s + "\n") } }
    private fun setLive(s: String) { ui.post { live.text = s.takeLast(300) } }

    private fun load(name: String, threads: Int): Pair<StreamingAsr, Long> {
        val t0 = SystemClock.elapsedRealtime()
        val asr = Models.create(name, modelsDir, threads)
        return asr to SystemClock.elapsedRealtime() - t0
    }

    private fun runWav() {
        val wav = wavFiles().firstOrNull { it.name == wavSpin.selectedItem } ?: return append("No WAV selected")
        val name = modelSpin.selectedItem.toString(); val th = threads()
        worker.execute { benchOne(name, th, wav) }
    }

    private fun runAll(models: List<String> = Models.names, threadsList: List<Int> = listOf(1, 2, 4)) = worker.execute {
        val wavs = wavFiles()
        if (wavs.isEmpty()) return@execute append("No WAVs in ${wavDir.absolutePath}")
        for (name in models) for (th in threadsList) for (w in wavs) benchOne(name, th, w)
        append("== Run all finished")
    }

    private fun benchOne(name: String, th: Int, wav: File) {
        try {
            val audio = WavReader.read16kMono(wav)
            val (asr, loadMs) = load(name, th)
            asr.use {
                append("-- ${wav.name}")
                val r = Bench.runFile(it, audio, th, loadMs) { p -> setLive(p) }
                setLive(r.text)
                append(r.report())
            }
        } catch (t: Throwable) {
            append("ERROR $name: ${t.javaClass.simpleName}: ${t.message}\n" + t.stackTrace.take(6).joinToString("\n") { "   at $it" })
        }
    }

    private fun toggleMic() {
        if (micRunning.get()) { micRunning.set(false); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        micRunning.set(true); micBtn.text = "Stop mic"
        val name = modelSpin.selectedItem.toString(); val th = threads()
        worker.execute { runMic(name, th) }
    }

    /**
     * Captures from the mic on its own thread and feeds the model on this one.
     * "Lag" = audio captured but not yet processed. If it keeps growing, the model is slower than real time.
     */
    @SuppressLint("MissingPermission")
    private fun runMic(name: String, th: Int) {
        try {
            val (asr, loadMs) = load(name, th)
            append("-- live mic $name threads=$th (load $loadMs ms)")
            val n = asr.chunkSamples
            val queue = LinkedBlockingQueue<FloatArray>()
            val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, n * 4))
            val capture = Thread {
                val buf = ShortArray(n)
                rec.startRecording()
                while (micRunning.get()) {
                    var got = 0
                    while (got < n && micRunning.get()) { val r = rec.read(buf, got, n - got); if (r <= 0) break; got += r }
                    if (got == n) queue.put(FloatArray(n) { buf[it] / 32768f })
                }
                rec.stop(); rec.release()
            }.apply { start() }
            asr.use {
                var maxLagMs = 0.0; var chunks = 0; var compute = 0.0
                while (micRunning.get() || queue.isNotEmpty()) {
                    val c = queue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    val t0 = SystemClock.elapsedRealtimeNanos()
                    val text = it.accept(c)
                    compute += (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
                    chunks++
                    maxLagMs = maxOf(maxLagMs, queue.size * n / 16.0)
                    setLive(text)
                }
                val text = it.finish()
                capture.join()
                setLive(text)
                val audioSec = chunks * n / 16000.0
                append("live: audio %.1f s · RTF %.3f · max backlog %.0f ms · PSS %.0f MB".format(audioSec, compute / 1000 / audioSec.coerceAtLeast(0.001), maxLagMs, Bench.pssMb()))
                append("text: $text")
            }
        } catch (t: Throwable) {
            append("ERROR mic $name: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            micRunning.set(false)
            ui.post { micBtn.text = "Live mic" }
        }
    }

    override fun onDestroy() { micRunning.set(false); worker.shutdown(); super.onDestroy() }
}
