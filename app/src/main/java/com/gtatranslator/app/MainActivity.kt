package com.gtatranslator.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var s: AppSettings
    private val remotePlayPkg = "com.playstation.remoteplay"
    private var afterStart: () -> Unit = {}

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            if (res.resultCode == RESULT_OK && data != null) {
                val i = Intent(this, ScreenTranslateService::class.java)
                    .putExtra(ScreenTranslateService.EXTRA_CODE, res.resultCode)
                    .putExtra(ScreenTranslateService.EXTRA_DATA, data)
                ContextCompat.startForegroundService(this, i)
                afterStart()
            } else toast("ต้องอนุญาตการจับภาพหน้าจอก่อน")
        }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { requestCapture() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = AppSettings(this)
        setContentView(buildUi())
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        fun title(t: String) = TextView(this).apply {
            text = t; textSize = 18f; setPadding(0, dp(18), 0, dp(6))
            paint.isFakeBoldText = true
        }.also { col.addView(it) }
        fun note(t: String) = TextView(this).apply { text = t; textSize = 14f; alpha = 0.8f }
            .also { col.addView(it) }
        fun button(t: String, onClick: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; setOnClickListener { onClick() }
        }.also { col.addView(it) }
        fun slider(label: String, min: Int, max: Int, value: Int, unit: String,
                   parent: LinearLayout = col, save: (Int) -> Unit) {
            val tv = TextView(this).apply { text = "$label: $value$unit" }
            parent.addView(tv)
            parent.addView(SeekBar(this).apply {
                this.max = max - min
                progress = value - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar?, p: Int, fromUser: Boolean) {
                        tv.text = "$label: ${p + min}$unit"; save(p + min)
                    }
                    override fun onStartTrackingTouch(b: SeekBar?) {}
                    override fun onStopTrackingTouch(b: SeekBar?) {}
                })
            })
        }

        col.addView(TextView(this).apply {
            text = "GTA Translator"; textSize = 26f; paint.isFakeBoldText = true
        })
        note("แปลซับเกม PS5 เป็นภาษาไทยแบบ realtime\nอย่าลืมเปิดซับภาษาอังกฤษในเกม (Settings > Display > Subtitles)")

        button("🧪 โหมดทดสอบการแปล (พิมพ์เอง / เลือกภาพหน้าจอ)") {
            startActivity(Intent(this, TestActivity::class.java))
        }

        title("1. ตัวแปล")
        val group = RadioGroup(this)
        val rbDevice = RadioButton(this).apply {
            id = View.generateViewId()
            text = "ในเครื่อง (ฟรี ไม่ต้องใช้เน็ต): ใช้ Gemini Nano ถ้าเครื่องรองรับ ไม่งั้นใช้ ML Kit"
        }
        val rbGemini = RadioButton(this).apply {
            id = View.generateViewId(); text = "Gemini: แปลดี มีโควตาฟรีรายวัน ต้องมี API key (ฟรี) + เน็ต"
        }
        val rbClaude = RadioButton(this).apply {
            id = View.generateViewId(); text = "Claude: แปลดีที่สุด เข้าใจสแลง ต้องมี API key + เน็ต"
        }
        val rbMl = RadioButton(this).apply {
            id = View.generateViewId(); text = "ML Kit อย่างเดียว: เร็วสุด แต่แปลแข็ง"
        }
        group.addView(rbDevice); group.addView(rbGemini); group.addView(rbClaude); group.addView(rbMl)
        col.addView(group)

        // ---------- ตั้งค่า Gemini ----------
        val geminiBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), 0, dp(8))
        }
        col.addView(geminiBox)
        geminiBox.addView(TextView(this).apply {
            text = "สร้าง API key ฟรีได้ที่ aistudio.google.com > Get API key (ไม่ต้องใส่บัตรเครดิต)\n" +
                "โควตาฟรีจำกัดจำนวนครั้งต่อวัน ถ้าหมด แอปจะแปลในเครื่องแทนอัตโนมัติ"
            alpha = 0.8f
        })
        geminiBox.addView(Button(this).apply {
            text = "เปิด Google AI Studio เพื่อสร้าง key"; isAllCaps = false
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
            }
        })
        geminiBox.addView(EditText(this).apply {
            hint = "Gemini API key"
            setText(s.geminiKey)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            doAfterTextChanged { s.geminiKey = it?.toString() ?: "" }
        })
        geminiBox.addView(TextView(this).apply {
            text = "โมเดล (ค่าเริ่มต้น gemini-3.1-flash-lite: ถูกและเร็ว เหมาะกับงานแปล)"
            setPadding(0, dp(8), 0, 0)
        })
        geminiBox.addView(EditText(this).apply {
            setText(s.geminiModel)
            doAfterTextChanged { if (!it.isNullOrBlank()) s.geminiModel = it.toString() }
        })
        val geminiResult = TextView(this).apply { setPadding(0, dp(6), 0, 0); textSize = 15f }
        geminiBox.addView(Button(this).apply {
            text = "🧪 ทดสอบ Gemini (แปลประโยคตัวอย่าง)"; isAllCaps = false
            setOnClickListener {
                if (s.geminiKey.isBlank()) { geminiResult.text = "❌ ยังไม่ได้ใส่ API key"; return@setOnClickListener }
                geminiResult.text = "กำลังทดสอบ ${s.geminiModel}…"
                isEnabled = false
                lifecycleScope.launch {
                    val sample = "You forget a thousand things every day, pal. Make sure this is one of 'em."
                    val t0 = SystemClock.elapsedRealtime()
                    geminiResult.text = try {
                        val out = GeminiTranslator(s.geminiKey, s.geminiModel, s.keepProfanity, s.extraInstructions)
                            .translate(sample, emptyList())
                        "✅ ใช้งานได้ (${SystemClock.elapsedRealtime() - t0} ms)\n$sample\n→ $out"
                    } catch (e: Exception) {
                        "❌ ${e.message}"
                    }
                    isEnabled = true
                }
            }
        })
        geminiBox.addView(geminiResult)

        // ---------- ตรวจ Gemini Nano ----------
        val deviceBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), 0, dp(8))
        }
        col.addView(deviceBox)
        val nanoResult = TextView(this).apply { setPadding(0, dp(6), 0, 0); textSize = 15f }
        deviceBox.addView(Button(this).apply {
            text = "🧪 ตรวจว่าเครื่องนี้แปลด้วย Gemini Nano ได้ไหม"; isAllCaps = false
            setOnClickListener {
                isEnabled = false
                nanoResult.text = "กำลังตรวจ…"
                lifecycleScope.launch {
                    nanoResult.text = try {
                        val nano = NanoTranslator(s.keepProfanity, s.extraInstructions)
                        val err = nano.prepare { msg -> nanoResult.post { nanoResult.text = msg } }
                        if (err != null) "❌ $err\nแอปจะใช้ ML Kit ในเครื่องแทน (ยังแปลได้ แต่แข็งกว่า)"
                        else {
                            val sample = "You forget a thousand things every day, pal. Make sure this is one of 'em."
                            val t0 = SystemClock.elapsedRealtime()
                            val out = nano.translate(sample, emptyList())
                            "✅ ใช้ Gemini Nano ได้ (${SystemClock.elapsedRealtime() - t0} ms)\n$sample\n→ $out"
                        }
                    } catch (t: Throwable) {
                        "❌ เครื่องนี้ใช้ Gemini Nano ไม่ได้ (${t.message})\nแอปจะใช้ ML Kit แทน"
                    }
                    isEnabled = true
                }
            }
        })
        deviceBox.addView(nanoResult)

        // ---------- ตั้งค่า Claude ----------
        val claudeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), 0, dp(8))
        }
        col.addView(claudeBox)
        fun label(t: String) = TextView(this).apply {
            text = t; setPadding(0, dp(12), 0, dp(2)); paint.isFakeBoldText = true
        }.also { claudeBox.addView(it) }

        label("API key")
        val key = EditText(this).apply {
            hint = "sk-ant-… (สร้างได้ที่ console.anthropic.com)"
            setText(s.apiKey)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            doAfterTextChanged { s.apiKey = it?.toString() ?: "" }
        }.also { claudeBox.addView(it) }

        label("โมเดล")
        val models = listOf(
            "claude-haiku-5-5" to "Haiku 5.5: เร็วสุด ถูกสุด (แนะนำ)",
            "claude-sonnet-5-5" to "Sonnet 5.5: แปลดีขึ้น ช้ากว่า",
            "claude-opus-5-5" to "Opus 5.5: แปลดีที่สุด ช้าและแพงสุด",
            "" to "กำหนดเอง…",
        )
        val customIdx = models.size - 1
        val customModel = EditText(this).apply {
            hint = "ชื่อโมเดล เช่น claude-sonnet-5-5"
            setText(s.claudeModel)
        }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item, models.map { it.second })
        }
        val startIdx = models.indexOfFirst { it.first == s.claudeModel }.let { if (it < 0) customIdx else it }
        spinner.setSelection(startIdx)
        customModel.visibility = if (startIdx == customIdx) View.VISIBLE else View.GONE
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos != customIdx) {
                    s.claudeModel = models[pos].first
                    customModel.visibility = View.GONE
                } else {
                    customModel.visibility = View.VISIBLE
                    if (customModel.text.isNotBlank()) s.claudeModel = customModel.text.toString()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        customModel.doAfterTextChanged {
            if (spinner.selectedItemPosition == customIdx && !it.isNullOrBlank()) s.claudeModel = it.toString()
        }
        claudeBox.addView(spinner); claudeBox.addView(customModel)

        val testResult = TextView(this).apply { setPadding(0, dp(6), 0, 0); textSize = 15f }
        claudeBox.addView(Button(this).apply {
            text = "🧪 ทดสอบ Claude (แปลประโยคตัวอย่าง)"; isAllCaps = false
            setOnClickListener {
                if (s.apiKey.isBlank()) { testResult.text = "❌ ยังไม่ได้ใส่ API key"; return@setOnClickListener }
                testResult.text = "กำลังทดสอบ ${s.claudeModel}…"
                isEnabled = false
                lifecycleScope.launch {
                    val sample = "You forget a thousand things every day, pal. Make sure this is one of 'em."
                    val t0 = SystemClock.elapsedRealtime()
                    testResult.text = try {
                        val out = ClaudeTranslator(s.apiKey, s.claudeModel, s.keepProfanity, s.extraInstructions)
                            .translate(sample, emptyList())
                        "✅ ใช้งานได้ (${SystemClock.elapsedRealtime() - t0} ms)\n$sample\n→ $out"
                    } catch (e: Exception) {
                        "❌ ${e.message}"
                    }
                    isEnabled = true
                }
            }
        })
        claudeBox.addView(testResult)

        // ---------- สไตล์การแปล (ใช้กับ Gemini, Claude และ Gemini Nano) ----------
        val styleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(styleBox)
        styleBox.addView(TextView(this).apply {
            text = "สไตล์การแปล (ใช้กับ AI ทุกตัว ยกเว้น ML Kit)"; textSize = 16f
            setPadding(0, dp(14), 0, dp(4)); paint.isFakeBoldText = true
        })
        styleBox.addView(CheckBox(this).apply {
            text = "แปลคำหยาบตามต้นฉบับ (ปิด = แปลให้สุภาพลง)"
            isChecked = s.keepProfanity
            setOnCheckedChangeListener { _, c -> s.keepProfanity = c }
        })
        slider("จำนวนบทพูดก่อนหน้าที่ใช้เป็นบริบท", 0, 8, s.contextLines, " บรรทัด", styleBox) { s.contextLines = it }

        styleBox.addView(TextView(this).apply {
            text = "คำสั่งเพิ่มเติม / คำศัพท์เฉพาะ"; setPadding(0, dp(10), 0, dp(2))
        })
        styleBox.addView(EditText(this).apply {
            hint = "เช่น\n- เรียก Lamar ว่า ลามาร์\n- ใช้ กู/มึง ได้\n- 'homie' = เพื่อนซี้"
            setText(s.extraInstructions)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            doAfterTextChanged { s.extraInstructions = it?.toString() ?: "" }
        })

        fun syncTranslator() {
            claudeBox.visibility = if (s.translator == "claude") View.VISIBLE else View.GONE
            deviceBox.visibility = if (s.translator == "device") View.VISIBLE else View.GONE
            geminiBox.visibility = if (s.translator == "gemini") View.VISIBLE else View.GONE
            styleBox.visibility = if (s.translator == "mlkit") View.GONE else View.VISIBLE
        }
        group.check(when (s.translator) { "claude" -> rbClaude.id; "gemini" -> rbGemini.id; "mlkit" -> rbMl.id; else -> rbDevice.id })
        group.setOnCheckedChangeListener { _, id ->
            s.translator = when (id) { rbClaude.id -> "claude"; rbGemini.id -> "gemini"; rbMl.id -> "mlkit"; else -> "device" }
            syncTranslator()
        }
        syncTranslator()

        title("2. ตำแหน่งซับและการแสดงผล")
        slider("แถบซับเริ่มที่", 40, 95, s.regionTop, "% ของจอ") { s.regionTop = it }
        slider("ความสูงแถบซับ", 6, 40, s.regionHeight, "%") { s.regionHeight = it }
        slider("ขนาดตัวอักษรคำแปล", 12, 36, s.fontSize, "sp") { s.fontSize = it }
        col.addView(CheckBox(this).apply {
            text = "แสดงภาษาอังกฤษด้านบนคำแปล"
            isChecked = s.showOriginal
            setOnCheckedChangeListener { _, c -> s.showOriginal = c }
        })

        title("🔊 พากย์เสียงไทย")
        col.addView(CheckBox(this).apply {
            text = "อ่านคำแปลออกเสียงภาษาไทย"
            isChecked = s.voiceEnabled
            setOnCheckedChangeListener { _, c -> s.voiceEnabled = c }
        })
        slider("ความเร็วเสียงพากย์ (10 = ปกติ)", 6, 25, s.voiceRate, "") { s.voiceRate = it }
        note("แนะนำให้ปิดเสียงพูดในเกม หรือใส่หูฟังฟังเสียงพากย์")

        title("3. แบบ A: เล่นผ่าน PS Remote Play บนมือถือเครื่องนี้")
        note("ต้องเปิด Remote Play ใน PS5 ก่อน (Settings > System > Remote Play)\nตอนขออนุญาตจับภาพ ให้เลือก \"ทั้งหน้าจอ\"")
        button("▶ เริ่มแปล + เปิด PS Remote Play") {
            afterStart = { toast("เริ่มแปลแล้ว กำลังเปิด PS Remote Play…"); openRemotePlay() }
            startScreenMode()
        }
        button("เปิด PS Remote Play อย่างเดียว") { openRemotePlay() }
        button("■ หยุดแปล") {
            startService(Intent(this, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_STOP))
        }

        title("ทดลองกับ YouTube / แอปอื่น")
        note("เปิดคลิปเกม GTA ที่มีซับภาษาอังกฤษบน YouTube แล้วหมุนจอแนวนอนเต็มจอ แอปจะแปลซับที่อยู่ในแถบซับ (ปรับตำแหน่งได้ในข้อ 2)")
        button("▶ เริ่มแปล + เปิด YouTube") {
            afterStart = {
                toast("เริ่มแปลแล้ว เปิดคลิปที่มีซับภาษาอังกฤษได้เลย")
                val yt = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
                startActivity(yt ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=gta+5+cutscene+subtitles")))
            }
            startScreenMode()
        }
        button("▶ เริ่มแปลอย่างเดียว (เปิดแอปไหนก็ได้เอง)") {
            afterStart = { toast("เริ่มแปลแล้ว สลับไปแอปที่ต้องการได้เลย"); moveTaskToBack(true) }
            startScreenMode()
        }

        title("3. แบบ B: ส่องกล้องไปที่จอทีวี")
        note("ใช้ได้กับทุกแบบ ไม่ต้องใช้ Remote Play (เหมาะถ้าแบบ A ได้ภาพดำ)")
        button("📷 เปิดโหมดกล้อง") {
            startActivity(Intent(this, CameraActivity::class.java))
        }

        return ScrollView(this).apply { addView(col) }
    }

    private fun startScreenMode() {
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
        if (ScreenTranslateService.running) {
            toast("กำลังแปลอยู่แล้ว"); afterStart(); return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= 34)
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else mpm.createScreenCaptureIntent()
        projectionLauncher.launch(intent)
    }

    private fun openRemotePlay() {
        val launch = packageManager.getLaunchIntentForPackage(remotePlayPkg)
        if (launch != null) startActivity(launch)
        else try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$remotePlayPkg")))
        } catch (e: Exception) {
            startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$remotePlayPkg")))
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

}
