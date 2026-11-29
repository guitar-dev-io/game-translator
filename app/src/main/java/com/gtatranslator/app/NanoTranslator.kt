package com.gtatranslator.app

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest

/**
 * แปลด้วย Gemini Nano ที่ฝังมากับมือถือ (ผ่าน AICore) - ไม่ต้องใช้เน็ต ไม่ต้องมี API key
 * รองรับเฉพาะบางรุ่น เช่น Xiaomi 15/15T/17, POCO F7 Ultra, POCO X7 Pro, Pixel 9/10
 */
class NanoTranslator(keepProfanity: Boolean = true, extraInstructions: String = "") : SubTranslator {

    private val model = Generation.getClient()

    private val instructions = buildString {
        append("Translate the English video game subtitle (Grand Theft Auto) into natural, spoken Thai. ")
        if (keepProfanity) append("Keep slang and swearing. ") else append("Soften strong profanity. ")
        append("Keep names of people and places in English. Reply with the Thai translation only.")
        if (extraInstructions.isNotBlank()) append("\n").append(extraInstructions.trim())
    }

    /** @return ข้อความสถานะ ถ้า null แปลว่าพร้อมใช้งาน */
    suspend fun prepare(onProgress: (String) -> Unit = {}): String? = try {
        when (model.checkStatus()) {
            FeatureStatus.AVAILABLE -> null
            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                onProgress("กำลังโหลด Gemini Nano ลงเครื่อง…")
                var error: String? = "โหลด Gemini Nano ไม่สำเร็จ"
                model.download().collect { st ->
                    when (st) {
                        is DownloadStatus.DownloadProgress ->
                            onProgress("กำลังโหลด Gemini Nano… ${st.totalBytesDownloaded / 1_000_000} MB")
                        is DownloadStatus.DownloadCompleted -> error = null
                        is DownloadStatus.DownloadFailed -> error = "โหลด Gemini Nano ไม่สำเร็จ: ${st.e.message}"
                        else -> Unit
                    }
                }
                error
            }
            else -> "เครื่องนี้ไม่รองรับ Gemini Nano"
        }
    } catch (t: Throwable) {
        "เครื่องนี้ใช้ Gemini Nano ไม่ได้ (${t.javaClass.simpleName})"
    }

    override suspend fun translate(text: String, context: List<String>): String {
        val prompt = buildString {
            append(instructions).append("\n\n")
            if (context.isNotEmpty()) append("Previous lines:\n").append(context.joinToString("\n")).append("\n\n")
            append("Subtitle: ").append(text).append("\nThai:")
        }
        val res = model.generateContent(generateContentRequest(TextPart(prompt)) {
            temperature = 0.2f
            topK = 10
            maxOutputTokens = 200
        })
        return res.candidates.firstOrNull()?.text?.trim()?.removePrefix("Thai:")?.trim().orEmpty()
    }
}
