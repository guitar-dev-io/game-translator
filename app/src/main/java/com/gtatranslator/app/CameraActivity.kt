package com.gtatranslator.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors

/** ส่องกล้องมือถือไปที่จอทีวี -> อ่านซับในกรอบ -> แปล */
class CameraActivity : AppCompatActivity() {

    private lateinit var s: AppSettings
    private lateinit var pipeline: SubtitlePipeline
    private lateinit var box: RegionBoxView
    private lateinit var orig: TextView
    private lateinit var trans: TextView
    private lateinit var subBox: LinearLayout
    private lateinit var status: TextView
    private lateinit var previewView: PreviewView
    private lateinit var controls: LinearLayout
    private var speaker: Speaker? = null
    private var subtitleMode = false
    private var dimmed = false
    private val executor = Executors.newSingleThreadExecutor()
    private var lastRun = 0L

    private val camPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) startCamera() else { Toast.makeText(this, "ต้องอนุญาตกล้อง", Toast.LENGTH_LONG).show(); finish() }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        s = AppSettings(this)
        setContentView(buildUi())

        speaker = Speaker(this, s.voiceRate / 10f) { status.text = it }.also { it.enabled = s.voiceEnabled }
        pipeline = SubtitlePipeline(
            s, lifecycleScope,
            onShow = { o, t ->
                orig.text = o
                orig.visibility = if (s.showOriginal) View.VISIBLE else View.GONE
                trans.text = t
                subBox.visibility = View.VISIBLE
            },
            onHide = { subBox.visibility = View.GONE },
            onStatus = { status.text = it },
            speaker = speaker,
        )
        lifecycleScope.launch { pipeline.prepare() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            startCamera()
        else camPermission.launch(Manifest.permission.CAMERA)
    }

    private fun buildUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val preview = PreviewView(this).also { previewView = it }.apply {
            id = R_PREVIEW
            scaleType = PreviewView.ScaleType.FIT_CENTER
            // TextureView: ซ่อนภาพได้ในโหมดจอคำบรรยาย
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        box = RegionBoxView(this, s)
        root.addView(box, FrameLayout.LayoutParams(-1, -1))

        orig = TextView(this).apply {
            setTextColor(0xFFD0D0D0.toInt()); gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, s.fontSize * 0.6f)
        }
        trans = TextView(this).apply {
            setTextColor(0xFFFFE14D.toInt()); gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, s.fontSize.toFloat()); paint.isFakeBoldText = true
        }
        subBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 10, 24, 10)
            background = GradientDrawable().apply { setColor(0xC8000000.toInt()); cornerRadius = 20f }
            addView(orig); addView(trans)
            visibility = View.GONE
        }
        root.addView(subBox, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(60, 24, 60, 0) })

        status = TextView(this).apply { setTextColor(0xFF88FF88.toInt()); textSize = 12f; setPadding(16, 4, 16, 4) }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))

        // แถบปรับกรอบซับ (มุมขวาล่าง)
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x88000000.toInt()); setPadding(16, 8, 16, 8)
        }
        fun slider(label: String, min: Int, max: Int, v: Int, save: (Int) -> Unit) {
            controls.addView(TextView(this).apply { text = label; setTextColor(Color.WHITE); textSize = 11f })
            controls.addView(SeekBar(this).apply {
                this.max = max - min; progress = v - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar?, p: Int, u: Boolean) { save(p + min); box.invalidate() }
                    override fun onStartTrackingTouch(b: SeekBar?) {}
                    override fun onStopTrackingTouch(b: SeekBar?) {}
                })
            }, LinearLayout.LayoutParams(420, -2))
        }
        slider("ตำแหน่งกรอบ", 5, 85, s.camBoxTop) { s.camBoxTop = it }
        slider("ความสูงกรอบ", 8, 45, s.camBoxHeight) { s.camBoxHeight = it }
        root.addView(controls, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END))

        // ปุ่มลัด (ล่างกลาง)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: String, onClick: (Button) -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; textSize = 12f; alpha = 0.85f
            setOnClickListener { onClick(this) }
        }.also { actions.addView(it) }
        action("🖥 จอคำบรรยาย") { b ->
            setSubtitleMode(!subtitleMode)
            b.text = if (subtitleMode) "📷 กลับไปจอกล้อง" else "🖥 จอคำบรรยาย"
        }
        action("🌙 หรี่จอ") { b ->
            dimmed = !dimmed
            window.attributes = window.attributes.apply {
                screenBrightness = if (dimmed) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            b.text = if (dimmed) "☀️ สว่างปกติ" else "🌙 หรี่จอ"
        }
        action(if (s.voiceEnabled) "🔊 พากย์: เปิด" else "🔇 พากย์: ปิด") { b ->
            s.voiceEnabled = !s.voiceEnabled
            speaker?.enabled = s.voiceEnabled
            if (!s.voiceEnabled) speaker?.stop()
            b.text = if (s.voiceEnabled) "🔊 พากย์: เปิด" else "🔇 พากย์: ปิด"
        }
        root.addView(actions, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        return root
    }

    /** จอคำบรรยาย: ซ่อนภาพกล้อง แสดงคำแปลตัวใหญ่กลางจอ (กล้องยังอ่านซับอยู่) วางมือถือไว้ข้างทีวีได้ */
    private fun setSubtitleMode(on: Boolean) {
        subtitleMode = on
        previewView.alpha = if (on) 0f else 1f
        box.visibility = if (on) View.GONE else View.VISIBLE
        controls.visibility = if (on) View.GONE else View.VISIBLE
        val scale = if (on) 1.7f else 1f
        trans.setTextSize(TypedValue.COMPLEX_UNIT_SP, s.fontSize * scale)
        orig.setTextSize(TypedValue.COMPLEX_UNIT_SP, s.fontSize * 0.6f * scale)
        subBox.layoutParams = FrameLayout.LayoutParams(-1, -2, if (on) Gravity.CENTER else Gravity.TOP)
            .apply { setMargins(60, 24, 60, 0) }
        subBox.background = if (on) null
            else GradientDrawable().apply { setColor(0xC8000000.toInt()); cornerRadius = 20f }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val selector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .build()
            val preview = Preview.Builder().setResolutionSelector(selector).build()
            preview.setSurfaceProvider(findViewById<PreviewView>(R_PREVIEW).surfaceProvider)

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastRun < 250) { proxy.close(); return@setAnalyzer }
                lastRun = now
                val rot = proxy.imageInfo.rotationDegrees
                val raw = proxy.toBitmap()
                proxy.close()
                val frame = if (rot != 0) {
                    val m = Matrix().apply { postRotate(rot.toFloat()) }
                    Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { raw.recycle() }
                } else raw
                box.imageAspect = frame.width.toFloat() / frame.height
                val top = (frame.height * s.camBoxTop / 100f).toInt().coerceIn(0, frame.height - 2)
                val h = (frame.height * s.camBoxHeight / 100f).toInt().coerceIn(1, frame.height - top)
                val left = (frame.width * 0.05f).toInt()
                val crop = Bitmap.createBitmap(frame, left, top, (frame.width * 0.90f).toInt(), h)
                frame.recycle()
                runBlocking { pipeline.process(crop) }
            }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        executor.shutdown()
        pipeline.close()
        super.onDestroy()
    }

    companion object {
        private val R_PREVIEW = View.generateViewId()
    }
}

