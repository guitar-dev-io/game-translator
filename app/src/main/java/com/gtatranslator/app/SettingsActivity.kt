package com.gtatranslator.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** หน้าตั้งค่า: ตัวแปล, สไตล์การแปล, การแสดงผล, เสียงพากย์ */
class SettingsActivity : AppCompatActivity() {

    private lateinit var s: AppSettings
    private val sample = "You forget a thousand things every day, pal. Make sure this is one of 'em."

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = AppSettings(this)
        val col = Ui.screen(this)
        Ui.header(this, col, "ตั้งค่า")

        // ================= ตัวแปล =================
        Ui.section(col, "ตัวแปล")
        val engineCard = Ui.card(col)
        val desc = Ui.note(engineCard, "", 0)
        val deviceBox = box(engineCard)
        val geminiBox = box(engineCard)
        val claudeBox = box(engineCard)

        fun sync() {
            desc.text = when (s.translator) {
                "gemini" -> "Gemini: แปลดี มีโควตาฟรีรายวัน (ใช้ key ฟรีจาก Google AI Studio) ต้องต่อเน็ต"
                "claude" -> "Claude: แปลเป็นธรรมชาติที่สุด เข้าใจสแลง ต้องมี API key แบบเติมเงิน + เน็ต"
                "mlkit" -> "ML Kit: เร็วมาก ฟรี ออฟไลน์ แต่แปลตรงตัว"
                else -> "ในเครื่อง: ฟรี ไม่ใช้เน็ต ใช้ Gemini Nano ถ้าเครื่องรองรับ ไม่งั้นใช้ ML Kit"
            }
            deviceBox.visibility = if (s.translator == "device") View.VISIBLE else View.GONE
            geminiBox.visibility = if (s.translator == "gemini") View.VISIBLE else View.GONE
            claudeBox.visibility = if (s.translator == "claude") View.VISIBLE else View.GONE
        }
        // ชิปต้องอยู่บนสุดของการ์ด
        val chipHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        engineCard.addView(chipHolder, 0)
        Ui.chips(chipHolder, listOf(
            "device" to "📱 ในเครื่อง",
            "gemini" to "✨ Gemini",
            "claude" to "🧠 Claude",
            "mlkit" to "⚡ ML Kit",
        ), s.translator) { s.translator = it; sync() }
        desc.setPadding(0, Ui.dp(this, 10), 0, 0)

        // --- ในเครื่อง ---
        val nanoResult = Ui.note(deviceBox, "", 8)
        Ui.button(deviceBox, "🧪 ตรวจว่าเครื่องนี้ใช้ Gemini Nano ได้ไหม", filled = false) { b ->
            b.isEnabled = false
            nanoResult.text = "กำลังตรวจ…"
            lifecycleScope.launch {
                nanoResult.text = try {
                    val nano = NanoTranslator(s.keepProfanity, s.extraInstructions)
                    val err = nano.prepare { msg -> nanoResult.post { nanoResult.text = msg } }
                    if (err != null) "❌ $err\nแอปจะใช้ ML Kit ในเครื่องแทน"
                    else {
                        val t0 = SystemClock.elapsedRealtime()
                        val out = nano.translate(sample, emptyList())
                        "✅ ใช้ Gemini Nano ได้ (${SystemClock.elapsedRealtime() - t0} ms)\n→ $out"
                    }
                } catch (t: Throwable) {
                    "❌ เครื่องนี้ใช้ Gemini Nano ไม่ได้\nแอปจะใช้ ML Kit แทน"
                }
                b.isEnabled = true
            }
        }

