package com.gtatranslator.app

import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ภาพแถบซับ -> OCR -> รอให้ข้อความนิ่ง -> แปล -> ส่งไปแสดงผล
 * callback ทั้งหมดถูกเรียกบน main thread
 */
class SubtitlePipeline(
    settings: AppSettings,
    private val scope: CoroutineScope,
    private val onShow: (original: String, translated: String) -> Unit,
    private val onHide: () -> Unit,
    private val onStatus: (String) -> Unit,
    private val speaker: Speaker? = null,
    /** เรียกทุกครั้งที่แปลเสร็จ (ต้นฉบับ, คำแปล, เวลาที่ใช้ ms, ชื่อตัวแปล) ใช้ในโหมดทดสอบวิดีโอ */
    private val onResult: ((String, String, Long, String) -> Unit)? = null,
) {
    private val quickPreview = settings.quickPreview
    private val ocr = OcrEngine()
    private val detector = ChangeDetector()
    private val tracker = SubtitleTracker()
    private val mlkit = MlKitTranslator()
    /** ตัวแปลออนไลน์ (Claude / Gemini) ถ้าเลือกไว้และมี key */
    private val cloud: SubTranslator? = when {
        settings.translator == "claude" && settings.apiKey.isNotBlank() ->
            ClaudeTranslator(settings.apiKey, settings.claudeModel, settings.keepProfanity, settings.extraInstructions)
        settings.translator == "gemini" && settings.geminiKey.isNotBlank() ->
            GeminiTranslator(settings.geminiKey, settings.geminiModel, settings.keepProfanity, settings.extraInstructions)
        else -> null
    }
    private val cloudName = if (settings.translator == "claude") "Claude" else "Gemini"
    @Volatile private var cloudPausedUntil = 0L
    private val maxContext = settings.contextLines
    private val nano: NanoTranslator? =
        if (settings.translator != "mlkit")
            try { NanoTranslator(settings.keepProfanity, settings.extraInstructions) } catch (t: Throwable) { null }
        else null
    @Volatile private var nanoReady = false

    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 500
    }
    private val history = ArrayDeque<String>()
    private var lastText = ""
    @Volatile private var seq = 0

    suspend fun prepare() {
        try {
            main { onStatus("กำลังโหลดโมเดลแปลภาษา (ครั้งแรก ~30MB)…") }
            mlkit.prepare()
            var nanoError: String? = null
            if (nano != null) {
                nanoError = nano.prepare { msg -> scope.launch(Dispatchers.Main) { onStatus(msg) } }
                nanoReady = nanoError == null
            }
            val engine = when {
                cloud != null -> cloudName
                nanoReady -> "Gemini Nano ในเครื่อง"
                else -> "ML Kit ในเครื่อง"
            }
            main { onStatus(if (nanoError != null) "$nanoError: ใช้ $engine แทน" else "พร้อม (แปลด้วย $engine)") }
        } catch (e: Exception) {
            main { onStatus("โหลดโมเดลแปลไม่สำเร็จ: ${e.message}") }
        }
    }

    /** crop = null หมายถึงไม่มีเฟรมใหม่ (ภาพนิ่ง) ให้ใช้ข้อความเดิม */
    suspend fun process(crop: Bitmap?) {
        if (crop != null) {
            if (detector.changed(crop)) {
                lastText = try { ocr.read(crop) } catch (e: Exception) { "" }
            }
            crop.recycle()
        }
        when (val ev = tracker.update(lastText, SystemClock.elapsedRealtime())) {
            is SubtitleTracker.Event.Show -> {
                val my = ++seq
                main { onShow(ev.text, "…") }
                scope.launch {
                    val t0 = SystemClock.elapsedRealtime()
                    // ตัวแปลหลักช้า (Gemini Nano / ออนไลน์): โชว์คำแปลด่วนจาก ML Kit ก่อน แล้วค่อยแทนที่
                    if (quickPreview && !mainIsMlkit() && !isCached(ev.text)) {
                        val quick = try { mlkit.translate(ev.text, emptyList()) } catch (e: Exception) { null }
                        if (quick != null && my == seq) main { onShow(ev.text, "$quick  ⌛") }
                    }
                    val (th, engine) = translate(ev.text)
                    val ms = SystemClock.elapsedRealtime() - t0
                    main {
                        if (my == seq) {
                            onShow(ev.text, th)
                            speaker?.speak(th)
                        }
                        onResult?.invoke(ev.text, th, ms, engine)
                    }
                }
            }
            SubtitleTracker.Event.Hide -> {
                seq++
                main { onHide() }
            }
            null -> Unit
        }
    }

    private fun mainIsMlkit() = cloud == null && !nanoReady

    private fun isCached(text: String) = synchronized(this) { cache.containsKey(text.lowercase()) }

    /** @return คู่ (คำแปล, ชื่อตัวแปลที่ใช้จริง) */
    private suspend fun translate(text: String): Pair<String, String> {
        val key = text.lowercase()
        val ctx: List<String> = synchronized(this) {
            cache[key]?.let { remember(text); return it to "แคช" }
            history.toList()
        }
        val localName = if (nanoReady) "Gemini Nano" else "ML Kit"
        val local: SubTranslator = (if (nanoReady) nano else null) ?: mlkit
        val useCloud = cloud != null && SystemClock.elapsedRealtime() > cloudPausedUntil
        val primary: SubTranslator = if (useCloud) cloud!! else local
        var engine = if (useCloud) cloudName else localName
        val out = try {
            try {
                primary.translate(text, ctx).ifBlank { engine = localName; local.translate(text, ctx) }
            } catch (q: QuotaException) {
                // โควตาหมด: พักตัวแปลออนไลน์ 5 นาที แล้วแปลในเครื่องไปก่อน
                cloudPausedUntil = SystemClock.elapsedRealtime() + 5 * 60_000
                main { onStatus("${q.message}: แปลในเครื่องแทนชั่วคราว") }
                engine = localName
                local.translate(text, ctx)
            } catch (e: Exception) {
                if (primary === local) throw e
                engine = localName
                local.translate(text, ctx)
            }
        } catch (e: Exception) {
            engine = "ML Kit"
            try { mlkit.translate(text, ctx) } catch (e2: Exception) { "[แปลไม่ได้: ${e.message}]" }
        }
        synchronized(this) {
            cache[key] = out
            remember(text)
        }
        return out to engine
    }

    private fun remember(text: String) {
        history.addLast(text)
        while (history.size > maxContext) history.removeFirst()
    }

    fun close() {
        speaker?.shutdown()
        ocr.close()
        mlkit.close()
    }

    private suspend fun main(block: () -> Unit) = withContext(Dispatchers.Main) { block() }
}
