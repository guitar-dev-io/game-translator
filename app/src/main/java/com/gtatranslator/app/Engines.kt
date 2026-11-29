package com.gtatranslator.app

import android.graphics.Bitmap
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** OCR ภาษาอังกฤษด้วย ML Kit (รันในเครื่อง เร็ว) */
class OcrEngine {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun read(input: Bitmap): String {
        // ML Kit อ่านได้ดีเมื่อตัวอักษรสูงอย่างน้อย ~20px
        val bmp = if (input.height < 90) {
            val s = 90f / input.height
            Bitmap.createScaledBitmap(input, (input.width * s).toInt(), 90, true)
        } else input
        val result = recognizer.process(InputImage.fromBitmap(bmp, 0)).await()
        if (bmp !== input) bmp.recycle()

        val lines = result.textBlocks.flatMap { it.lines }
            .filter { it.boundingBox != null }
            .sortedBy { it.boundingBox!!.centerY() }
        // รวมกล่องที่อยู่แถวเดียวกัน แล้วเรียงซ้ายไปขวา
        val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
        for (l in lines) {
            val last = rows.lastOrNull()
            val box = l.boundingBox!!
            if (last != null) {
                val ref = last.first().boundingBox!!
                if (kotlin.math.abs(box.centerY() - ref.centerY()) < ref.height() * 0.6) {
                    last.add(l); continue
                }
            }
            rows.add(mutableListOf(l))
        }
        val text = rows.joinToString(" ") { row ->
            row.sortedBy { it.boundingBox!!.left }.joinToString(" ") { it.text }
        }
        return TextUtil.clean(text)
    }

    fun close() = recognizer.close()
}

interface SubTranslator {
    suspend fun translate(text: String, context: List<String>): String
}

/** โควตาหมด / ถูกจำกัดจำนวนครั้ง: ให้พักใช้ตัวแปลออนไลน์ชั่วคราว */
class QuotaException(msg: String) : RuntimeException(msg)

fun buildSystemPrompt(keepProfanity: Boolean, extraInstructions: String) = buildString {
    append("You translate video game subtitles from Grand Theft Auto into natural, spoken Thai. ")
    if (keepProfanity) append("Keep the tone, slang, swearing and attitude of the original - do not make it polite. ")
    else append("Keep the tone and slang, but soften strong profanity into milder Thai expressions. ")
    append("Keep character names, gang names and place names as they are (e.g. Franklin, Los Santos). ")
    append("Use the previous lines only as context. Output ONLY the Thai translation of the new line.")
    if (extraInstructions.isNotBlank()) append("\n\nAdditional instructions from the player:\n").append(extraInstructions.trim())
}

fun userPrompt(text: String, context: List<String>): String {
    val ctx = if (context.isEmpty()) "(none)" else context.joinToString("\n")
    return "Previous lines:\n$ctx\n\nNew line to translate:\n$text"
}

private val sharedHttp = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

