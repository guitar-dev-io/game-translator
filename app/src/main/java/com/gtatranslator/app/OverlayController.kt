package com.gtatranslator.app

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

fun screenSize(ctx: Context): Point {
    val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    return if (Build.VERSION.SDK_INT >= 30) {
        val b = wm.maximumWindowMetrics.bounds
        Point(b.width(), b.height())
    } else {
        val p = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(p)
        p
    }
}

/** กล่องคำแปลลอยทับแอปอื่น (ทะลุการแตะได้ ไม่บังปุ่มควบคุมเกม) */
class OverlayController(private val ctx: Context, private val settings: AppSettings) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val hideStatus = Runnable { if (statusMode) root.visibility = View.GONE }
    private var statusMode = false
    private var attached = false

    private val orig = TextView(ctx).apply {
        setTextColor(0xFFD0D0D0.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.fontSize * 0.6f)
        gravity = Gravity.CENTER
    }
    private val trans = TextView(ctx).apply {
        setTextColor(0xFFFFE14D.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.fontSize.toFloat())
        setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
        gravity = Gravity.CENTER
        paint.isFakeBoldText = true
    }
    private val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(28, 12, 28, 12)
        background = GradientDrawable().apply {
            setColor(0xB4000000.toInt())
            cornerRadius = 24f
        }
        addView(orig)
        addView(trans)
        visibility = View.GONE
    }

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        // Android 12+: overlay ต้องโปร่งแสง <= 0.8 การแตะจึงทะลุไปถึงเกมได้
        alpha = 0.8f
    }

    fun attach() {
        if (attached) return
        wm.addView(root, params)
        attached = true
        reposition()
    }

    /** วางกล่องคำแปลไว้เหนือแถบซับพอดี (ไม่ทับบริเวณที่ OCR อ่าน) */
    fun reposition() {
        if (!attached) return
        val size = screenSize(ctx)
        params.width = (size.x * 0.8f).toInt()
        params.y = (size.y * (100 - settings.regionTop) / 100f).toInt() + 8
        wm.updateViewLayout(root, params)
    }

    fun show(original: String, translated: String) {
        statusMode = false
        handler.removeCallbacks(hideStatus)
        orig.visibility = if (settings.showOriginal) View.VISIBLE else View.GONE
        orig.text = original
        trans.text = translated
        root.visibility = View.VISIBLE
    }

    fun hide() {
        if (!statusMode) root.visibility = View.GONE
    }

    fun status(msg: String, durationMs: Long = 3500) {
        statusMode = true
        orig.visibility = View.GONE
        trans.text = msg
        root.visibility = View.VISIBLE
        handler.removeCallbacks(hideStatus)
        handler.postDelayed(hideStatus, durationMs)
    }

    fun detach() {
        handler.removeCallbacks(hideStatus)
        if (attached) wm.removeView(root)
        attached = false
    }
}
