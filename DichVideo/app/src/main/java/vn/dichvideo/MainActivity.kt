package vn.dichvideo

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.view.View
import android.media.AudioManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import org.json.JSONObject
import java.net.URL
import kotlin.concurrent.thread
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private lateinit var update: Button
    private var busy = false
    private val apk = "https://github.com/khainguyen201100/Dich-video/releases/latest/download/app-debug.apk"

    override fun onResume() {
        super.onResume()
        thread {
            try {
                val json = URL("https://api.github.com/repos/khainguyen201100/Dich-video/releases/latest").readText()
                val latest = JSONObject(json).getString("tag_name").removePrefix("v").toLong()
                if (latest > packageManager.getPackageInfo(packageName, 0).longVersionCode) runOnUiThread {
                    if (!busy) { update.text = "Có bản mới $latest – Cập nhật"; update.visibility = View.VISIBLE }
                }
            } catch (e: Exception) { } // Mất mạng hoặc repo đang riêng tư
        }
    }

    private fun download() {
        if (!packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        busy = true; update.isEnabled = false; update.text = "Đang tải…"
        val dm = getSystemService(DownloadManager::class.java)
        val id = dm.enqueue(DownloadManager.Request(Uri.parse(apk))
            .setMimeType("application/vnd.android.package-archive")
            .setDestinationInExternalFilesDir(this, null, "update-${System.currentTimeMillis()}.apk"))
        thread {
            var status = 0
            while (status != DownloadManager.STATUS_SUCCESSFUL && status != DownloadManager.STATUS_FAILED) {
                Thread.sleep(500)
                status = dm.query(DownloadManager.Query().setFilterById(id)).use {
                    if (it.moveToFirst()) it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    else DownloadManager.STATUS_FAILED
                }
            }
            runOnUiThread {
                busy = false; update.isEnabled = true; update.text = "Cập nhật"
                val uri = dm.getUriForDownloadedFile(id)
                if (status == DownloadManager.STATUS_SUCCESSFUL && uri != null)
                    startActivity(Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                else Toast.makeText(this, "Tải lỗi, thử lại", Toast.LENGTH_LONG).show()
            }
        }
    }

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
        val prefs = getSharedPreferences("s", MODE_PRIVATE)
        CaptureService.apiKey = prefs.getString("key", "")!!
        CaptureService.voiceVolume = prefs.getFloat("voice", 1f)
        check("Chuẩn (AI Gemini, trễ hơn)", CaptureService.useAi) { CaptureService.useAi = it }
        box.addView(EditText(this).apply {
            hint = "Dán khóa Gemini vào đây"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(CaptureService.apiKey)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(t: Editable?) {
                    CaptureService.apiKey = t.toString().trim()
                    prefs.edit().putString("key", CaptureService.apiKey).apply()
                }
            })
        })
        fun slider(label: String, top: Int, now: Int, f: (Int) -> Unit) {
            box.addView(TextView(this).apply { text = label })
            box.addView(SeekBar(this).apply {
                max = top; progress = now
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) f(p) }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        val audio = getSystemService(AudioManager::class.java)
        slider("Âm lượng hệ thống (media)", audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            audio.getStreamVolume(AudioManager.STREAM_MUSIC)) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        slider("Âm lượng giọng dịch", 100, (CaptureService.voiceVolume * 100).toInt()) {
            CaptureService.voiceVolume = it / 100f
            prefs.edit().putFloat("voice", it / 100f).apply()
        }
        button("Bắt đầu") { start() }
        button("Dừng") { stopService(Intent(this, CaptureService::class.java)) }
        update = Button(this).apply { visibility = View.GONE; setOnClickListener { download() } }
        box.addView(update)
        setContentView(ScrollView(this).apply { addView(box) })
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
