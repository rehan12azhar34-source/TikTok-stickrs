package com.yourname.aistickerclipper.ai
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
data class ScreenAiResult(val cropBox: Rect, val searchKeywords: String)
object OnDeviceAiBrain {
    private val objDet by lazy { ObjectDetection.getClient(ObjectDetectorOptions.Builder().setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE).enableMultipleObjects().build()) }
    private val ocr by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.65f).build()) }
    suspend fun analyzeScreenFrame(bmp: Bitmap): ScreenAiResult {
        val img = InputImage.fromBitmap(bmp, 0)
        val safe = Rect((bmp.width * 0.05f).toInt(), (bmp.height * 0.15f).toInt(), (bmp.width * 0.85f).toInt(), (bmp.height * 0.78f).toInt())
        val objs = runCatching { objDet.process(img).await() }.getOrDefault(emptyList())
        val best = objs.filter { Rect.intersects(it.boundingBox, safe) }.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
        val box = best?.boundingBox ?: run { val s = (bmp.width * 0.8f).toInt(); val l = (bmp.width - s) / 2; val t = (bmp.height - s) / 2; Rect(l, t, l + s, t + s) }
        val l = box.left.coerceIn(0, bmp.width - 1); val t = box.top.coerceIn(0, bmp.height - 1)
        val w = box.width().coerceIn(1, bmp.width - l); val h = box.height().coerceIn(1, bmp.height - t)
        val cropImg = InputImage.fromBitmap(Bitmap.createBitmap(bmp, l, t, w, h), 0)
        val txt = runCatching { ocr.process(cropImg).await().text }.getOrDefault("").replace("\n", " ").trim()
        val lbl = runCatching { labeler.process(cropImg).await() }.getOrDefault(emptyList()).take(3).joinToString(" ") { it.text }
        val q = listOf(txt, lbl, "sticker gif").filter { it.isNotBlank() }.joinToString(" ")
        return ScreenAiResult(Rect(l, t, l + w, t + h), q)
    }
}