/** แปลด้วย Gemini API (มีโควตาฟรีจาก Google AI Studio) */
class GeminiTranslator(
    private val apiKey: String,
    private val model: String,
    keepProfanity: Boolean = true,
    extraInstructions: String = "",
) : SubTranslator {
    private val system = buildSystemPrompt(keepProfanity, extraInstructions)

    override suspend fun translate(text: String, context: List<String>): String = withContext(Dispatchers.IO) {
        fun parts(t: String) = JSONArray().put(JSONObject().put("text", t))
        val safety = JSONArray()
        for (c in listOf("HARM_CATEGORY_HARASSMENT", "HARM_CATEGORY_HATE_SPEECH",
            "HARM_CATEGORY_SEXUALLY_EXPLICIT", "HARM_CATEGORY_DANGEROUS_CONTENT")) {
            safety.put(JSONObject().put("category", c).put("threshold", "BLOCK_ONLY_HIGH"))
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", parts(system)))
            .put("contents", JSONArray().put(
                JSONObject().put("role", "user").put("parts", parts(userPrompt(text, context)))))
            .put("generationConfig", JSONObject().put("temperature", 0.3).put("maxOutputTokens", 1024))
            .put("safetySettings", safety)
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        sharedHttp.newCall(req).execute().use { res ->
            val s = res.body?.string() ?: ""
            if (!res.isSuccessful) {
                when {
                    res.code == 429 -> throw QuotaException("โควตา Gemini หมดหรือเรียกถี่เกินไป (โควตาฟรีรีเซ็ตทุกวันราวบ่ายสามโมง)")
                    s.contains("API_KEY_INVALID") || res.code == 401 -> throw RuntimeException("Gemini API key ไม่ถูกต้อง")
                    res.code == 403 -> throw RuntimeException("API key นี้ไม่มีสิทธิ์ใช้ Gemini API")
                    res.code == 404 -> throw RuntimeException("ไม่พบโมเดล '$model'")
                    res.code >= 500 -> throw RuntimeException("เซิร์ฟเวอร์ Gemini ไม่ว่าง")
                    else -> throw RuntimeException("Gemini HTTP ${res.code}: ${s.take(120)}")
                }
            }
            val cands = JSONObject(s).optJSONArray("candidates")
            val out = buildString {
                val ps = cands?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                if (ps != null) for (i in 0 until ps.length()) {
                    val p = ps.getJSONObject(i)
                    if (!p.optBoolean("thought", false)) append(p.optString("text"))
                }
            }.trim()
            if (out.isEmpty()) throw RuntimeException("Gemini ไม่ตอบ (อาจถูกตัวกรองเนื้อหาบล็อก)")
            out
        }
    }
}

/** แปลออฟไลน์ด้วย ML Kit (ฟรี ต้องโหลดโมเดล ~30MB ครั้งแรก) */
class MlKitTranslator : SubTranslator {
    private val client = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.THAI)
            .build()
    )

    suspend fun prepare() {
        client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
    }

    override suspend fun translate(text: String, context: List<String>): String =
        client.translate(text).await()

    fun close() = client.close()
}

/** แปลด้วย Claude: เข้าใจสแลง/คำหยาบ และใช้บทก่อนหน้าเป็นบริบท */
class ClaudeTranslator(
    private val apiKey: String,
    private val model: String,
    keepProfanity: Boolean = true,
    extraInstructions: String = "",
) : SubTranslator {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val system = buildSystemPrompt(keepProfanity, extraInstructions)

    override suspend fun translate(text: String, context: List<String>): String = withContext(Dispatchers.IO) {
        val ctx = if (context.isEmpty()) "(none)" else context.joinToString("\n")
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 300)
            .put("system", system)
            .put("messages", JSONArray().put(
                JSONObject().put("role", "user")
                    .put("content", "Previous lines:\n$ctx\n\nNew line to translate:\n$text")
            ))
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { res ->
            val s = res.body?.string() ?: ""
            if (!res.isSuccessful) {
                val why = when (res.code) {
                    401 -> "API key ไม่ถูกต้อง"
                    403 -> "API key นี้ไม่มีสิทธิ์ใช้งาน"
                    404 -> "ไม่พบโมเดล '$model'"
                    429 -> throw QuotaException("Claude: ใช้งานถี่เกินไป หรือเครดิตหมด")
                    500, 529 -> "เซิร์ฟเวอร์ Claude ไม่ว่าง ลองใหม่อีกครั้ง"
                    else -> "HTTP ${res.code}"
                }
                throw RuntimeException("$why (${s.take(120)})")
            }
            val content = JSONObject(s).getJSONArray("content")
            buildString {
                for (i in 0 until content.length()) {
                    val b = content.getJSONObject(i)
                    if (b.optString("type") == "text") append(b.getString("text"))
                }
            }.trim()
        }
    }
}
