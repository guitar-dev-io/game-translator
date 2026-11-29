package com.gtatranslator.app

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object TextUtil {
    private val spaces = Regex("\\s+")
    private val letters = Regex("[A-Za-z]")

    fun clean(text: String): String {
        val t = text.replace(spaces, " ").trim()
        return if (letters.findAll(t).count() < 3) "" else t
    }

    /** ความคล้ายของข้อความ 0..1 (Levenshtein) */
    fun similar(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val s = a.lowercase()
        val t = b.lowercase()
        var prev = IntArray(t.length + 1) { it }
        var cur = IntArray(t.length + 1)
        for (i in 1..s.length) {
            cur[0] = i
            for (j in 1..t.length) {
                val cost = if (s[i - 1] == t[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return 1.0 - prev[t.length].toDouble() / max(s.length, t.length)
    }
}

/** ภาพแถบซับไม่เปลี่ยน = ไม่ต้อง OCR ซ้ำ */
class ChangeDetector(private val threshold: Float = 5f) {
    private var prev: IntArray? = null

    fun changed(bmp: Bitmap): Boolean {
        val w = 64
        val h = 16
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bmp) small.recycle()
        val gray = IntArray(px.size) {
            val c = px[it]
            (((c shr 16) and 0xff) * 3 + ((c shr 8) and 0xff) * 6 + (c and 0xff)) / 10
        }
        val p = prev
        if (p == null) {
            prev = gray
            return true
        }
        var sum = 0L
        for (i in gray.indices) sum += abs(gray[i] - p[i])
        val diff = sum.toFloat() / gray.size
        return if (diff > threshold) {
            prev = gray
            true
        } else false
    }
}

/** กันการแปลซ้ำ / ข้อความที่อ่านไม่ครบ / ซ่อนเมื่อซับหาย */
class SubtitleTracker(private val stableReads: Int = 2, private val hideAfterMs: Long = 2000) {
    sealed class Event {
        data class Show(val text: String) : Event()
        object Hide : Event()
    }

    private var candidate = ""
    private var count = 0
    private var shown = ""
    private var lastSeen = 0L

    fun update(text: String, now: Long): Event? {
        if (text.isEmpty()) {
            candidate = ""
            count = 0
            if (shown.isNotEmpty() && now - lastSeen > hideAfterMs) {
                shown = ""
                return Event.Hide
            }
            return null
        }
        lastSeen = now
        if (TextUtil.similar(text, candidate) > 0.9) {
            count++
            if (text.length > candidate.length) candidate = text
        } else {
            candidate = text
            count = 1
        }
        if (count >= stableReads && TextUtil.similar(candidate, shown) < 0.85) {
            shown = candidate
            return Event.Show(shown)
        }
        return null
    }
}
