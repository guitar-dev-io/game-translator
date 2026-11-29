package com.gtatranslator.app

import android.content.Context

class AppSettings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** ตัวแปล: "device" = ในเครื่อง (Gemini Nano ถ้ารองรับ ไม่งั้น ML Kit), "gemini", "claude", "mlkit" */
    var translator: String
        get() = p.getString("translator", "device") ?: "device"
        set(v) = p.edit().putString("translator", v).apply()

    val useClaude: Boolean get() = translator == "claude"

    /** แหล่งภาพ: remoteplay | youtube | any | camera */
    var source: String
        get() = p.getString("source", "remoteplay") ?: "remoteplay"
        set(v) = p.edit().putString("source", v).apply()

    var apiKey: String
        get() = p.getString("apiKey", "") ?: ""
        set(v) = p.edit().putString("apiKey", v.trim()).apply()

    var claudeModel: String
        get() = p.getString("claudeModel", "claude-haiku-5-5") ?: "claude-haiku-5-5"
        set(v) = p.edit().putString("claudeModel", v.trim()).apply()

    var geminiKey: String
        get() = p.getString("geminiKey", "") ?: ""
        set(v) = p.edit().putString("geminiKey", v.trim()).apply()

    var geminiModel: String
        get() = p.getString("geminiModel", "gemini-3.1-flash-lite") ?: "gemini-3.1-flash-lite"
        set(v) = p.edit().putString("geminiModel", v.trim()).apply()

    /** true = แปลคำหยาบตามต้นฉบับ, false = แปลให้สุภาพลง */
    var keepProfanity: Boolean
        get() = p.getBoolean("keepProfanity", true)
        set(v) = p.edit().putBoolean("keepProfanity", v).apply()

    /** คำสั่งเพิ่มเติม / คำศัพท์เฉพาะ ที่ส่งให้ Claude ทุกครั้ง */
    var extraInstructions: String
        get() = p.getString("extraInstructions", "") ?: ""
        set(v) = p.edit().putString("extraInstructions", v).apply()

    /** จำนวนบทพูดก่อนหน้าที่ส่งไปเป็นบริบท */
    var contextLines: Int
        get() = p.getInt("contextLines", 4)
        set(v) = p.edit().putInt("contextLines", v).apply()

    /** แถบซับบนหน้าจอ (เปอร์เซ็นต์ของความสูงจอ) */
    var regionTop: Int
        get() = p.getInt("regionTop", 78)
        set(v) = p.edit().putInt("regionTop", v).apply()

    var regionHeight: Int
        get() = p.getInt("regionHeight", 18)
        set(v) = p.edit().putInt("regionHeight", v).apply()

    /** กรอบซับในโหมดกล้อง */
    var camBoxTop: Int
        get() = p.getInt("camBoxTop", 55)
        set(v) = p.edit().putInt("camBoxTop", v).apply()

    var camBoxHeight: Int
        get() = p.getInt("camBoxHeight", 25)
        set(v) = p.edit().putInt("camBoxHeight", v).apply()

    var fontSize: Int
        get() = p.getInt("fontSize", 20)
        set(v) = p.edit().putInt("fontSize", v).apply()

    /** พากย์เสียงคำแปลภาษาไทย */
    var voiceEnabled: Boolean
        get() = p.getBoolean("voiceEnabled", false)
        set(v) = p.edit().putBoolean("voiceEnabled", v).apply()

    /** ความเร็วเสียงพากย์ x10 (10 = ปกติ) */
    var voiceRate: Int
        get() = p.getInt("voiceRate", 13)
        set(v) = p.edit().putInt("voiceRate", v).apply()

    /** โชว์คำแปลด่วนจาก ML Kit ก่อน ระหว่างรอตัวแปลหลัก (Gemini Nano / ออนไลน์) */
    var quickPreview: Boolean
        get() = p.getBoolean("quickPreview", true)
        set(v) = p.edit().putBoolean("quickPreview", v).apply()

    var showOriginal: Boolean
        get() = p.getBoolean("showOriginal", true)
        set(v) = p.edit().putBoolean("showOriginal", v).apply()
}
