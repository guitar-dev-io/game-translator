package com.gtatranslator.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ทดสอบการแปล: พิมพ์ข้อความเอง หรือเลือกภาพหน้าจอเกมให้ OCR แล้วแปล เทียบตัวแปลแต่ละตัวได้ */
class TestActivity : AppCompatActivity() {

    private lateinit var s: AppSettings
    private lateinit var input: EditText
    private lateinit var output: TextView
    private lateinit var info: TextView
    private lateinit var engine: Spinner
    private lateinit var preview: ImageView
    private lateinit var onlySubtitle: CheckBox
    private var speaker: Speaker? = null

    private val mlkit by lazy { MlKitTranslator() }
    private val ocr by lazy { OcrEngine() }
    private var nano: NanoTranslator? = null
    private var nanoError: String? = null

    private val engines = listOf(
        "auto" to "ตามที่ตั้งไว้ในหน้าแรก",
        "nano" to "Gemini Nano (ในเครื่อง)",
        "gemini" to "Gemini (ออนไลน์)",
        "claude" to "Claude (ออนไลน์)",
        "mlkit" to "ML Kit (ในเครื่อง)",
    )

    private val samples = listOf(
        "You forget a thousand things every day, pal. Make sure this is one of 'em.",
        "Ah, shit, here we go again.",
        "Hey, homie, you good? Let's roll before the cops show up.",
        "I'm gonna need you to drive like your life depends on it, because it does.",
        "This city is a joke, man. Everybody's hustling, nobody's winning.",
    )

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) ocrImage(uri)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = AppSettings(this)
        speaker = Speaker(this, s.voiceRate / 10f) { info.text = it }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        fun title(t: String) = TextView(this).apply {
            text = t; textSize = 16f; setPadding(0, dp(14), 0, dp(4)); paint.isFakeBoldText = true
        }.also { col.addView(it) }

        col.addView(TextView(this).apply { text = "🧪 ทดสอบการแปล"; textSize = 24f; paint.isFakeBoldText = true })

        title("ตัวแปล")
        engine = Spinner(this).apply {
            adapter = ArrayAdapter(this@TestActivity, android.R.layout.simple_spinner_dropdown_item, engines.map { it.second })
        }
        col.addView(engine)

        title("ข้อความภาษาอังกฤษ")
        input = EditText(this).apply {
            hint = "พิมพ์หรือวางข้อความที่อยากแปล"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            setText(samples[0])
        }
        col.addView(input)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply {
            text = "🎲 ประโยคตัวอย่าง"; isAllCaps = false
            setOnClickListener {
                val cur = samples.indexOf(input.text.toString())
                input.setText(samples[(cur + 1) % samples.size])
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this).apply {
            text = "ล้าง"; isAllCaps = false
            setOnClickListener { input.setText(""); output.text = ""; info.text = "" }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row)

        col.addView(Button(this).apply {
            text = "▶ แปล"; isAllCaps = false; textSize = 18f
            setOnClickListener { translate() }
        })

        title("คำแปล")
        output = TextView(this).apply { textSize = 20f; setTextIsSelectable(true); setPadding(0, dp(4), 0, dp(4)) }
        col.addView(output)
        info = TextView(this).apply { textSize = 13f; alpha = 0.7f }
        col.addView(info)
        col.addView(Button(this).apply {
            text = "🔊 อ่านออกเสียงคำแปล"; isAllCaps = false
            setOnClickListener { speaker?.speak(output.text.toString()) }
        })

        title("ทดสอบจากภาพหน้าจอเกม")
        col.addView(TextView(this).apply {
            text = "แคปหน้าจอตอนที่มีซับขึ้น แล้วเลือกภาพนั้น แอปจะอ่านซับ (OCR) แล้วแปลให้ดู"
            alpha = 0.8f
        })
        onlySubtitle = CheckBox(this).apply {
            text = "อ่านเฉพาะแถบซับ (ตามตำแหน่งที่ตั้งไว้ ${s.regionTop}–${s.regionTop + s.regionHeight}% ของจอ)"
            isChecked = true
        }
        col.addView(onlySubtitle)
        col.addView(Button(this).apply {
            text = "🖼 เลือกภาพจากแกลเลอรี"; isAllCaps = false
            setOnClickListener { pickImage.launch("image/*") }
        })
        preview = ImageView(this).apply { adjustViewBounds = true; visibility = View.GONE }
        col.addView(preview, LinearLayout.LayoutParams(-1, -2))

        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun ocrImage(uri: Uri) {
        info.text = "กำลังอ่านข้อความจากภาพ…"
        lifecycleScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                } ?: throw RuntimeException("เปิดภาพไม่ได้")
                val crop: Bitmap = if (onlySubtitle.isChecked) {
                    val top = (bmp.height * s.regionTop / 100f).toInt().coerceIn(0, bmp.height - 2)
                    val h = (bmp.height * s.regionHeight / 100f).toInt().coerceIn(1, bmp.height - top)
                    Bitmap.createBitmap(bmp, (bmp.width * 0.1f).toInt(), top, (bmp.width * 0.8f).toInt(), h)
                } else bmp
                preview.setImageBitmap(crop)
                preview.visibility = View.VISIBLE
                val t0 = SystemClock.elapsedRealtime()
                val text = ocr.read(crop)
                if (text.isBlank()) {
                    info.text = "❌ อ่านข้อความไม่เจอ" +
                        if (onlySubtitle.isChecked) " ลองเอาติ๊ก 'อ่านเฉพาะแถบซับ' ออก หรือปรับตำแหน่งซับในหน้าแรก" else ""
                    return@launch
                }
                input.setText(text)
                info.text = "อ่านได้ใน ${SystemClock.elapsedRealtime() - t0} ms กำลังแปล…"
                translate()
            } catch (e: Exception) {
                info.text = "❌ ${e.message}"
            }
        }
    }

    private fun translate() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) { info.text = "พิมพ์ข้อความก่อน"; return }
        val choice = engines[engine.selectedItemPosition].first
        output.text = "…"
        info.text = "กำลังแปล…"
        lifecycleScope.launch {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val (name, tr) = pickTranslator(choice)
                val out = tr.translate(text, emptyList())
                output.text = out
                info.text = "✅ $name · ${SystemClock.elapsedRealtime() - t0} ms"
            } catch (e: Exception) {
                output.text = ""
                info.text = "❌ ${e.message}"
            }
        }
    }

    /** เลือกตัวแปลตามที่ผู้ใช้เลือก (ถ้าตัวที่เลือกใช้ไม่ได้ จะแจ้งสาเหตุ) */
    private suspend fun pickTranslator(choice: String): Pair<String, SubTranslator> {
        val c = if (choice == "auto") when (s.translator) {
            "device" -> "device"; "gemini" -> "gemini"; "claude" -> "claude"; else -> "mlkit"
        } else choice
        return when (c) {
            "gemini" -> {
                if (s.geminiKey.isBlank()) throw RuntimeException("ยังไม่ได้ใส่ Gemini API key ในหน้าแรก")
                "Gemini ${s.geminiModel}" to GeminiTranslator(s.geminiKey, s.geminiModel, s.keepProfanity, s.extraInstructions)
            }
            "claude" -> {
                if (s.apiKey.isBlank()) throw RuntimeException("ยังไม่ได้ใส่ Claude API key ในหน้าแรก")
                "Claude ${s.claudeModel}" to ClaudeTranslator(s.apiKey, s.claudeModel, s.keepProfanity, s.extraInstructions)
            }
            "nano", "device" -> {
                val err = ensureNano()
                when {
                    err == null -> "Gemini Nano" to nano!!
                    c == "nano" -> throw RuntimeException(err)
                    else -> { mlkit.prepare(); "ML Kit (เพราะ $err)" to mlkit }
                }
            }
            else -> {
                info.text = "กำลังเตรียม ML Kit (ครั้งแรกต้องโหลดโมเดล)…"
                mlkit.prepare()
                "ML Kit" to mlkit
            }
        }
    }

    private suspend fun ensureNano(): String? {
        if (nano != null || nanoError != null) return nanoError
        return try {
            val n = NanoTranslator(s.keepProfanity, s.extraInstructions)
            val err = n.prepare { msg -> runOnUiThread { info.text = msg } }
            if (err == null) nano = n
            nanoError = err
            err
        } catch (t: Throwable) {
            nanoError = "เครื่องนี้ใช้ Gemini Nano ไม่ได้"
            nanoError
        }
    }

    override fun onDestroy() {
        speaker?.shutdown()
        super.onDestroy()
    }
}
