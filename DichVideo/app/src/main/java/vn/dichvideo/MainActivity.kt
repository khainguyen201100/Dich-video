package vn.dichvideo

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }
        fun button(t: String, f: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        fun check(t: String, on: Boolean, f: (Boolean) -> Unit) = box.addView(CheckBox(this).apply {
            text = t; isChecked = on; setOnCheckedChangeListener { _, v -> f(v) }
        })
        check("Phụ đề", CaptureService.showSub) { CaptureService.showSub = it }
        check("Giọng đọc", CaptureService.speak) { CaptureService.speak = it }
        check("Video tiếng Nhật (bỏ tích = tiếng Anh)", CaptureService.japanese) { CaptureService.japanese = it }
        button("Bắt đầu") { start() }
        button("Dừng") { stopService(Intent(this, CaptureService::class.java)) }
        button("Cập nhật") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/khainguyen201100/Dich-video/releases/latest/download/app-debug.apk")))
        }
        setContentView(box)
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val pm = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(pm.createScreenCaptureIntent(), 2)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req == 2 && res == RESULT_OK && data != null)
            startForegroundService(Intent(this, CaptureService::class.java).putExtra("code", res).putExtra("data", data))
    }
}
