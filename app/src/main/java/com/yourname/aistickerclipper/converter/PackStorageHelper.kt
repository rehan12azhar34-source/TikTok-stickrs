package com.yourname.aistickerclipper.converter
import android.content.Context
import android.graphics.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
object PackStorageHelper {
    @Synchronized
    fun addStickerToAvailablePack(context: Context, webpSourceFile: File, opusSourceFile: File?, emojis: String = "😂", label: String = "sticker"): String {
        val root = File(context.filesDir, "whatsapp_packs").apply { mkdirs() }
        val existing = root.listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList()
        val packDir = existing.firstOrNull { d -> val f = File(d, "index.json"); (if (f.exists()) JSONArray(f.readText()).length() else 0) < 30 }
            ?: File(root, "pack_${(existing.size + 1).toString().padStart(3, '0')}").apply { mkdirs() }
        val indexFile = File(packDir, "index.json")
        val arr = if (indexFile.exists()) JSONArray(indexFile.readText()) else JSONArray()
        val idStr = (arr.length() + 1).toString().padStart(3, '0')
        val destWebp = File(packDir, "$idStr.webp")
        webpSourceFile.copyTo(destWebp, overwrite = true)
        var destOpusName = ""
        if (opusSourceFile != null && opusSourceFile.exists() && opusSourceFile.length() in 100..256_000) {
            val destOpus = File(packDir, "$idStr.opus")
            opusSourceFile.copyTo(destOpus, overwrite = true)
            destOpusName = destOpus.name
        }
        arr.put(JSONObject().apply { put("webp", destWebp.name); put("opus", destOpusName); put("emojis", emojis); put("label", label) })
        indexFile.writeText(arr.toString())
        val tray = File(packDir, "tray.png")
        if (!tray.exists()) {
            val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawCircle(48f, 48f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#25D366") })
            c.drawText("AI", 48f, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 34f; textAlign = Paint.Align.CENTER })
            FileOutputStream(tray).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return packDir.name
    }
    fun listAllPacks(context: Context): List<Pair<String, Int>> {
        val root = File(context.filesDir, "whatsapp_packs")
        if (!root.exists()) return emptyList()
        return root.listFiles { f -> f.isDirectory }?.sortedBy { it.name }?.map { d ->
            val idx = File(d, "index.json")
            d.name to (if (idx.exists()) JSONArray(idx.readText()).length() else 0)
        } ?: emptyList()
    }
}
