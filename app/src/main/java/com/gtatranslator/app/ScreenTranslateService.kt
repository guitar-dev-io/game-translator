package com.gtatranslator.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * จับภาพหน้าจอมือถือ (ที่เปิด PS Remote Play อยู่) -> อ่านซับ -> แปล -> แสดงลอยทับ
 */
class ScreenTranslateService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.gtatranslator.app.STOP"
        private const val CHANNEL = "translator"
        private const val INTERVAL_MS = 250L
        @Volatile var running = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val lock = Any()

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var loop: Job? = null
    private var overlay: OverlayController? = null
    private var pipeline: SubtitlePipeline? = null
    private lateinit var settings: AppSettings
    private lateinit var uiContext: Context

    private var blackSince = 0L
    private var warnedBlack = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        if (data == null || projection != null) return START_NOT_STICKY

        settings = AppSettings(this)
        uiContext = if (Build.VERSION.SDK_INT >= 30) {
            val dm = getSystemService(DisplayManager::class.java)
            createDisplayContext(dm.getDisplay(Display.DEFAULT_DISPLAY))
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else this

        val ov = OverlayController(uiContext, settings).also { it.attach() }
        overlay = ov
        val pl = SubtitlePipeline(
            settings, scope,
            onShow = { o, t -> ov.show(o, t) },
            onHide = { ov.hide() },
            onStatus = { ov.status(it) },
            speaker = if (settings.voiceEnabled)
                Speaker(this, settings.voiceRate / 10f) { ov.status(it, 8000) } else null,
        )
        pipeline = pl

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(code, data)
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, Handler(Looper.getMainLooper()))
        projection = mp
        createOrResizeDisplay()
        running = true

        scope.launch { pl.prepare() }
        loop = scope.launch(worker) {
            while (isActive) {
                val t0 = SystemClock.elapsedRealtime()
                try { tick(pl) } catch (_: Exception) { }
                delay((INTERVAL_MS - (SystemClock.elapsedRealtime() - t0)).coerceAtLeast(10))
            }
        }
        return START_NOT_STICKY
    }

    private fun createOrResizeDisplay() = synchronized(lock) {
        val size = screenSize(uiContext)
        val dpi = resources.displayMetrics.densityDpi
        val newReader = ImageReader.newInstance(size.x, size.y, PixelFormat.RGBA_8888, 2)
        val vd = virtualDisplay
        if (vd == null) {
            virtualDisplay = projection?.createVirtualDisplay(
                "gta-translator", size.x, size.y, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                newReader.surface, null, null
            )
        } else {
            vd.resize(size.x, size.y, dpi)
            vd.surface = newReader.surface
        }
        reader?.close()
        reader = newReader
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // หมุนจอ (แนวตั้ง <-> แนวนอน)
        if (projection != null) {
            createOrResizeDisplay()
            overlay?.reposition()
        }
    }

    private suspend fun tick(pl: SubtitlePipeline) {
        val crop: Bitmap? = synchronized(lock) {
            val img = reader?.acquireLatestImage()
            img?.use { cropSubtitle(it) }
        }
        pl.process(crop)
    }

    /** ตัดเฉพาะแถบซับจากภาพหน้าจอ + ตรวจว่าภาพดำ (แอปบล็อกการจับภาพ) หรือไม่ */
    private fun cropSubtitle(img: Image): Bitmap? {
        val plane = img.planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * img.width
        val full = Bitmap.createBitmap(img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(plane.buffer)

        checkBlack(full, img.width, img.height)

        val top = (img.height * settings.regionTop / 100f).toInt().coerceIn(0, img.height - 2)
        val h = (img.height * settings.regionHeight / 100f).toInt().coerceIn(1, img.height - top)
        val left = (img.width * 0.10f).toInt()
        val w = (img.width * 0.80f).toInt()
        val crop = Bitmap.createBitmap(full, left, top, w, h)
        full.recycle()
        return crop
    }

    private fun checkBlack(bmp: Bitmap, w: Int, h: Int) {
        var bright = 0
        for (yi in 1..9) for (xi in 1..9) {
            val c = bmp.getPixel(w * xi / 10, h * yi / 10)
            val lum = (((c shr 16) and 0xff) + ((c shr 8) and 0xff) + (c and 0xff)) / 3
            if (lum > 12) bright++
        }
        val now = SystemClock.elapsedRealtime()
        if (bright == 0) {
            if (blackSince == 0L) blackSince = now
            if (!warnedBlack && now - blackSince > 4000) {
                warnedBlack = true
                Handler(Looper.getMainLooper()).post {
                    overlay?.status("ภาพที่จับได้เป็นสีดำ: แอปนี้อาจบล็อกการจับภาพ ลองใช้ 'โหมดกล้อง' แทน", 8000)
                }
            }
        } else blackSince = 0L
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "กำลังแปลซับ", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, ScreenTranslateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("GTA Translator กำลังแปลซับ")
            .setContentText("แตะเพื่อตั้งค่า")
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "หยุด", stop)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, 1, n, type)
    }

    override fun onDestroy() {
        running = false
        loop?.cancel()
        synchronized(lock) {
            virtualDisplay?.release(); virtualDisplay = null
            reader?.close(); reader = null
        }
        projection?.stop(); projection = null
        overlay?.detach(); overlay = null
        pipeline?.close(); pipeline = null
        scope.cancel()
        worker.close()
        super.onDestroy()
    }
}