/** วาดกรอบบอกตำแหน่งที่ app อ่านซับ (เล็งให้ซับบนทีวีอยู่ในกรอบ) */
class RegionBoxView(ctx: Context, private val s: AppSettings) : View(ctx) {
    @Volatile var imageAspect = 16f / 9f
        set(v) { if (field != v) { field = v; postInvalidate() } }
    private val paint = Paint().apply {
        color = 0xFF00E5FF.toInt(); style = Paint.Style.STROKE; strokeWidth = 5f
    }
    private val label = Paint().apply { color = 0xFF00E5FF.toInt(); textSize = 34f; isAntiAlias = true }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        // พื้นที่ภาพจริงในโหมด FIT_CENTER
        val vw = width.toFloat(); val vh = height.toFloat()
        val (cw, ch) = if (vw / vh > imageAspect) Pair(vh * imageAspect, vh) else Pair(vw, vw / imageAspect)
        val ox = (vw - cw) / 2; val oy = (vh - ch) / 2
        val r = RectF(
            ox + cw * 0.05f, oy + ch * s.camBoxTop / 100f,
            ox + cw * 0.95f, oy + ch * (s.camBoxTop + s.camBoxHeight).coerceAtMost(100) / 100f
        )
        c.drawRect(r, paint)
        c.drawText("เล็งซับให้อยู่ในกรอบนี้", r.left + 8, r.top - 10, label)
    }
}
