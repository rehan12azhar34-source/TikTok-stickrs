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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.yourname.aistickerclipper.converter.PackStorageHelper
import com.yourname.aistickerclipper.search.WebStickerGrabberActivity
import com.yourname.aistickerclipper.studio.CustomStickerStudioActivity
import com.yourname.aistickerclipper.watcher.AiScreenWatcherService

class MainActivity : AppCompatActivity() {

    private lateinit var packsContainer: LinearLayout

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svc = Intent(this, AiScreenWatcherService::class.java).apply {
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("DATA", result.data)
            }
            startForegroundService(svc)
            Toast.makeText(this, "Floating AI Grab bubble started!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val btnWatcher = Button(this).apply { text = "Start AI Screen + Sound Watcher (TikTok)" }
        val btnWebGrab = Button(this).apply { text = "Open Free Web Sticker Grabber (1000+ Bulk)" }
        val btnStudio = Button(this).apply { text = "Open Custom Sticker Maker Studio" }
        val btnRefresh = Button(this).apply { text = "Refresh WhatsApp Packs" }

        packsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(packsContainer) }

        btnWatcher.setOnClickListener { startWatcherWithAndroid12Permissions() }
        btnWebGrab.setOnClickListener {
            startActivity(Intent(this, WebStickerGrabberActivity::class.java))
        }
        btnStudio.setOnClickListener {
            startActivity(Intent(this, CustomStickerStudioActivity::class.java))
        }
        btnRefresh.setOnClickListener { refreshPackButtons() }

        root.addView(btnWatcher)
        root.addView(btnWebGrab)
        root.addView(btnStudio)
        root.addView(btnRefresh)
        root.addView(scroll)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refreshPackButtons()
    }

    private fun startWatcherWithAndroid12Permissions() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Allow 'Display over other apps' first", Toast.LENGTH_LONG).show()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1001)
            return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun refreshPackButtons() {
        packsContainer.removeAllViews()
        val packs = PackStorageHelper.listAllPacks(this)
        for ((packId, count) in packs) {
            val btn = Button(this).apply {
                text = "Add $packId to WhatsApp ($count / 30 stickers)"
                isEnabled = count >= 3 // WhatsApp requires at least 3 stickers per pack
                setOnClickListener { sendPackToWhatsApp(packId, "AI Pack $packId") }
            }
            packsContainer.addView(btn)
        }
    }

    private fun sendPackToWhatsApp(packId: String, packName: String) {
        val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            putExtra("sticker_pack_id", packId)
            putExtra("sticker_pack_authority", "$packageName.stickercontentprovider")
            putExtra("sticker_pack_name", packName)
        }
        runCatching { startActivityForResult(intent, 200) }
            .onFailure { Toast.makeText(this, "WhatsApp not installed or pack invalid", Toast.LENGTH_SHORT).show() }
    }
}
