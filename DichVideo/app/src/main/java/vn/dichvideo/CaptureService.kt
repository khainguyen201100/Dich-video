package vn.dichvideo

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.*
import android.widget.TextView
import com.google.mlkit.nl.translate.*
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.util.Locale
import kotlin.concurrent.thread

class CaptureService : Service() {
    companion object {
        @Volatile var showSub = true
        @Volatile var speak = true
        @Volatile var japanese = false
    }

    private val ui = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var overlay: TextView? = null
    private var tts: TextToSpeech? = null
    @Volatile private var running = false
    private var started = false
    private var pending = 0
    private var lastId = 0
    private lateinit var translator: Translator
    private var ja = false
    @Volatile private var seq = 0
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs).build()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (started || intent == null) return START_NOT_STICKY
        started = true
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("c", "Dịch video", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "c").setContentTitle("Đang dịch video")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>("data")!!
        projection = getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(intent.getIntExtra("code", 0), data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, ui)

        ja = japanese
        translator = Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(if (ja) TranslateLanguage.JAPANESE else TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.VIETNAMESE).build())
        addOverlay()
        setupTts()
        show("Đang tải gói dịch…")
        translator.downloadModelIfNeeded()
            .addOnSuccessListener {
                StorageService.unpack(this, if (ja) "model-ja" else "model-en", if (ja) "model-ja" else "model",
                    { model: Model -> listen(model) },
                    { e -> show("Lỗi mô hình: ${e.message}") })
            }
            .addOnFailureListener { show("Lỗi tải gói dịch: ${it.message}") }
        return START_NOT_STICKY
    }

    private fun listen(model: Model) {
        val p = projection ?: return
        val config = AudioPlaybackCaptureConfiguration.Builder(p)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
        val format = AudioFormat.Builder().setSampleRate(16000)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val record = try {
            AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(32000)
                .setAudioPlaybackCaptureConfig(config).build()
        } catch (e: SecurityException) { show("Chưa cấp quyền ghi âm"); return }
        running = true
        show("Đang nghe…")
        thread {
            val rec = Recognizer(model, 16000f)
            val buf = ShortArray(1600) // 0,1 giây
            val chunk = if (ja) 8 else 6
            var done = 0 // số từ đã đọc của câu đang nói
            var last = ""
            var lastTime = 0L
            record.startRecording()
            while (running) {
                val n = record.read(buf, 0, buf.size)
                if (n <= 0) continue
                if (rec.acceptWaveForm(buf, n)) {
                    val w = words(rec.result, "text")
                    if (w.size > done) {
                        seq++
                        val rest = join(w.drop(done))
                        translate(rest, true, seq)
                    }
                    done = 0; last = ""
                } else {
                    val w = words(rec.partialResult, "partial")
                    val stable = w.size - 2 // hai từ cuối còn hay đổi
                    if (stable - done >= chunk) {
                        seq++
                        translate(join(w.subList(done, stable)), true, seq)
                        done = stable
                    }
                    val now = SystemClock.elapsedRealtime()
                    val tail = join(w.takeLast(14))
                    if (tail.isNotBlank() && tail != last && now - lastTime > 500) {
                        last = tail; lastTime = now
                        translate(tail, false, ++seq)
                    }
                }
            }
            record.stop(); record.release(); rec.close(); model.close()
        }
    }

    private fun words(json: String, key: String) =
        JSONObject(json).optString(key).split(" ").filter { it.isNotBlank() }

    private fun join(w: List<String>) = w.joinToString(if (ja) "" else " ")

    private fun translate(text: String, say: Boolean, id: Int) {
        translator.translate(text).addOnSuccessListener { vi ->
            if (!running) return@addOnSuccessListener
            if (id == seq) show(vi)
            if (say && speak) {
                // Bị dồn quá 2 cụm thì bỏ cụm cũ để theo kịp video
                val mode = if (pending >= 2) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                if (mode == TextToSpeech.QUEUE_FLUSH) pending = 0
                pending++
                getSystemService(AudioManager::class.java).requestAudioFocus(focus)
                tts?.speak(vi, mode, null, "${++lastId}")
            }
        }
    }

    private fun setupTts() {
        tts = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) { toast("Không mở được công cụ giọng đọc"); return@TextToSpeech }
            val lang = tts?.setLanguage(Locale("vi", "VN")) ?: -2
            if (lang < 0) toast("Máy chưa có giọng tiếng Việt, hãy tải trong Cài đặt")
            tts?.setSpeechRate(1.5f)
            tts?.setAudioAttributes(attrs)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { done() }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { toast("Lỗi khi đọc giọng Việt"); done() }
            })
        }
    }

    private fun toast(s: String) {
        ui.post { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show() }
    }

    private fun done() {
        ui.post {
            if (pending > 0) pending--
            if (pending == 0) getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus)
        }
    }

    private fun addOverlay() {
        val view = TextView(this).apply {
            setTextColor(Color.WHITE); setBackgroundColor(0xAA000000.toInt())
            textSize = 18f; setPadding(24, 12, 24, 12); gravity = Gravity.CENTER
        }
        val lp = WindowManager.LayoutParams(-1, -2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.BOTTOM; lp.y = 120
        val wm = getSystemService(WindowManager::class.java)
        var lastY = 0f
        view.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_MOVE) { lp.y += (lastY - e.rawY).toInt(); wm.updateViewLayout(view, lp) }
            lastY = e.rawY
            true
        }
        wm.addView(view, lp)
        overlay = view
    }

    private fun show(s: String) {
        ui.post {
            overlay?.text = s
            overlay?.visibility = if (showSub) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroy() {
        running = false
        projection?.stop()
        tts?.shutdown()
        if (::translator.isInitialized) translator.close()
        overlay?.let { getSystemService(WindowManager::class.java).removeView(it) }
        overlay = null
        super.onDestroy()
    }
}
