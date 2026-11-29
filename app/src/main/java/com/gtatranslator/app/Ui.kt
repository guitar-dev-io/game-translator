package com.gtatranslator.app

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.doAfterTextChanged

/** ชุดสี/ชิ้นส่วน UI ธีมมืดสไตล์เกม ใช้ร่วมกันทุกหน้า */
object Ui {
    const val BG_TOP = 0xFF1C0F27.toInt()
    const val BG_BOTTOM = 0xFF0B0710.toInt()
    const val CARD = 0xFF1F1829.toInt()
    const val CARD_HI = 0xFF2A2036.toInt()
    const val STROKE = 0xFF372A47.toInt()
    const val TEXT = 0xFFF4EFF9.toInt()
    const val SUB = 0xFFA89BB8.toInt()
    const val PINK = 0xFFE8508A.toInt()
    const val ORANGE = 0xFFF5A05A.toInt()
    const val PURPLE = 0xFF9B6CF6.toInt()
    const val GREEN = 0xFF3DDC84.toInt()
    const val RED = 0xFFE5605F.toInt()

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
    fun dpf(ctx: Context, v: Int) = v * ctx.resources.displayMetrics.density

    /** ตั้งพื้นหลังไล่สี + สีแถบสถานะ แล้วคืนคอลัมน์หลักที่เลื่อนได้ */
    fun screen(a: Activity): LinearLayout {
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 35) {
            a.window.statusBarColor = BG_TOP
            a.window.navigationBarColor = BG_BOTTOM
        }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 18), dp(a, 22), dp(a, 18), dp(a, 40))
        }
        val scroll = ScrollView(a).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(BG_TOP, BG_BOTTOM))
            isFillViewport = true
            fitsSystemWindows = true
            addView(col)
        }
        a.setContentView(scroll)
        return col
    }

    fun rounded(ctx: Context, fill: Int, radiusDp: Int = 20, stroke: Int? = STROKE) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dpf(ctx, radiusDp)
        if (stroke != null) setStroke(dp(ctx, 1), stroke)
    }

    fun gradient(ctx: Context, colors: IntArray, radiusDp: Int = 999, oval: Boolean = false) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            if (oval) shape = GradientDrawable.OVAL else cornerRadius = dpf(ctx, radiusDp)
        }

    fun ripple(v: View) {
        val tv = TypedValue()
        v.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        v.foreground = v.context.getDrawable(tv.resourceId)
        v.isClickable = true
    }

    fun text(ctx: Context, s: String, sizeSp: Float = 15f, color: Int = TEXT, bold: Boolean = false) =
        TextView(ctx).apply {
            text = s
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

    fun lp(w: Int = -1, h: Int = -2, top: Int = 0, ctx: Context? = null) =
        LinearLayout.LayoutParams(w, h).apply { if (ctx != null) topMargin = dp(ctx, top) }

    /** หัวข้อส่วน (ตัวเล็กสีจาง) */
    fun section(parent: LinearLayout, s: String) {
        val ctx = parent.context
        parent.addView(text(ctx, s, 13f, SUB, true).apply {
            letterSpacing = 0.04f
            setPadding(dp(ctx, 4), dp(ctx, 22), 0, dp(ctx, 8))
        })
    }

    fun card(parent: LinearLayout, topDp: Int = 0): LinearLayout {
        val ctx = parent.context
        val c = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(ctx, CARD)
            setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
        }
        parent.addView(c, lp(top = topDp, ctx = ctx))
        return c
    }

    /** ปุ่มแคปซูลไล่สี (filled) หรือแบบขอบ */
    fun button(parent: LinearLayout, label: String, filled: Boolean = true, topDp: Int = 10, onClick: (TextView) -> Unit): TextView {
        val ctx = parent.context
        val b = text(ctx, label, 15f, TEXT, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 16), dp(ctx, 13), dp(ctx, 16), dp(ctx, 13))
            background = if (filled) gradient(ctx, intArrayOf(PINK, ORANGE)) else rounded(ctx, CARD_HI, 999)
            ripple(this)
            setOnClickListener { onClick(this) }
        }
        parent.addView(b, lp(top = topDp, ctx = ctx))
        return b
    }

    /** แถวเมนู: ไอคอน + ชื่อ + คำอธิบาย (คืน TextView คำอธิบายไว้อัปเดตภายหลัง) */
    fun tile(parent: LinearLayout, icon: String, title: String, sub: String, topDp: Int = 10, onClick: () -> Unit): TextView {
        val ctx = parent.context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(ctx, CARD)
            setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 14))
            ripple(this)
            setOnClickListener { onClick() }
        }
        row.addView(text(ctx, icon, 22f).apply {
            gravity = Gravity.CENTER
            background = rounded(ctx, CARD_HI, 14, null)
        }, LinearLayout.LayoutParams(dp(ctx, 46), dp(ctx, 46)))
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 14), 0, 0, 0)
        }
        col.addView(text(ctx, title, 16f, TEXT, true))
        val subTv = text(ctx, sub, 13f, SUB)
        col.addView(subTv)
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(text(ctx, "›", 22f, SUB))
        parent.addView(row, lp(top = topDp, ctx = ctx))
        return subTv
    }

    /** แถวชิป เลือกได้ทีละตัว */
    fun chips(parent: LinearLayout, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
        val ctx = parent.context
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val views = mutableListOf<Pair<String, TextView>>()
        fun paint(sel: String) = views.forEach { (k, v) ->
            val on = k == sel
            v.background = if (on) gradient(ctx, intArrayOf(PINK, ORANGE)) else rounded(ctx, CARD, 999)
            v.setTextColor(if (on) Color.WHITE else SUB)
        }
        for ((key, label) in options) {
            val chip = text(ctx, label, 14f, SUB, true).apply {
                setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 16), dp(ctx, 9))
                ripple(this)
                setOnClickListener { paint(key); onSelect(key) }
            }
            views += key to chip
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(ctx, 8) })
        }
        paint(selected)
        parent.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }, lp(top = 4, ctx = ctx))
    }

    fun field(
        parent: LinearLayout, hint: String, value: String,
        password: Boolean = false, multiline: Boolean = false, onChange: (String) -> Unit,
    ): EditText {
        val ctx = parent.context
        val e = EditText(ctx).apply {
            this.hint = hint
            setText(value)
            setTextColor(TEXT)
            setHintTextColor(0xFF6F6380.toInt())
            textSize = 15f
            background = rounded(ctx, CARD_HI, 14)
            setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
            inputType = when {
                password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                else -> InputType.TYPE_CLASS_TEXT
            }
            if (multiline) { minLines = 3; gravity = Gravity.TOP or Gravity.START }
            doAfterTextChanged { onChange(it?.toString() ?: "") }
        }
        parent.addView(e, lp(top = 8, ctx = ctx))
        return e
    }

    fun label(parent: LinearLayout, s: String, topDp: Int = 12) {
        val ctx = parent.context
        parent.addView(text(ctx, s, 14f, TEXT, true), lp(top = topDp, ctx = ctx))
    }

    fun note(parent: LinearLayout, s: String, topDp: Int = 4): TextView {
        val ctx = parent.context
        val t = text(ctx, s, 13f, SUB)
        parent.addView(t, lp(top = topDp, ctx = ctx))
        return t
    }

    fun slider(parent: LinearLayout, label: String, min: Int, max: Int, value: Int, fmt: (Int) -> String, onChange: (Int) -> Unit) {
        val ctx = parent.context
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(text(ctx, label, 14f, TEXT), LinearLayout.LayoutParams(0, -2, 1f))
        val v = text(ctx, fmt(value), 14f, ORANGE, true)
        head.addView(v)
        parent.addView(head, lp(top = 14, ctx = ctx))
        parent.addView(SeekBar(ctx).apply {
            this.max = max - min
            progress = value - min
            progressTintList = ColorStateList.valueOf(PINK)
            thumbTintList = ColorStateList.valueOf(ORANGE)
            progressBackgroundTintList = ColorStateList.valueOf(STROKE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, p: Int, fromUser: Boolean) {
                    v.text = fmt(p + min); onChange(p + min)
                }
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) {}
            })
        }, lp(top = 2, ctx = ctx))
    }

    fun switchRow(parent: LinearLayout, title: String, sub: String?, checked: Boolean, topDp: Int = 12, onChange: (Boolean) -> Unit): SwitchCompat {
        val ctx = parent.context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(ctx, title, 15f, TEXT, true))
        if (sub != null) col.addView(text(ctx, sub, 13f, SUB))
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = SwitchCompat(ctx).apply {
            isChecked = checked
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(ORANGE, 0xFF8A7D99.toInt()))
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(PINK, STROKE))
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }
        row.addView(sw)
        parent.addView(row, lp(top = topDp, ctx = ctx))
        row.setOnClickListener { sw.toggle() }
        return sw
    }

    /** หัวหน้าจอ: ปุ่มย้อนกลับ + ชื่อ */
    fun header(a: Activity, parent: LinearLayout, title: String) {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(text(a, "‹", 30f, TEXT).apply {
            gravity = Gravity.CENTER
            background = rounded(a, CARD, 999)
            ripple(this)
            setOnClickListener { a.finish() }
        }, LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)))
        row.addView(text(a, title, 22f, TEXT, true).apply { setPadding(dp(a, 14), 0, 0, 0) })
        parent.addView(row, ViewGroup.LayoutParams(-1, -2))
    }
}
