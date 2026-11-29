package com.gtatranslator.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** หน้าแรก: เลือกแหล่งภาพ, ปุ่มเริ่ม/หยุดใหญ่, ทางลัด */
class MainActivity : AppCompatActivity() {

    private lateinit var s: AppSettings
    private val remotePlayPkg = "com.playstation.remoteplay"
    private val youtubePkg = "com.google.android.youtube"

    private lateinit var heroCircle: TextView
    private lateinit var heroStatus: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroHint: TextView
    private lateinit var engineSub: TextView
    private lateinit var voiceSub: TextView
    private lateinit var layoutSub: TextView
    private lateinit var statusEngine: TextView
    private lateinit var statusApp: TextView

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            if (res.resultCode == RESULT_OK && data != null) {
                val i = Intent(this, ScreenTranslateService::class.java)
                    .putExtra(ScreenTranslateService.EXTRA_CODE, res.resultCode)
                    .putExtra(ScreenTranslateService.EXTRA_DATA, data)
                ContextCompat.startForegroundService(this, i)
                heroCircle.postDelayed({ refresh() }, 600)
                openTargetApp()
            } else toast("ต้องอนุญาตการจับภาพหน้าจอก่อน")
        }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { requestCapture() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = AppSettings(this)
        build()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun build() {
        val col = Ui.screen(this)

        // ---------- หัว ----------
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(this, "字", 24f, Ui.TEXT, true).apply {
            gravity = Gravity.CENTER
            background = Ui.gradient(this@MainActivity, intArrayOf(Ui.PURPLE, Ui.PINK, Ui.ORANGE), 14)
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        titles.addView(Ui.text(this, "GTA Translator", 24f, Ui.TEXT, true))
        titles.addView(Ui.text(this, "PS5 · แปลซับเป็นไทยแบบเรียลไทม์", 13f, Ui.SUB))
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Ui.text(this, "⚙", 22f).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(this@MainActivity, Ui.CARD, 999)
            Ui.ripple(this)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        col.addView(head)

        // ---------- แหล่งภาพ ----------
        Ui.section(col, "เล่นผ่านอะไร")
        Ui.chips(col, listOf(
            "remoteplay" to "🎮 PS Remote Play",
            "camera" to "📷 กล้องส่องทีวี",
            "youtube" to "▶ YouTube",
            "any" to "🧩 แอปอื่น",
        ), s.source) { s.source = it; refresh() }

        // ---------- การ์ดเริ่ม ----------
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.CARD, 26, Ui.PINK)
            setPadding(dp(18), dp(22), dp(18), dp(22))
            Ui.ripple(this)
            setOnClickListener { toggle() }
        }
        heroCircle = Ui.text(this, "▶", 40f, Ui.TEXT, true).apply {
            gravity = Gravity.CENTER
            elevation = Ui.dpf(this@MainActivity, 8)
        }
        hero.addView(heroCircle, LinearLayout.LayoutParams(dp(108), dp(108)))
        val heroCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, 0, 0) }
        heroStatus = Ui.text(this, "", 13f, Ui.GREEN, true)
        heroTitle = Ui.text(this, "", 26f, Ui.TEXT, true)
        heroHint = Ui.text(this, "", 13f, Ui.SUB)
        heroCol.addView(heroStatus); heroCol.addView(heroTitle); heroCol.addView(heroHint)
        hero.addView(heroCol, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(hero, Ui.lp(top = 14, ctx = this))

        // ---------- ทางลัด ----------
        Ui.section(col, "การทำงานด่วน")
        Ui.tile(col, "🧪", "ทดสอบการแปล", "พิมพ์เอง หรือเลือกภาพหน้าจอเกม", topDp = 0) {
            startActivity(Intent(this, TestActivity::class.java))
        }
        Ui.tile(col, "🎬", "ทดสอบด้วยวิดีโอ", "เล่นคลิปเกมในแอป แปลสด พร้อมวัดความเร็ว") {
            startActivity(Intent(this, VideoTestActivity::class.java))
        }
        engineSub = Ui.tile(col, "✨", "ตัวแปล", "") { openSettings() }
        voiceSub = Ui.tile(col, "🔊", "พากย์เสียงไทย", "") {
            s.voiceEnabled = !s.voiceEnabled
            refresh()
            toast(if (s.voiceEnabled) "เปิดพากย์เสียง (มีผลตอนเริ่มแปลครั้งถัดไป)" else "ปิดพากย์เสียง")
        }
        layoutSub = Ui.tile(col, "กก", "รูปแบบคำบรรยาย", "") { openSettings() }

        // ---------- สถานะ ----------
        Ui.section(col, "สถานะ")
        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun statusCard(icon: String, title: String): TextView {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(this@MainActivity, Ui.CARD, 18)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            c.addView(Ui.text(this, "$icon  $title", 13f, Ui.SUB, true))
            val v = Ui.text(this, "", 14f, Ui.TEXT, true)
            c.addView(v)
            grid.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            return v
        }
        statusEngine = statusCard("✨", "ตัวแปล")
        statusApp = statusCard("🎮", "แอปที่ใช้")
        col.addView(grid)

        Ui.note(col, "\nอย่าลืมเปิดซับภาษาอังกฤษในเกม: Settings > Display > Subtitles", 8)
            .gravity = Gravity.CENTER
    }

    private fun refresh() {
        val running = ScreenTranslateService.running
        heroCircle.text = if (running) "■" else "▶"
        heroCircle.background = Ui.gradient(this,
            if (running) intArrayOf(Ui.RED, 0xFFB8406A.toInt()) else intArrayOf(Ui.PURPLE, Ui.PINK, Ui.ORANGE), oval = true)
        heroStatus.text = if (running) "● กำลังแปลอยู่" else "● พร้อม"
        heroStatus.setTextColor(if (running) Ui.ORANGE else Ui.GREEN)
        heroTitle.text = if (running) "หยุดแปล" else "เริ่มแปล"
        heroHint.text = when {
            running -> "แตะเพื่อหยุด หรือหยุดจากแถบแจ้งเตือน"
            s.source == "camera" -> "วางมือถือให้กล้องเห็นจอทีวี แล้วเล็งซับให้อยู่ในกรอบ"
            s.source == "youtube" -> "เปิดคลิปที่มีซับภาษาอังกฤษ แล้วหมุนจอเต็มจอ"
            s.source == "any" -> "เริ่มแล้วสลับไปแอปที่มีซับภาษาอังกฤษ"
            else -> "เปิดเกมโดยเปิดคำบรรยายไว้ แล้วกดเริ่ม"
        }

        val engine = when (s.translator) {
            "gemini" -> if (s.geminiKey.isBlank()) "Gemini (ยังไม่ใส่ key → ใช้ในเครื่อง)" else "Gemini · ${s.geminiModel}"
            "claude" -> if (s.apiKey.isBlank()) "Claude (ยังไม่ใส่ key → ใช้ในเครื่อง)" else "Claude · ${s.claudeModel}"
            "mlkit" -> "ML Kit ในเครื่อง"
            else -> "ในเครื่อง (Gemini Nano / ML Kit)"
        }
        engineSub.text = engine
        statusEngine.text = when (s.translator) { "gemini" -> "Gemini"; "claude" -> "Claude"; "mlkit" -> "ML Kit"; else -> "ในเครื่อง" }
        voiceSub.text = if (s.voiceEnabled) "เปิดอยู่ · แตะเพื่อปิด" else "ปิดอยู่ · แตะเพื่อเปิด"
        layoutSub.text = "ตัวอักษร ${s.fontSize}sp · แถบซับ ${s.regionTop}–${s.regionTop + s.regionHeight}% ของจอ"
        statusApp.text = when (s.source) {
            "remoteplay" -> if (installed(remotePlayPkg)) "Remote Play ✓" else "ยังไม่ได้ติดตั้ง"
            "youtube" -> if (installed(youtubePkg)) "YouTube ✓" else "เปิดในเว็บ"
            "camera" -> "กล้องหลัง"
            else -> "แอปใดก็ได้"
        }
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    private fun installed(pkg: String) = packageManager.getLaunchIntentForPackage(pkg) != null

    private fun toggle() {
        if (ScreenTranslateService.running) {
            startService(Intent(this, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_STOP))
            heroCircle.postDelayed({ refresh() }, 400)
            return
        }
        if (s.source == "camera") {
            startActivity(Intent(this, CameraActivity::class.java))
            return
        }
        if ((s.translator == "claude" && s.apiKey.isBlank()) || (s.translator == "gemini" && s.geminiKey.isBlank()))
            toast("ยังไม่ได้ใส่ API key: จะแปลในเครื่องแทน")
        if (!Settings.canDrawOverlays(this)) {
            toast("กรุณาอนุญาต 'แสดงทับแอปอื่น' แล้วกลับมากดเริ่มอีกครั้ง")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        requestCapture()
    }

    private fun requestCapture() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= 34)
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else mpm.createScreenCaptureIntent()
        projectionLauncher.launch(intent)
    }

    private fun openTargetApp() {
        when (s.source) {
            "remoteplay" -> openOrStore(remotePlayPkg, null)
            "youtube" -> openOrStore(youtubePkg, "https://www.youtube.com/results?search_query=gta+5+cutscene+subtitles")
            else -> { toast("เริ่มแปลแล้ว สลับไปแอปที่ต้องการได้เลย"); moveTaskToBack(true) }
        }
    }

    private fun openOrStore(pkg: String, webFallback: String?) {
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) { startActivity(launch); return }
        val url = webFallback ?: "market://details?id=$pkg"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
}
