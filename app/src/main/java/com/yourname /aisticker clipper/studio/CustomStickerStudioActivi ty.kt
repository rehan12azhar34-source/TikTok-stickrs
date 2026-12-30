package com.yourname.aistickerclipper.studio

import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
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
    private var cutoutBitmap: Bitmap? = null
    private var attachedAudioFile: File? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { removeBackgroundWithAi(it) }
    }

    private val pickSoundClip = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { convertUriToOpusSound(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        preview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 600
            )
            setBackgroundColor(Color.LTGRAY)
        }
        val btnPickPhoto = Button(this).apply { text = "1. Pick Photo (AI Auto Cutout)" }
        val btnPickSound = Button(this).apply { text = "2. Attach Clip Sound (Optional)" }
        val btnSave = Button(this).apply { text = "3. Save Custom Sticker to Pack" }

        btnPickPhoto.setOnClickListener { pickImage.launch("image/*") }
        btnPickSound.setOnClickListener { pickSoundClip.launch("*/*") }
        btnSave.setOnClickListener { saveCustomSticker() }

        root.addView(preview)
        root.addView(btnPickPhoto)
        root.addView(btnPickSound)
        root.addView(btnSave)
        setContentView(root)
    }

    private fun removeBackgroundWithAi(uri: Uri) {
        val raw = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return
        val options = SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
        val segmenter = SubjectSegmentation.getClient(options)

        segmenter.process(InputImage.fromBitmap(raw, 0))
            .addOnSuccessListener { result ->
                val fg = result.foregroundBitmap ?: raw
                cutoutBitmap = fitTo512Square(fg)
                preview.setImageBitmap(cutoutBitmap)
            }
            .addOnFailureListener {
                cutoutBitmap = fitTo512Square(raw)
                preview.setImageBitmap(cutoutBitmap)
                Toast.makeText(this, "Cutout model downloading or fallback used", Toast.LENGTH_SHORT).show()
            }
    }

    private fun fitTo512Square(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = minOf(480f / src.width, 480f / src.height)
        val w = (src.width * scale).toInt()
        val h = (src.height * scale).toInt()
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        canvas.drawBitmap(scaled, (512 - w) / 2f, (512 - h) / 2f, null)
        return out
    }

    private fun convertUriToOpusSound(uri: Uri) {
        val tmpIn = File(cacheDir, "custom_audio_in")
        contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tmpIn).use { output -> input.copyTo(output) }
        }
        val tmpOpus = File(cacheDir, "custom_sound.opus")
        val cmd = "-y -i \"${tmpIn.absolutePath}\" -t 10 -vn -ac 1 " +
            "-af \"loudnorm,aresample=48000:async=1:first_pts=0\" " +
            "-c:a libopus -b:a 32k -map_metadata -1 \"${tmpOpus.absolutePath}\""

        FFmpegKit.executeAsync(cmd) { session ->
            runOnUiThread {
                if (ReturnCode.isSuccess(session.returnCode) && tmpOpus.length() in 100..256_000) {
                    attachedAudioFile = tmpOpus
                    Toast.makeText(this, "Clip sound attached!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "No valid audio found in selected file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun saveCustomSticker() {
        val bmp = cutoutBitmap ?: run {
            Toast.makeText(this, "Pick a photo first!", Toast.LENGTH_SHORT).show()
            return
        }
        val pngTmp = File(cacheDir, "custom_sticker.png")
        FileOutputStream(pngTmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val webpTmp = File(cacheDir, "custom_sticker.webp")
        val cmd = "-y -i \"${pngTmp.absolutePath}\" -vcodec libwebp -q:v 80 \"${webpTmp.absolutePath}\""
        FFmpegKit.executeAsync(cmd) { session ->
            runOnUiThread {
                if (ReturnCode.isSuccess(session.returnCode)) {
                    val packId = PackStorageHelper.addStickerToAvailablePack(
                        context = this,
                        webpSourceFile = webpTmp,
                        opusSourceFile = attachedAudioFile
                    )
                    Toast.makeText(this, "Saved to $packId!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
