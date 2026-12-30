package com.yourname.aistickerclipper.whatsapp
import android.content.*
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.json.JSONArray
import java.io.File
class StickerContentProvider : ContentProvider() {
    private lateinit var matcher: UriMatcher
    private lateinit var authority: String
    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        authority = "${ctx.packageName}.stickercontentprovider"
        matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, "metadata", 1); addURI(authority, "metadata/*", 2)
            addURI(authority, "stickers/*", 3); addURI(authority, "stickers_asset/*/*", 4)
        }
        return true
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, sa: Array<out String>?, so: String?): Cursor? {
        val ctx = context ?: return null
        val root = File(ctx.filesDir, "whatsapp_packs")
        return when (matcher.match(uri)) {
            1 -> packsCursor(root.listFiles()?.filter { it.isDirectory } ?: emptyList())
            2 -> { val d = File(root, uri.lastPathSegment ?: return null); packsCursor(if (d.exists()) listOf(d) else emptyList()) }
            3 -> stickersCursor(File(root, uri.lastPathSegment ?: return null))
            else -> null
        }
    }
    private fun packsCursor(dirs: List<File>): Cursor {
        val c = MatrixCursor(arrayOf("sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon", "android_play_store_link", "ios_app_download_link", "sticker_pack_publisher_email", "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website", "sticker_pack_license_agreement_website", "image_data_version", "whatsapp_will_not_avoid_cache", "animated_sticker_pack"))
        for (d in dirs) c.addRow(arrayOf<Any?>(d.name, "AI Pack ${d.name}", "AI Sticker Clipper", "tray.png", "", "", "", "", "", "", "1", 0, 1))
        return c
    }
    private fun stickersCursor(dir: File): Cursor {
        val c = MatrixCursor(arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text", "sticker_sound_file_name"))
        val f = File(dir, "index.json"); if (!f.exists()) return c
        val arr = JSONArray(f.readText())
        for (i in 0 until arr.length()) { val o = arr.getJSONObject(i); c.addRow(arrayOf<Any?>(o.getString("webp"), o.optString("emojis", "😂"), o.optString("label", "sticker"), o.optString("opus", ""))) }
        return c
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null; if (matcher.match(uri) != 4) return null
        val seg = uri.pathSegments; if (seg.size < 3) return null
        val f = File(File(File(ctx.filesDir, "whatsapp_packs"), seg[1]), seg[2])
        return if (f.exists()) ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) else null
    }
    override fun getType(uri: Uri) = when (matcher.match(uri)) {
        1, 2 -> "vnd.android.cursor.dir/vnd.$authority.metadata"
        3 -> "vnd.android.cursor.dir/vnd.$authority.stickers"
        4 -> if (uri.lastPathSegment?.endsWith(".opus") == true) "audio/ogg" else "image/webp"
        else -> null
    }
    override fun insert(u: Uri, v: ContentValues?) = null
    override fun delete(u: Uri, s: String?, sa: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, sa: Array<out String>?) = 0
}
