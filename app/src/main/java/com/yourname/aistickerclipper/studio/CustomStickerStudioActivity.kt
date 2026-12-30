package com.yourname.aistickerclipper.studio
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.yourname.aistickerclipper.converter.PackStorageHelper
import java.io.File
import java.io.FileOutputStream
class CustomStickerStudioActivity : AppCompatActivity() {
    private lateinit var preview: ImageView
    private var cutout: Bitmap? = null
    private var audioFile: File? = null
    private val pickImg = registerForActivityResult(ActivityResultContracts.GetContent()) { u -> u?.let { segment(it) } }
    private val pickAud = registerForActivityResult(ActivityResultContracts.GetContent()) { u -> u?.let { toOpus(it) } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        preview = ImageView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 600); setBackgroundColor(Color.LTGRAY) }
        val b1 = Button(this).apply { text = "1. Pick Photo (AI Auto Cutout)" }
        val b2 = Button(this).apply { text = "2. Attach Clip Sound (Optional)" }
        val b3 = Button(this).apply { text = "3. Save Custom Sticker" }
        b1.setOnClickListener { pickImg.launch("image/*") }
        b2.setOnClickListener { pickAud.launch("*/*") }
        b3.setOnClickListener { save() }
        root.addView(preview); root.addView(b1); root.addView(b2); root.addView(b3); setContentView(root)
    }
    private fun segment(uri: Uri) {
        val raw = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return
        val seg = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
        seg.process(InputImage.fromBitmap(raw, 0))
            .addOnSuccessListener { r -> cutout = fit512(r.foregroundBitmap ?: raw); preview.setImageBitmap(cutout) }
            .addOnFailureListener { cutout = fit512(raw); preview.setImageBitmap(cutout) }
    }
    private fun fit512(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val sc = minOf(480f / src.width, 480f / src.height)
        val w = (src.width * sc).toInt(); val h = (src.height * sc).toInt()
        Canvas(out).drawBitmap(Bitmap.createScaledBitmap(src, w, h, true), (512 - w) / 2f, (512 - h) / 2f, null)
        return out
    }
    private fun toOpus(uri: Uri) {
        val inF = File(cacheDir, "ca_in"); contentResolver.openInputStream(uri)?.use { i -> FileOutputStream(inF).use { o -> i.copyTo(o) } }
        val outF = File(cacheDir, "ca.opus")
        FFmpegKit.executeAsync("-y -i \"${inF.absolutePath}\" -t 10 -vn -ac 1 -af \"loudnorm,aresample=48000:async=1:first_pts=0\" -c:a libopus -b:a 32k -map_metadata -1 \"${outF.absolutePath}\"") { s ->
            runOnUiThread { if (ReturnCode.isSuccess(s.returnCode) && outF.length() in 100..256_000) { audioFile = outF; Toast.makeText(this, "Sound attached!", Toast.LENGTH_SHORT).show() } }
        }
    }
    private fun save() {
        val bmp = cutout ?: return
        val p = File(cacheDir, "cs.png"); FileOutputStream(p).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val w = File(cacheDir, "cs.webp")
        FFmpegKit.executeAsync("-y -i \"${p.absolutePath}\" -vcodec libwebp -q:v 80 \"${w.absolutePath}\"") { s ->
            runOnUiThread { if (ReturnCode.isSuccess(s.returnCode)) { val id = PackStorageHelper.addStickerToAvailablePack(this, w, audioFile); Toast.makeText(this, "Saved to $id!", Toast.LENGTH_SHORT).show() } }
        }
    }
}
