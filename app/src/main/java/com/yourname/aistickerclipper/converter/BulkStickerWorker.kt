package com.yourname.aistickerclipper.converter
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
class BulkStickerWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        fun enqueueUrls(context: Context, urls: List<String>) {
            val f = File(context.cacheDir, "bulk_urls_${System.currentTimeMillis()}.txt")
            f.writeText(urls.distinct().joinToString("\n"))
            val req = OneTimeWorkRequestBuilder<BulkStickerWorker>().setInputData(workDataOf("urls_file" to f.absolutePath)).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
    private val client = OkHttpClient()
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val f = File(inputData.getString("urls_file") ?: return@withContext Result.failure())
        if (!f.exists()) return@withContext Result.failure()
        val urls = f.readLines().filter { it.startsWith("http") }
        val tmp = File(applicationContext.cacheDir, "bulk_tmp").apply { mkdirs() }
        setForeground(notif(0, urls.size))
        urls.forEachIndexed { idx, url ->
            if (isStopped) return@withContext Result.retry()
            val raw = runCatching {
                client.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val ext = when { url.contains(".mp4", true) -> "mp4"; url.contains(".gif", true) -> "gif"; url.contains(".webp", true) -> "webp"; else -> "png" }
                    val out = File(tmp, "raw_$idx.$ext")
                    r.body?.byteStream()?.use { i -> FileOutputStream(out).use { o -> i.copyTo(o) } }
                    out
                }
            }.getOrNull()
            if (raw != null) {
                val webp = File(tmp, "c_$idx.webp"); val opus = File(tmp, "c_$idx.opus")
                var ok = false
                for ((q, fps, sec) in listOf(Triple(60, 15, 10), Triple(35, 12, 8), Triple(20, 10, 5))) {
                    webp.delete()
                    val s = FFmpegKit.execute("-y -i \"${raw.absolutePath}\" -t $sec -vf \"scale=512:512:force_original_aspect_ratio=decrease,pad=512:512:(ow-iw)/2:(oh-ih)/2:color=0x00000000,fps=$fps\" -vcodec libwebp -lossless 0 -compression_level 6 -q:v $q -loop 0 -an \"${webp.absolutePath}\"")
                    if (ReturnCode.isSuccess(s.returnCode) && webp.exists() && webp.length() in 100..500_000) { ok = true; break }
                }
                if (ok) {
                    opus.delete()
                    val os = FFmpegKit.execute("-y -i \"${raw.absolutePath}\" -t 10 -vn -ac 1 -af \"loudnorm,aresample=48000:async=1:first_pts=0\" -c:a libopus -b:a 32k -map_metadata -1 \"${opus.absolutePath}\"")
                    val hasAud = ReturnCode.isSuccess(os.returnCode) && opus.exists() && opus.length() in 100..256_000
                    PackStorageHelper.addStickerToAvailablePack(applicationContext, webp, if (hasAud) opus else null)
                }
                raw.delete(); webp.delete(); opus.delete()
            }
            if (idx % 5 == 0 || idx == urls.lastIndex) setForeground(notif(idx + 1, urls.size))
        }
        f.delete(); Result.success()
    }
    private fun notif(done: Int, total: Int): ForegroundInfo {
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(NotificationChannel("bulk_ch", "Bulk Stickers", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, "bulk_ch").setContentTitle("Packing Stickers").setContentText("$done / $total").setSmallIcon(android.R.drawable.stat_sys_download).setProgress(total, done, total == 0).setOngoing(true).build()
        return ForegroundInfo(202, n)
    }
}
