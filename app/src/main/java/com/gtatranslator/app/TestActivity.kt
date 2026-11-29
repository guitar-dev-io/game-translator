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
    private lateinit var preview: ImageView
    private lateinit var onlySubtitle: androidx.appcompat.widget.SwitchCompat
    private var speaker: Speaker? = null

    private val mlkit by lazy { MlKitTranslator() }
    private val ocr by lazy { OcrEngine() }
    private var nano: NanoTranslator? = null
    private var nanoError: String? = null

    private val engines = listOf(
        "auto" to "ตามที่ตั้งไว้",
        "nano" to "📱 Gemini Nano",
        "gemini" to "✨ Gemini",
        "claude" to "🧠 Claude",
        "mlkit" to "⚡ ML Kit",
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

    private var choice = "auto"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = AppSettings(this)
        val col = Ui.screen(this)
        Ui.header(this, col, "ทดสอบการแปล")
        speaker = Speaker(this, s.voiceRate / 10f) { info.text = it }

        Ui.section(col, "ตัวแปล")
        Ui.chips(col, engines, choice) { choice = it }

        Ui.section(col, "ข้อความภาษาอังกฤษ")
        val inCard = Ui.card(col)
        input = Ui.field(inCard, "พิมพ์หรือวางข้อความที่อยากแปล", samples[0], multiline = true) {}
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = Ui.dp(this@TestActivity, 8) })
        row.addView(right, LinearLayout.LayoutParams(0, -2, 1f))
        inCard.addView(row)
        Ui.button(left, "🎲 สุ่มประโยค", filled = false) {
            val cur = samples.indexOf(input.text.toString())
            input.setText(samples[(cur + 1) % samples.size])
        }
        Ui.button(right, "ล้าง", filled = false) { input.setText(""); output.text = ""; info.text = "" }
        Ui.button(inCard, "▶  แปล", topDp = 12) { translate() }

        Ui.section(col, "คำแปล")
        val outCard = Ui.card(col)
        output = Ui.text(this, "", 21f, Ui.ORANGE, true).apply { setTextIsSelectable(true) }
        outCard.addView(output)
        info = Ui.note(outCard, "", 6)
        Ui.button(outCard, "🔊 ฟังเสียงพากย์", filled = false) { speaker?.speak(output.text.toString()) }

        Ui.section(col, "ทดสอบจากภาพหน้าจอเกม")
        val imgCard = Ui.card(col)
        Ui.note(imgCard, "แคปหน้าจอตอนที่มีซับขึ้น แล้วเลือกภาพนั้น แอปจะอ่านซับ (OCR) แล้วแปลให้", 0)
        onlySubtitle = Ui.switchRow(imgCard, "อ่านเฉพาะแถบซับ",
            "ตามที่ตั้งไว้ ${s.regionTop}–${s.regionTop + s.regionHeight}% ของจอ", true) {}
        Ui.button(imgCard, "🖼  เลือกภาพจากแกลเลอรี") { pickImage.launch("image/*") }
        preview = ImageView(this).apply { adjustViewBounds = true; visibility = View.GONE }
        imgCard.addView(preview, Ui.lp(top = 10, ctx = this))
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
                        if (onlySubtitle.isChecked) " ลองเอาติ๊ก 'อ่านเฉพาะแถบซับ' ออก หรือปรับตำแหน่งซับในหน้าตั้งค่า" else ""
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
        output.text = "…"
        info.text = "กำลังแปล…"
        lifecycleScope.launch {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val (name, tr) = pickTranslator(choice)
                val out = tr.translate(text, emptyList())
                output.text = out
                info.text = "✅ แปลด้วย $name · ${SystemClock.elapsedRealtime() - t0} ms"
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
                if (s.geminiKey.isBlank()) throw RuntimeException("ยังไม่ได้ใส่ Gemini API key ในหน้าตั้งค่า")
                "Gemini ${s.geminiModel}" to GeminiTranslator(s.geminiKey, s.geminiModel, s.keepProfanity, s.extraInstructions)
            }
            "claude" -> {
                if (s.apiKey.isBlank()) throw RuntimeException("ยังไม่ได้ใส่ Claude API key ในหน้าตั้งค่า")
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
