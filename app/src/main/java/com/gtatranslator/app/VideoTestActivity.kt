package com.gtatranslator.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ทดสอบด้วยวิดีโอ: เลือกคลิปเกม (เช่น อัดหน้าจอ / โหลดจาก YouTube) เล่นในแอป
 * แล้วแปลซับแบบเรียลไทม์เหมือนตอนเล่นจริง พร้อมสถิติความเร็วและบันทึกทุกบรรทัด
 */
class VideoTestActivity : AppCompatActivity() {

    private lateinit var s: AppSettings
    private lateinit var videoBox: FrameLayout
    private lateinit var texture: TextureView
    private lateinit var regionBox: View
    private lateinit var subBox: LinearLayout
    private lateinit var subOrig: TextView
    private lateinit var subTrans: TextView
    private lateinit var status: TextView
    private lateinit var stats: TextView
    private lateinit var logList: LinearLayout
    private lateinit var playBtn: TextView

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var pipeline: SubtitlePipeline? = null
    private var loop: Job? = null
    private var videoUri: Uri? = null

    private val log = mutableListOf<String>()
    private var lines = 0
    private var totalMs = 0L
    private var maxMs = 0L
    private val engineCount = linkedMapOf<String, Int>()

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) load(uri)
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        s = AppSettings(this)
        val col = Ui.screen(this)
        Ui.header(this, col, "ทดสอบด้วยวิดีโอ")
        Ui.note(col, "เลือกคลิปเกมที่มีซับภาษาอังกฤษ (เช่น คลิปอัดหน้าจอ หรือคลิปที่โหลดเก็บไว้) แอปจะเล่นคลิปและแปลซับแบบเรียลไทม์ เหมือนตอนเล่นเกมจริง", 10)
        Ui.button(col, "🎬  เลือกวิดีโอจากเครื่อง") { pickVideo.launch("video/*") }

        // ---------- จอวิดีโอ ----------
        videoBox = FrameLayout(this).apply {
            background = Ui.rounded(this@VideoTestActivity, 0xFF000000.toInt(), 16)
            clipToOutline = true
        }
        texture = TextureView(this)
        videoBox.addView(texture, FrameLayout.LayoutParams(-1, -1))
        regionBox = View(this).apply {
            background = GradientDrawable().apply {
                setColor(0x22E8508A)
                setStroke(dp(2), Ui.PINK)
                cornerRadius = Ui.dpf(this@VideoTestActivity, 6)
            }
        }
        videoBox.addView(regionBox, FrameLayout.LayoutParams(0, 0))
        subOrig = Ui.text(this, "", s.fontSize * 0.45f, 0xFFD0D0D0.toInt()).apply { gravity = Gravity.CENTER }
        subTrans = Ui.text(this, "", s.fontSize * 0.75f, 0xFFFFE14D.toInt(), true).apply {
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
        }
        subBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@VideoTestActivity, 0xC0000000.toInt(), 12, null)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            addView(subOrig); addView(subTrans)
            visibility = View.GONE
        }
        videoBox.addView(subBox, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(10), dp(10), dp(10), 0)
        })
        val emptyHint = Ui.text(this, "ยังไม่ได้เลือกวิดีโอ", 14f, Ui.SUB).apply { gravity = Gravity.CENTER }
        videoBox.addView(emptyHint, FrameLayout.LayoutParams(-1, -1))
        col.addView(videoBox, LinearLayout.LayoutParams(-1, dp(200)).apply { topMargin = dp(14) })
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                surface = Surface(st)
                videoUri?.let { startPlayer(it) }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = placeRegion()
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { surface?.release(); surface = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }

        status = Ui.note(col, "", 8)

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val r = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        controls.addView(l, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        controls.addView(r, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(controls)
        playBtn = Ui.button(l, "⏸ หยุดชั่วคราว", filled = false) { togglePlay() }
        Ui.button(r, "⟲ เริ่มใหม่", filled = false) { videoUri?.let { load(it) } }

        // ---------- ตำแหน่งซับ ----------
        Ui.section(col, "ตำแหน่งแถบซับในวิดีโอ (กรอบสีชมพู)")
        val regionCard = Ui.card(col)
        Ui.slider(regionCard, "เริ่มที่", 40, 95, s.regionTop, { "$it%" }) { s.regionTop = it; placeRegion() }
        Ui.slider(regionCard, "ความสูง", 6, 40, s.regionHeight, { "$it%" }) { s.regionHeight = it; placeRegion() }

        // ---------- สถิติ ----------
        Ui.section(col, "ผลการทดสอบ")
        val statCard = Ui.card(col)
        stats = Ui.text(this, "ยังไม่มีข้อมูล", 15f, Ui.TEXT)
        statCard.addView(stats)
        Ui.button(statCard, "📤 แชร์บันทึกการแปล", filled = false) { shareLog() }

        Ui.section(col, "บันทึกทุกบรรทัด")
        logList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(logList)
    }

    private fun load(uri: Uri) {
        videoUri = uri
        stopAll()
        log.clear(); lines = 0; totalMs = 0; maxMs = 0; engineCount.clear()
        logList.removeAllViews()
        updateStats()
        // ซ่อนข้อความ "ยังไม่ได้เลือกวิดีโอ"
        for (i in 0 until videoBox.childCount) {
            val c = videoBox.getChildAt(i)
            if (c is TextView && c.text == "ยังไม่ได้เลือกวิดีโอ") c.visibility = View.GONE
        }
        if (surface != null) startPlayer(uri)
    }

    private fun startPlayer(uri: Uri) {
        val surf = surface ?: return
        val pl = SubtitlePipeline(
            s, lifecycleScope,
            onShow = { o, t ->
                subOrig.text = o
                subOrig.visibility = if (s.showOriginal) View.VISIBLE else View.GONE
                subTrans.text = t
                subBox.visibility = View.VISIBLE
            },
            onHide = { subBox.visibility = View.GONE },
            onStatus = { status.text = it },
            onResult = { o, t, ms, engine -> addResult(o, t, ms, engine) },
        )
        pipeline = pl
        lifecycleScope.launch { pl.prepare() }

        try {
            player = MediaPlayer().apply {
                setDataSource(this@VideoTestActivity, uri)
                setSurface(surf)
                setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) fitVideo(w, h) }
                setOnPreparedListener {
                    it.start()
                    playBtn.text = "⏸ หยุดชั่วคราว"
                    startLoop()
                }
                setOnCompletionListener {
                    loop?.cancel()
                    playBtn.text = "▶ เล่น"
                    status.text = "จบคลิปแล้ว ✅"
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "เปิดวิดีโอไม่ได้: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun fitVideo(w: Int, h: Int) {
        val width = videoBox.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val height = (width.toFloat() * h / w).toInt().coerceAtMost((resources.displayMetrics.heightPixels * 0.6f).toInt())
        videoBox.layoutParams = videoBox.layoutParams.apply { this.height = height }
        videoBox.requestLayout()
        videoBox.post { placeRegion() }
    }

    private fun placeRegion() {
        val w = texture.width
        val h = texture.height
        if (w == 0 || h == 0) return
        regionBox.layoutParams = FrameLayout.LayoutParams((w * 0.9f).toInt(), (h * s.regionHeight / 100f).toInt()).apply {
            leftMargin = (w * 0.05f).toInt()
            topMargin = (h * s.regionTop / 100f).toInt()
        }
    }

    private fun startLoop() {
        loop?.cancel()
        loop = lifecycleScope.launch {
            while (isActive) {
                val p = player
                if (p != null && p.isPlaying) {
                    val frame: Bitmap? = texture.bitmap
                    if (frame != null) {
                        val top = (frame.height * s.regionTop / 100f).toInt().coerceIn(0, frame.height - 2)
                        val h = (frame.height * s.regionHeight / 100f).toInt().coerceIn(1, frame.height - top)
                        val crop = Bitmap.createBitmap(frame, (frame.width * 0.05f).toInt(), top, (frame.width * 0.9f).toInt(), h)
                        frame.recycle()
                        withContext(Dispatchers.Default) { pipeline?.process(crop) }
                    }
                }
                delay(250)
            }
        }
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) { p.pause(); playBtn.text = "▶ เล่น" }
        else { p.start(); playBtn.text = "⏸ หยุดชั่วคราว"; if (loop?.isActive != true) startLoop() }
    }

    private fun addResult(orig: String, trans: String, ms: Long, engine: String) {
        val pos = player?.currentPosition ?: 0
        val time = String.format("%d:%02d", pos / 60000, (pos / 1000) % 60)
        lines++
        if (engine != "แคช") { totalMs += ms; maxMs = maxOf(maxMs, ms) }
        engineCount[engine] = (engineCount[engine] ?: 0) + 1
        log += "[$time] ($engine ${ms}ms)\n$orig\n→ $trans"
        updateStats()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@VideoTestActivity, Ui.CARD, 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        row.addView(Ui.text(this, "$time · $engine · ${ms} ms", 12f,
            if (ms > 1500) Ui.RED else if (ms > 600) Ui.ORANGE else Ui.GREEN, true))
        row.addView(Ui.text(this, orig, 13f, Ui.SUB))
        row.addView(Ui.text(this, trans, 15f, Ui.TEXT, true))
        logList.addView(row, 0, Ui.lp(top = 8, ctx = this))
    }

    private fun updateStats() {
        if (lines == 0) { stats.text = "ยังไม่มีข้อมูล"; return }
        val translated = lines - (engineCount["แคช"] ?: 0)
        val avg = if (translated > 0) totalMs / translated else 0
        stats.text = buildString {
            append("แปลแล้ว $lines บรรทัด\n")
            append("เวลาเฉลี่ย $avg ms · ช้าสุด $maxMs ms\n")
            append("ตัวแปลที่ใช้: ")
            append(engineCount.entries.joinToString(", ") { "${it.key} ×${it.value}" })
        }
        stats.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    }

    private fun shareLog() {
        if (log.isEmpty()) { Toast.makeText(this, "ยังไม่มีบันทึก", Toast.LENGTH_SHORT).show(); return }
        val text = "GTA Translator – ผลทดสอบวิดีโอ\n${stats.text}\n\n" + log.joinToString("\n\n")
        startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "แชร์บันทึก"))
    }

    private fun stopAll() {
        loop?.cancel()
        player?.release(); player = null
        pipeline?.close(); pipeline = null
        subBox.visibility = View.GONE
    }

    override fun onPause() {
        super.onPause()
        player?.let { if (it.isPlaying) { it.pause(); playBtn.text = "▶ เล่น" } }
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }
}
