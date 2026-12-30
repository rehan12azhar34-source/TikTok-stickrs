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

class BulkStickerWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_URLS_FILE = "urls_file_path"
        private const val NOTIF_ID = 202
        private const val CHANNEL_ID = "bulk_sticker_channel"

        fun enqueueUrls(context: Context, urls: List<String>) {
            val queueFile = File(context.cacheDir, "bulk_urls_${System.currentTimeMillis()}.txt")
            queueFile.writeText(urls.distinct().joinToString("\n"))

            val req = OneTimeWorkRequestBuilder<BulkStickerWorker>()
                .setInputData(workDataOf(KEY_URLS_FILE to queueFile.absolutePath))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()

            WorkManager.getInstance(context).enqueue(req)
        }
    }

    private val client = OkHttpClient()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val urlsPath = inputData.getString(KEY_URLS_FILE) ?: return@withContext Result.failure()
        val urlsFile = File(urlsPath)
        if (!urlsFile.exists()) return@withContext Result.failure()

        val urls = urlsFile.readLines().filter { it.startsWith("http") }
        val tempDir = File(applicationContext.cacheDir, "bulk_tmp").apply { mkdirs() }

        setForeground(createForegroundInfo(0, urls.size))

        urls.forEachIndexed { index, url ->
            if (isStopped) return@withContext Result.retry()

            val downloaded = downloadFile(url, tempDir, index)
            if (downloaded != null) {
                val outWebp = File(tempDir, "conv_$index.webp")
                val outOpus = File(tempDir, "conv_$index.opus")

                if (convertToCompliantWebp(downloaded, outWebp)) {
                    val hasAudio = extractCompliantOpus(downloaded, outOpus)
                    PackStorageHelper.addStickerToAvailablePack(
                        context = applicationContext,
                        webpSourceFile = outWebp,
                        opusSourceFile = if (hasAudio) outOpus else null
                    )
                }
                downloaded.delete()
                outWebp.delete()
                outOpus.delete()
            }

            if (index % 5 == 0 || index == urls.lastIndex) {
                setForeground(createForegroundInfo(index + 1, urls.size))
            }
        }

        urlsFile.delete()
        Result.success()
    }

    private fun downloadFile(url: String, dir: File, idx: Int): File? {
        return runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val ext = when {
                    url.contains(".mp4", true) -> "mp4"
                    url.contains(".gif", true) -> "gif"
                    url.contains(".webp", true) -> "webp"
                    else -> "png"
                }
                val out = File(dir, "raw_$idx.$ext")
                resp.body?.byteStream()?.use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
                out
            }
        }.getOrNull()
    }

    private fun convertToCompliantWebp(input: File, output: File): Boolean {
        val attempts = listOf(
            Triple(60, 15, 10),
            Triple(35, 12, 8),
            Triple(20, 10, 5)
        )
        for ((quality, fps, maxSec) in attempts) {
            output.delete()
            val cmd = "-y -i \"${input.absolutePath}\" -t $maxSec " +
                "-vf \"scale=512:512:force_original_aspect_ratio=decrease," +
                "pad=512:512:(ow-iw)/2:(oh-ih)/2:color=0x00000000,fps=$fps\" " +
                "-vcodec libwebp -lossless 0 -compression_level 6 -q:v $quality -loop 0 -an " +
                "\"${output.absolutePath}\""
            val session = FFmpegKit.execute(cmd)
            if (ReturnCode.isSuccess(session.returnCode) &&
                output.exists() && output.length() in 100..500_000
            ) {
                return true
            }
        }
        return false
    }

    private fun extractCompliantOpus(input: File, output: File): Boolean {
        output.delete()
        val cmd = "-y -i \"${input.absolutePath}\" -t 10 -vn -ac 1 " +
            "-af \"loudnorm,aresample=48000:async=1:first_pts=0\" " +
            "-c:a libopus -b:a 32k -map_metadata -1 " +
            "\"${output.absolutePath}\""
        val session = FFmpegKit.execute(cmd)
        return ReturnCode.isSuccess(session.returnCode) &&
            output.exists() && output.length() in 100..256_000
    }

    private fun createForegroundInfo(done: Int, total: Int): ForegroundInfo {
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Bulk Sticker Downloads", NotificationManager.IMPORTANCE_LOW)
        )
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Downloading & Converting Stickers")
            .setContentText("$done / $total stickers packed into WhatsApp")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIF_ID, notif)
    }
}
