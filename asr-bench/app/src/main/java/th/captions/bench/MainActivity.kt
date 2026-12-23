package th.captions.bench

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.LinearLayout.LayoutParams
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import th.captions.app.asr.Accelerator
import th.captions.app.asr.ModelId
import th.captions.app.data.ModelManager
import java.io.File
import java.util.concurrent.Executors

/**
 * Speed and accuracy test of the captions app's models on this device: one button downloads what is missing
 * and runs everything. Results are also written to [resultsFile], line by line in case a run is cut short.
 *
 * With adb: am start -n th.captions.bench/.MainActivity --es run all [--es models visai,paxa] [--es threads 4,8]
 */
class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var log: TextView
    private lateinit var scroll: ScrollView
    private lateinit var live: TextView
    private lateinit var runBtn: Button
    private lateinit var models: ModelManager

    private val resultsFile get() = File(getExternalFilesDir(null), "results.txt")
    private val wavDir get() = File(getExternalFilesDir(null), "wav")
    private val ModelId.title get() = when (this) {
        ModelId.PAXA_INT8 -> "Paxa"
        ModelId.OPENTHAI_EDGE -> "OpenThai 2.1 Edge"
        ModelId.VISAI -> "VISAI OpenSpeech"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // With the screen off the CPU slows down and the numbers mean nothing.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        models = ModelManager(this)
        wavDir.mkdirs()

        runBtn = Button(this).apply { text = "ทดสอบทั้ง 3 โมเดล"; textSize = 20f; setOnClickListener { runAll() } }
        val shareBtn = Button(this).apply { text = "ส่งผล"; textSize = 20f; setOnClickListener { share() } }
        val row = LinearLayout(this).apply { addView(runBtn); addView(shareBtn) }
        live = TextView(this).apply { textSize = 22f; setTextColor(Color.WHITE); setLines(3) }
        log = TextView(this).apply { textSize = 14f; setTextColor(Color.rgb(170, 255, 170)); typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        scroll = ScrollView(this).apply { addView(log) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24); setBackgroundColor(Color.BLACK)
            addView(row)
            addView(live, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LayoutParams(MATCH_PARENT, 0, 1f))
        })

        val missing = ModelId.entries.filterNot { models.isReady(it) }
        show("แตะปุ่มเพื่อเริ่ม ใช้เวลาหลายนาที เปิดหน้าจอนี้ไว้จนขึ้นว่าเสร็จ")
        if (missing.isNotEmpty()) show("ครั้งแรกจะดาวน์โหลด ${missing.joinToString { it.title }} รวม ${missing.sumOf { models.sizeMb(it) }} MB")

        intent.getStringExtra("run")?.let {
            val ids = intent.getStringExtra("models")?.split(',')?.map { n -> ModelId.entries.first { it.dirName == n.trim() } }
            val threads = intent.getStringExtra("threads")?.split(',')?.map { t -> t.trim().toInt() }
            runAll(ids ?: ModelId.entries, threads ?: defaultThreads())
        }
    }

    private fun defaultThreads() = listOf(2, 4, Runtime.getRuntime().availableProcessors()).distinct()

    private fun show(s: String) {
        Log.i("ASRBench", s)
        ui.post { log.append(s + "\n"); scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) } }
    }
    private fun result(s: String) { show(s); resultsFile.appendText(s + "\n") }
    private fun setLive(s: String) { ui.post { live.text = s.takeLast(120) } }

    private fun pssMb(): Double { val mi = Debug.MemoryInfo(); Debug.getMemoryInfo(mi); return mi.totalPss / 1024.0 }

    /** The built-in clips, or the WAV files in [wavDir] if there are any (a .txt next to one holds its correct text). */
    private fun clips(): List<Clip> {
        val own = wavDir.listFiles { f -> f.extension.equals("wav", true) }?.sortedBy { it.name }.orEmpty()
        if (own.isNotEmpty()) return own.map { f ->
            val ref = File(f.path.substringBeforeLast('.') + ".txt")
            Clip(WavReader.read16kMono(f), if (ref.exists()) ref.readText() else "")
        }
        val refs = assets.open("clips/reference.txt").bufferedReader().readLines()
        return refs.mapIndexed { i, ref -> Clip(WavReader.read16kMono(assets.open("clips/${i + 1}.wav").use { it.readBytes() }, "${i + 1}.wav"), ref) }
    }

    private fun runAll(ids: List<ModelId> = ModelId.entries, threads: List<Int> = defaultThreads()) {
        runBtn.isEnabled = false
        worker.execute {
            try {
                val ready = ids.filter { prepare(it) }
                val clips = clips()
                resultsFile.writeText("")
                result("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${Runtime.getRuntime().availableProcessors()} cores · ${clips.sumOf { it.audio.size } / 16000} s of speech")
                result(BenchResult.HEADER)
                val texts = LinkedHashMap<String, String>()
                for (id in ready) for (t in threads) {
                    runOne(id, t, clips)?.let { texts[id.title] = it.text }
                    Thread.sleep(COOL_DOWN_MS)
                }
                // Last, because a bad GPU driver can take the whole app down.
                for (id in ready) if (id.gpuCapable) runOne(id, 4, clips, Accelerator(this))
                texts.forEach { (name, text) -> result("\n$name: $text") }
                show("\nเสร็จแล้ว แตะ \"ส่งผล\" เพื่อส่งต่อ")
            } catch (t: Throwable) {
                Log.e("ASRBench", "run failed", t)
                show("ผิดพลาด: ${t.message}")
            } finally {
                setLive("")
                ui.post { runBtn.isEnabled = true }
            }
        }
    }

    private fun prepare(id: ModelId): Boolean {
        if (models.isReady(id) || models.importFromExternal(id)) return true
        return try {
            models.download(id) { done, total -> setLive("กำลังดาวน์โหลด ${id.title} ${done * 100 / total}%") }
            true
        } catch (t: Exception) {
            show("ดาวน์โหลด ${id.title} ไม่สำเร็จ (${t.message}) แตะปุ่มอีกครั้งเพื่อโหลดต่อ")
            false
        }
    }

    private fun runOne(id: ModelId, threads: Int, clips: List<Clip>, gpu: Accelerator? = null): BenchResult? = try {
        setLive("กำลังโหลด ${id.title}")
        gpu?.forget()
        val t0 = System.nanoTime()
        id.create(models.root, threads, gpu).use { asr ->
            val loadMs = (System.nanoTime() - t0) / 1_000_000
            if (gpu != null) result("GPU test, encoder on 4 s of audio: ${gpu.result.outcome}, GPU ${gpu.result.gpuMs} ms, CPU ${gpu.result.cpuMs} ms")
            // Without a usable GPU this would only repeat the CPU run.
            if (gpu != null && gpu.result.outcome != Accelerator.Outcome.GPU) null
            else Bench.run(asr, id.title, "$threads" + if (gpu != null) " + GPU" else "", clips, loadMs, ::pssMb, ::setLive).also { result(it.row()) }
        }
    } catch (t: Throwable) {
        Log.e("ASRBench", "${id.title} failed", t)
        result("ERROR ${id.title}, $threads threads: ${t.javaClass.simpleName}: ${t.message}")
        null
    }

    private fun share() {
        if (!resultsFile.exists()) return show("ยังไม่มีผล")
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, resultsFile.readText()), "ส่งผล"))
    }

    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    private companion object { const val COOL_DOWN_MS = 5000L }
}
