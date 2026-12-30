package com.yourname.aistickerclipper.watcher

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.yourname.aistickerclipper.ai.OnDeviceAiBrain
import com.yourname.aistickerclipper.converter.PackStorageHelper
import com.yourname.aistickerclipper.search.WebStickerGrabberActivity
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

class AiScreenWatcherService : Service() {

    private var proj: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var wm: WindowManager? = null
    private var overlay: View? = null
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var busy = false

    private val projCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            handler.post {
                Toast.makeText(this@AiScreenWatcherService, "Screen capture stopped by system", Toast.LENGTH_SHORT).show()
                stopSelf()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }

        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel("ai_w", "AI Watcher", NotificationManager.IMPORTANCE_LOW)
        )
        val stopPi = PendingIntent.getService(
            this, 0,
            Intent(this, AiScreenWatcherService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, "ai_w")
            .setContentTitle("AI Sticker Watcher")
            .setContentText("Tap Clip+Sound or AI Search")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(101, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(101, n)
        }

        val rc = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = intent?.getParcelableExtra("DATA")

        if (rc == Activity.RESULT_OK && data != null) {
            proj?.unregisterCallback(projCallback)
            proj?.stop()
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            proj = mpm.getMediaProjection(rc, data)?.apply {
                registerCallback(projCallback, handler)
            }
            showOverlay()
        }
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        if (overlay != null) return
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 20
            y = 240
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = 0.85f
        }
        box.addView(Button(this).apply {
            text = "Clip+Sound"
            setOnClickListener { if (!busy) recordClip(5) }
        })
        box.addView(Button(this).apply {
            text = "AI Search"
            setOnClickListener { if (!busy) snapSearch() }
        })
        overlay = box
        wm?.addView(box, p)
    }

    private fun toast(msg: String) {
        handler.post {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun snapSearch() {
        val mp = proj ?: run {
            toast("Restart Watcher from app first")
            return
        }
        busy = true
        try {
            val m = resources.displayMetrics
            val w = m.widthPixels
            val h = m.heightPixels
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            val v = mp.createVirtualDisplay(
                "Snap", w, h, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                r.surface, null, handler
            )
            handler.postDelayed({
                try {
                    val img = r.acquireLatestImage()
                    if (img != null) {
                        val pl = img.planes[0]
                        val pad = pl.rowStride - pl.pixelStride * w
                        val b = Bitmap.createBitmap(
                            w + pad / pl.pixelStride, h, Bitmap.Config.ARGB_8888
                        )
                        b.copyPixelsFromBuffer(pl.buffer)
                        img.close()
                        val clean = Bitmap.createBitmap(b, 0, 0, w, h)
                        v.release()
                        r.close()
                        CoroutineScope(Dispatchers.IO).launch {
                            val res = OnDeviceAiBrain.analyzeScreenFrame(clean)
                            busy = false
                            startActivity(
                                Intent(this@AiScreenWatcherService, WebStickerGrabberActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    .putExtra("QUERY", res.searchKeywords)
                            )
                        }
                    } else {
                        v.release()
                        r.close()
                        busy = false
                        toast("No screen frame captured, try again")
                    }
                } catch (t: Throwable) {
                    runCatching { v.release(); r.close() }
                    busy = false
                    toast("AI Search error: ${t.message}")
                }
            }, 250)
        } catch (t: Throwable) {
            busy = false
            toast("Snap failed: ${t.message}")
        }
    }

    private fun recordClip(sec: Int) {
        val mp = proj ?: run {
            toast("Restart Watcher from app first")
            return
        }
        busy = true

        val m = resources.displayMetrics
        val rawW = m.widthPixels
        val rawH = m.heightPixels
        // Safe 16-aligned <= 720p resolution so Android 12 hardware encoders do not crash
        val scale = minOf(1.0f, 720f / rawW.toFloat())
        val w = (((rawW * scale).toInt() / 16) * 16).coerceAtLeast(256)
        val h = (((rawH * scale).toInt() / 16) * 16).coerceAtLeast(256)

        val dir = File(filesDir, "captures").apply { mkdirs() }
        val vf = File(dir, "raw.mp4").apply { delete() }
        val pf = File(dir, "raw.pcm").apply { delete() }

        var rec: MediaRecorder? = null
        var ar: AudioRecord? = null

        try {
            rec = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()).apply {
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoSize(w, h)
                setVideoFrameRate(24)
                setVideoEncodingBitRate(2_000_000)
                setOutputFile(vf.absolutePath)
                prepare()
            }

            vd?.release()
            vd = mp.createVirtualDisplay(
                "Cap", w, h, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                rec.surface, null, null
            )

            // Try internal clip sound capture (falls back to silent sticker if blocked)
            try {
                val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                val mb = AudioRecord.getMinBufferSize(
                    48000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                ar = AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(48000)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(mb * 2)
                    .setAudioPlaybackCaptureConfig(cfg)
                    .build()
                ar.startRecording()
            } catch (_: Throwable) {
                runCatching { ar?.release() }
                ar = null
            }

            rec.start()
            toast("Recording ${sec}s sticker + clip sound...")
        } catch (t: Throwable) {
            runCatching { ar?.release() }
            runCatching { rec?.release() }
            runCatching { vd?.release(); vd = null }
            busy = false
            toast("Recorder failed: ${t.javaClass.simpleName}: ${t.message}")
            return
        }

        val activeRec = rec
        val activeAr = ar

        thread {
            try {
                val end = System.currentTimeMillis() + sec * 1000L
                if (activeAr != null) {
                    val buf = ByteArray(4096)
                    FileOutputStream(pf).use { f ->
                        while (System.currentTimeMillis() < end && busy) {
                            val n = activeAr.read(buf, 0, buf.size)
                            if (n > 0) f.write(buf, 0, n)
                        }
                    }
                } else {
                    while (System.currentTimeMillis() < end && busy) {
                        Thread.sleep(100)
                    }
                }

                runCatching { activeAr?.stop() }
                runCatching { activeAr?.release() }
                runCatching { activeRec.stop() }
                runCatching { activeRec.release() }
                runCatching { vd?.release(); vd = null }

                if (!vf.exists() || vf.length() < 1000) {
                    toast("Empty video recorded")
                    busy = false
                    return@thread
                }

                var crop = ""
                val ret = MediaMetadataRetriever()
                runCatching {
                    ret.setDataSource(vf.absolutePath)
                    ret.getFrameAtTime(500_000)?.let { frame ->
                        val r = runBlocking { OnDeviceAiBrain.analyzeScreenFrame(frame) }.cropBox
                        crop = "crop=${r.width()}:${r.height()}:${r.left}:${r.top},"
                    }
                }
                runCatching { ret.release() }

                val ow = File(dir, "s.webp")
                val oo = File(dir, "s.opus")
                var ok = false
                for ((q, fps) in listOf(55 to 15, 35 to 12, 20 to 10)) {
                    ow.delete()
                    val s = FFmpegKit.execute(
                        "-y -i \"${vf.absolutePath}\" -t 10 " +
                            "-vf \"${crop}scale=512:512:force_original_aspect_ratio=decrease," +
                            "pad=512:512:(ow-iw)/2:(oh-ih)/2:color=0x00000000,fps=$fps\" " +
                            "-vcodec libwebp -lossless 0 -compression_level 6 -q:v $q -loop 0 -an \"${ow.absolutePath}\""
                    )
                    if (ReturnCode.isSuccess(s.returnCode) && ow.exists() && ow.length() in 100..500_000) {
                        ok = true
                        break
                    }
                }

                var hasAud = false
                if (pf.exists() && pf.length() > 1000) {
                    val os = FFmpegKit.execute(
                        "-y -f s16le -ar 48000 -ac 1 -i \"${pf.absolutePath}\" -t 10 " +
                            "-af \"loudnorm,aresample=48000:async=1:first_pts=0\" " +
                            "-c:a libopus -b:a 32k -map_metadata -1 \"${oo.absolutePath}\""
                    )
                    hasAud = ReturnCode.isSuccess(os.returnCode) && oo.exists() && oo.length() in 100..256_000
                }

                if (ok) {
                    val id = PackStorageHelper.addStickerToAvailablePack(this, ow, if (hasAud) oo else null)
                    toast(if (hasAud) "Saved sticker + sound to $id!" else "Saved silent sticker to $id!")
                } else {
                    toast("WebP conversion failed (check size/FFmpeg)")
                }
            } catch (t: Throwable) {
                toast("Clip error: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                vf.delete()
                pf.delete()
                File(dir, "s.webp").delete()
                File(dir, "s.opus").delete()
                busy = false
            }
        }
    }

    override fun onDestroy() {
        busy = false
        overlay?.let { runCatching { wm?.removeView(it) } }
        overlay = null
        runCatching { vd?.release() }
        runCatching { proj?.unregisterCallback(projCallback) }
        runCatching { proj?.stop() }
        super.onDestroy()
    }

    override fun onBind(i: Intent?): IBinder? = null
} 
