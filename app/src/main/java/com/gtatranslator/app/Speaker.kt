package com.gtatranslator.app

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** พากย์เสียงคำแปลเป็นภาษาไทยด้วยระบบอ่านออกเสียงของ Android */
class Speaker(ctx: Context, private val rate: Float, private val onStatus: (String) -> Unit) {
    @Volatile private var ready = false
    var enabled = true

    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(ctx.applicationContext) { status -> onInit(status) }
    }

    private fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val r = tts.setLanguage(Locale("th", "TH"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                onStatus("เครื่องนี้ยังไม่มีเสียงพากย์ภาษาไทย: ตั้งค่า > เอาต์พุตการอ่านออกเสียง > ติดตั้งข้อมูลเสียงภาษาไทย")
            } else {
                tts.setSpeechRate(rate)
                ready = true
            }
        } else onStatus("เปิดระบบพากย์เสียงไม่สำเร็จ")
    }

    fun speak(text: String) {
        if (!ready || !enabled || text.isBlank() || text.startsWith("[")) return
        // ตัดประโยคเก่าทิ้ง พูดประโยคล่าสุดเสมอ จะได้ไม่พากย์ตามหลังเกม
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sub")
    }

    fun stop() = tts.stop()

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }
}
