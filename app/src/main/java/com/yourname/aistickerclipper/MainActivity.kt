package com.yourname.aistickerclipper
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.yourname.aistickerclipper.converter.PackStorageHelper
import com.yourname.aistickerclipper.search.WebStickerGrabberActivity
import com.yourname.aistickerclipper.studio.CustomStickerStudioActivity
import com.yourname.aistickerclipper.watcher.AiScreenWatcherService
class MainActivity : AppCompatActivity() {
    private lateinit var packsBox: LinearLayout
    private val projLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            startForegroundService(Intent(this, AiScreenWatcherService::class.java).putExtra("RESULT_CODE", res.resultCode).putExtra("DATA", res.data))
            Toast.makeText(this, "AI Watcher started!", Toast.LENGTH_SHORT).show()
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        val b1 = Button(this).apply { text = "Start AI Screen + Sound Watcher (TikTok)" }
        val b2 = Button(this).apply { text = "Open Free Web Sticker Grabber (1000+ Bulk)" }
        val b3 = Button(this).apply { text = "Open Custom Sticker Maker Studio" }
        val b4 = Button(this).apply { text = "Refresh WhatsApp Packs" }
        packsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        b1.setOnClickListener { startWatcher() }
        b2.setOnClickListener { startActivity(Intent(this, WebStickerGrabberActivity::class.java)) }
        b3.setOnClickListener { startActivity(Intent(this, CustomStickerStudioActivity::class.java)) }
        b4.setOnClickListener { refreshPacks() }
        root.addView(b1); root.addView(b2); root.addView(b3); root.addView(b4); root.addView(ScrollView(this).apply { addView(packsBox) })
        setContentView(root)
    }
    override fun onResume() { super.onResume(); refreshPacks() }
    private fun startWatcher() {
        if (!Settings.canDrawOverlays(this)) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1001); return }
        projLauncher.launch((getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent())
    }
    private fun refreshPacks() {
        packsBox.removeAllViews()
        for ((id, cnt) in PackStorageHelper.listAllPacks(this)) {
            packsBox.addView(Button(this).apply {
                text = "Add $id to WhatsApp ($cnt / 30 stickers)"
                isEnabled = cnt >= 3
                setOnClickListener {
                    runCatching { startActivityForResult(Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").putExtra("sticker_pack_id", id).putExtra("sticker_pack_authority", "$packageName.stickercontentprovider").putExtra("sticker_pack_name", "AI Pack $id"), 200) }
                        .onFailure { Toast.makeText(this@MainActivity, "WhatsApp not installed", Toast.LENGTH_SHORT).show() }
                }
            })
        }
    }
}