        // --- Gemini ---
        Ui.label(geminiBox, "API key (ฟรี)")
        Ui.field(geminiBox, "วาง Gemini API key", s.geminiKey, password = true) { s.geminiKey = it }
        Ui.button(geminiBox, "เปิด Google AI Studio เพื่อสร้าง key ฟรี", filled = false) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        }
        Ui.label(geminiBox, "โมเดล")
        Ui.field(geminiBox, "gemini-3.1-flash-lite", s.geminiModel) { if (it.isNotBlank()) s.geminiModel = it }
        val gResult = Ui.note(geminiBox, "", 8)
        Ui.button(geminiBox, "🧪 ทดสอบ Gemini") { b ->
            test(b, gResult) {
                if (s.geminiKey.isBlank()) throw RuntimeException("ยังไม่ได้ใส่ API key")
                GeminiTranslator(s.geminiKey, s.geminiModel, s.keepProfanity, s.extraInstructions)
            }
        }

        // --- Claude ---
        Ui.label(claudeBox, "API key")
        Ui.field(claudeBox, "sk-ant-… (console.anthropic.com)", s.apiKey, password = true) { s.apiKey = it }
        Ui.label(claudeBox, "โมเดล")
        val presets = listOf("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5")
        val custom = s.claudeModel !in presets
        val customBox = box(claudeBox)
        Ui.chips(claudeBox, listOf(
            "claude-haiku-5-5" to "Haiku · เร็ว",
            "claude-sonnet-5-5" to "Sonnet · ดีขึ้น",
            "claude-opus-5-5" to "Opus · ดีสุด",
            "custom" to "กำหนดเอง",
        ), if (custom) "custom" else s.claudeModel) {
            if (it == "custom") customBox.visibility = View.VISIBLE
            else { s.claudeModel = it; customBox.visibility = View.GONE }
        }
        claudeBox.removeView(customBox); claudeBox.addView(customBox)
        Ui.field(customBox, "ชื่อโมเดล", if (custom) s.claudeModel else "") { if (it.isNotBlank()) s.claudeModel = it }
        customBox.visibility = if (custom) View.VISIBLE else View.GONE
        val cResult = Ui.note(claudeBox, "", 8)
        Ui.button(claudeBox, "🧪 ทดสอบ Claude") { b ->
            test(b, cResult) {
                if (s.apiKey.isBlank()) throw RuntimeException("ยังไม่ได้ใส่ API key")
                ClaudeTranslator(s.apiKey, s.claudeModel, s.keepProfanity, s.extraInstructions)
            }
        }
        sync()

        Ui.switchRow(engineCard, "โชว์คำแปลด่วนก่อน",
            "ระหว่างรอ Gemini Nano / Gemini / Claude จะโชว์คำแปลจาก ML Kit ก่อน (มี ⌛) แล้วแทนที่ด้วยคำแปลที่ดีกว่า",
            s.quickPreview, topDp = 16) { s.quickPreview = it }

        // ================= สไตล์การแปล =================
        Ui.section(col, "สไตล์การแปล")
        val style = Ui.card(col)
        Ui.switchRow(style, "แปลคำหยาบตามต้นฉบับ", "ปิด = แปลให้สุภาพลง", s.keepProfanity, topDp = 0) { s.keepProfanity = it }
        Ui.slider(style, "บทพูดก่อนหน้าที่ใช้เป็นบริบท", 0, 8, s.contextLines, { "$it บรรทัด" }) { s.contextLines = it }
        Ui.label(style, "คำสั่งเพิ่มเติม / คำศัพท์เฉพาะ")
        Ui.field(style, "เช่น\n- เรียก Lamar ว่า ลามาร์\n- ใช้ กู/มึง ได้\n- 'homie' = เพื่อนซี้",
            s.extraInstructions, multiline = true) { s.extraInstructions = it }
        Ui.note(style, "ใช้กับ Gemini, Claude และ Gemini Nano (ML Kit ไม่รองรับ)")

        // ================= การแสดงผล =================
        Ui.section(col, "รูปแบบคำบรรยาย")
        val disp = Ui.card(col)
        Ui.slider(disp, "ขนาดตัวอักษรคำแปล", 12, 36, s.fontSize, { "${it}sp" }) { s.fontSize = it }
        Ui.switchRow(disp, "แสดงภาษาอังกฤษด้วย", "ตัวเล็กเหนือคำแปล", s.showOriginal) { s.showOriginal = it }
        Ui.label(disp, "ตำแหน่งแถบซับบนจอ (โหมดจับภาพหน้าจอ)", 18)
        Ui.slider(disp, "เริ่มที่", 40, 95, s.regionTop, { "$it%" }) { s.regionTop = it }
        Ui.slider(disp, "ความสูง", 6, 40, s.regionHeight, { "$it%" }) { s.regionHeight = it }
        Ui.note(disp, "เช็กตำแหน่งได้ที่ 'ทดสอบการแปล' > เลือกภาพหน้าจอ แอปจะโชว์ส่วนที่อ่าน")

        // ================= เสียงพากย์ =================
        Ui.section(col, "พากย์เสียงไทย")
        val voice = Ui.card(col)
        Ui.switchRow(voice, "อ่านคำแปลออกเสียง", "ใช้เสียงภาษาไทยของเครื่อง", s.voiceEnabled, topDp = 0) { s.voiceEnabled = it }
        Ui.slider(voice, "ความเร็วเสียง", 6, 25, s.voiceRate, { String.format("%.1fx", it / 10f) }) { s.voiceRate = it }
        Ui.note(voice, "แนะนำให้ลดเสียงพูดในเกม หรือใส่หูฟัง")
    }

    private fun box(parent: LinearLayout) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }.also { parent.addView(it, Ui.lp()) }

    private fun test(b: TextView, out: TextView, make: () -> SubTranslator) {
        b.isEnabled = false
        out.text = "กำลังทดสอบ…"
        lifecycleScope.launch {
            val t0 = SystemClock.elapsedRealtime()
            out.text = try {
                val r = make().translate(sample, emptyList())
                "✅ ใช้งานได้ (${SystemClock.elapsedRealtime() - t0} ms)\n→ $r"
            } catch (e: Exception) {
                "❌ ${e.message}"
            }
            b.isEnabled = true
        }
    }
}
