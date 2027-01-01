package com.deshpath.tv

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.provider.OpenableColumns
import com.pedro.encoder.input.sources.audio.AudioFileSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.input.sources.video.VideoFileSource
import com.pedro.library.rtmp.RtmpStream
import java.util.Calendar
import com.pedro.library.view.OpenGlView

class MainActivity : Activity(), ConnectChecker, SurfaceHolder.Callback {
    private var w = 1280
    private var h = 720
    private var muted = false
    private var adRunning = false
    private var music = false
    private var lastAd = System.currentTimeMillis()
    private val overlay by lazy { Overlay(this) }
    private lateinit var view: OpenGlView
    private lateinit var camera: RtmpStream
    private val playlist by lazy { Playlist(this) }
    private var auto = false          // প্লেলিস্ট চলছে কিনা
    private var playing = ""
    private var pickedDate = ""
    private var pickedTime = ""
    private lateinit var graphics: WebView   // সাইটের overlay.php
    private lateinit var remote: WebView     // সাইটের রিমোট (ব্রেকিং পাঠাতে)
    private lateinit var status: TextView
    private lateinit var liveButton: Button
    private val filter = ImageObjectFilterRender()
    private val handler = Handler(Looper.getMainLooper())
    private var showGraphics = true
    private val prefs by lazy { getSharedPreferences("tv", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (need.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) requestPermissions(need, 1) else build()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, results: IntArray) {
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) build() else finish()
    }

    /** অ্যাপ শুধু আপনার সাইটের পাতাই খোলে। */
    @SuppressLint("SetJavaScriptEnabled")
    private fun siteView(path: String) = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        val host = Uri.parse(BuildConfig.SITE).host
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https" || r.url.host != host
        }
        loadUrl(BuildConfig.SITE + path)
    }

    private fun button(text: String, action: () -> Unit) = Button(this).apply { this.text = text; setOnClickListener { action() } }

    private fun build() {
        val root = FrameLayout(this)
        view = OpenGlView(this)
        camera = RtmpStream(this, this)
        val q = prefs.getInt("quality", 0)
        if (q == 1) { w = 1920; h = 1080 }
        camera.prepareVideo(w, h, intArrayOf(2500, 4500, 1200)[q] * 1024)
        camera.prepareAudio(44100, true, 128 * 1024)
        view.holder.addCallback(this)

        graphics = siteView("/tv/overlay.php").apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            alpha = 0.01f   // পর্দায় দেখা যায় না, ছবিটা ভিডিওর ওপর বসে
        }
        root.addView(graphics, FrameLayout.LayoutParams(w, h))
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        status = TextView(this).apply { setTextColor(Color.WHITE); setBackgroundColor(0x99000000.toInt()); setPadding(20, 10, 20, 10); text = "প্রস্তুত" }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))

        remote = siteView("/tv/cam.php").apply { visibility = View.GONE }
        root.addView(remote, FrameLayout.LayoutParams(-1, -1))

        val bar = LinearLayout(this)
        liveButton = button("🔴 লাইভ শুরু") { toggleLive() }
        bar.addView(liveButton)
        bar.addView(button("🔄 ক্যামেরা") { (camera.videoSource as? Camera2Source)?.switchCamera() })
        bar.addView(button("▶ প্লেলিস্ট") { auto = !auto; prefs.edit().putBoolean("auto", auto).apply(); if (auto) { playing = ""; tick() } else useCamera() })
        bar.addView(button("🎤 মাইক") { muted = !muted; (camera.audioSource as? MicrophoneSource)?.let { if (muted) it.mute() else it.unMute() }; status.text = if (muted) "মাইক বন্ধ" else "মাইক চালু" })
        bar.addView(button("🗓️ সূচি") { showPlan() })
        bar.addView(button("📰 গ্রাফিক্স") { showGraphics = !showGraphics })
        bar.addView(button("🎛️ রিমোট") { remote.visibility = if (remote.visibility == View.GONE) View.VISIBLE else View.GONE })
        bar.addView(button("🗞️ টিভি") { tvMenu() })
        bar.addView(button("📢 অ্যাড") { playAd() })
        bar.addView(button("🅻 L অ্যাড") {
            if (prefs.getString("lshape", null) == null) pickFile(7, "image/png")
            else overlay.lUntil = if (System.currentTimeMillis() < overlay.lUntil) 0L else System.currentTimeMillis() + 30000
        })
        bar.addView(button("🖼️ ছবি") {
            if (prefs.getString("scene", null) == null) pickFile(8, "image/*") else overlay.scene = !overlay.scene
        })
        bar.addView(button("⏺ রেকর্ড") { toggleRecord() })
        bar.addView(button("🎵 মিউজিক") { toggleMusic() })
        bar.addView(button("⚙️ সেটিংস") { settingsMenu() })
        val scroll = HorizontalScrollView(this).apply { addView(bar) }
        root.addView(scroll, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        setContentView(root)
        CookieManager.getInstance().setAcceptCookie(true)
        drawGraphics()
        schedule()
        auto = prefs.getBoolean("auto", false)
        if (auto) tick()
        if (prefs.getBoolean("live", false)) startLive()
        askPin()
        syncSite()
    }

    private fun schedule() {
        handler.postDelayed({ val every = prefs.getInt("adEvery", 0)
            if (every > 0 && camera.isStreaming && System.currentTimeMillis() - lastAd >= every * 60000L) playAd()
            if (auto) tick(); health(); schedule() }, 5000)
    }

    /** সূচির সময় হলে ভিডিও বদলায়; নতুন সময় না আসা পর্যন্ত একই ভিডিও ঘুরে চলে। */
    private fun tick() {
        if (adRunning) return
        val item = playlist.current()
        val standby = prefs.getString("standby", null)
        val main = item?.uri?.takeIf { readable(it) }
        val uri = main ?: standby?.takeIf { readable(it) }
        if (uri == null) { status.text = "ভিডিও বা স্ট্যান্ডবাই নেই"; return }
        val key = if (main != null) item!!.date + item.time + uri else "standby$uri"
        if (key == playing) return
        try {
            val u = Uri.parse(uri)
            camera.changeVideoSource(VideoFileSource(applicationContext, u, true) {})
            camera.changeAudioSource(AudioFileSource(applicationContext, u, true) {})
            playing = key
            status.text = "▶ " + (if (main != null) item!!.name else "স্ট্যান্ডবাই") + nextText()
        } catch (e: Exception) {
            status.text = "ভিডিও চালানো গেল না"
            if (main != null && standby != null) try {
                val u = Uri.parse(standby)
                camera.changeVideoSource(VideoFileSource(applicationContext, u, true) {})
                camera.changeAudioSource(AudioFileSource(applicationContext, u, true) {})
                playing = key
            } catch (x: Exception) { status.text = "স্ট্যান্ডবাইও চলল না" }
        }
    }

    private fun nextText(): String {
        val c = Calendar.getInstance()
        val now = today() + "%02d:%02d".format(java.util.Locale.US, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        return playlist.all().firstOrNull { it.date + it.time > now }?.let { " | পরে ${it.time} ${it.name}" } ?: ""
    }

    private fun playAd() {
        if (adRunning) return
        val uri = prefs.getString("ad", null)?.takeIf { readable(it) }
        if (uri == null) { status.text = "অ্যাড ভিডিও বাছাই করুন"; return }
        lastAd = System.currentTimeMillis()
        try {
            val u = Uri.parse(uri)
            adRunning = true
            camera.changeVideoSource(VideoFileSource(applicationContext, u, false) { runOnUiThread { endAd() } })
            camera.changeAudioSource(AudioFileSource(applicationContext, u, false) {})
            status.text = "📢 অ্যাড চলছে"
        } catch (e: Exception) { endAd() }
    }

    private fun endAd() {
        if (!adRunning) return
        adRunning = false
        playing = ""
        useCamera()
        if (auto) tick()
    }

    private fun pickFile(code: Int, type: String) =
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type), code)

    private fun tvMenu() {
        val menu = arrayOf("ব্রেকিং / টিকার / নাম", "ব্যানার ছবি", "লোগো", "অ্যাড ভিডিও", "অ্যাড কত মিনিট পর পর", "ঘড়ি ও LIVE চালু/বন্ধ", "ব্যানার ও লোগো সরান", "L অ্যাডের PNG বদলান", "পুরো পর্দার ছবি বদলান", "মিউজিক ফাইল বদলান")
        AlertDialog.Builder(this).setItems(menu) { _, i ->
            when (i) {
                0 -> editText()
                1 -> pickFile(4, "image/*")
                2 -> pickFile(5, "image/*")
                3 -> pickFile(6, "video/*")
                4 -> AlertDialog.Builder(this).setItems(arrayOf("বন্ধ", "১০ মিনিট", "১৫ মিনিট", "৩০ মিনিট")) { _, n ->
                    prefs.edit().putInt("adEvery", intArrayOf(0, 10, 15, 30)[n]).apply(); lastAd = System.currentTimeMillis() }.show()
                5 -> prefs.edit().putBoolean("clock", !prefs.getBoolean("clock", false)).apply()
                6 -> prefs.edit().remove("banner").remove("logo").apply()
                7 -> pickFile(7, "image/png")
                8 -> pickFile(8, "image/*")
                else -> pickFile(9, "audio/*")
            }
        }.show()
    }

    private fun editText() {
        val keys = arrayOf("breaking", "ticker", "name")
        val hints = arrayOf("ব্রেকিং নিউজ", "টিকার", "নাম ও জায়গা")
        val fields = keys.mapIndexed { i, k -> EditText(this).apply { hint = hints[i]; setText(prefs.getString(k, "")) } }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fields.forEach { addView(it) } }
        AlertDialog.Builder(this).setTitle("খালি রাখলে দেখাবে না").setView(box).setPositiveButton("দেখান") { _, _ ->
            val e = prefs.edit()
            keys.forEachIndexed { i, k -> e.putString(k, fields[i].text.toString().trim()) }
            e.apply()
        }.show()
    }

    private fun readable(uri: String) = try {
        contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false
    } catch (e: Exception) { false }

    /** ব্যাটারি ও গরমের সতর্কতা। */
    private fun health() {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = b.getIntExtra("level", 100) * 100 / b.getIntExtra("scale", 100)
        val temp = b.getIntExtra("temperature", 0) / 10
        if (temp >= 43) status.text = "⚠️ ফোন গরম: $temp°C"
        else if (level <= 20 && b.getIntExtra("plugged", 0) == 0) status.text = "⚠️ চার্জ দিন: $level%"
    }

    private fun settingsMenu() {
        val menu = arrayOf("Stream Key", "স্ট্যান্ডবাই ভিডিও", "কোয়ালিটি", "PIN লক")
        AlertDialog.Builder(this).setItems(menu) { _, i ->
            when (i) {
                0 -> askStream()
                1 -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), 3)
                2 -> if (camera.isStreaming) status.text = "আগে লাইভ বন্ধ করুন" else AlertDialog.Builder(this)
                    .setItems(arrayOf("720p · 2500k", "1080p · 4500k", "720p · 1200k (দুর্বল নেট)")) { _, q -> prefs.edit().putInt("quality", q).commit(); recreate() }.show()
                else -> setPin()
            }
        }.show()
    }

    private fun pinField() = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }

    private fun setPin() {
        val f = pinField()
        AlertDialog.Builder(this).setTitle("নতুন PIN (খালি রাখলে লক বন্ধ)").setView(f)
            .setPositiveButton("সংরক্ষণ") { _, _ -> prefs.edit().putString("pin", f.text.toString()).apply() }.show()
    }

    private fun askPin() {
        val pin = prefs.getString("pin", "")!!
        if (pin.isEmpty()) return
        val f = pinField()
        AlertDialog.Builder(this).setTitle("PIN দিন").setView(f).setCancelable(false)
            .setPositiveButton("খুলুন") { _, _ -> if (f.text.toString() != pin) askPin() }.show()
    }

    private fun useCamera() {
        camera.changeVideoSource(Camera2Source(applicationContext))
        camera.changeAudioSource(MicrophoneSource())
        muted = false
        music = false
        status.text = "লাইভ ক্যামেরা"
    }

    private fun showPlan() {
        val items = playlist.all()
        val names = items.map { "${it.date}  ${it.time}  ${it.name}" }.toTypedArray()
        val d = AlertDialog.Builder(this).setTitle("মাসের সূচি (বদলাতে চাপুন)")
            .setPositiveButton("➕ ভিডিও যোগ") { _, _ -> chooseTime() }
            .setNeutralButton("সপ্তাহ → মাস") { _, _ ->
                val first = playlist.all().firstOrNull { it.date >= today() }?.date
                status.text = if (first == null) "আগে এক সপ্তাহের সূচি দিন" else "যোগ হলো ${playlist.fillMonth(first)}টি"
            }
            .setNegativeButton("বন্ধ", null)
        if (names.isEmpty()) d.setMessage("এখনো কিছু নেই")
        else d.setItems(names) { _, i -> AlertDialog.Builder(this).setMessage(names[i])
            .setNeutralButton("সময় বদলান") { _, _ -> changeTime(items[i]) }
            .setPositiveButton("মুছুন") { _, _ -> playlist.save(items.filterIndexed { n, _ -> n != i }) }.setNegativeButton("না", null).show() }
        d.show()
    }

    private fun changeTime(item: Item) {
        TimePickerDialog(this, { _, hour, minute ->
            val time = "%02d:%02d".format(java.util.Locale.US, hour, minute)
            val rest = playlist.all().filterNot { it.date == item.date && (it.time == item.time || it.time == time) }
            playlist.save(rest + item.copy(time = time))
            showPlan()
        }, item.time.take(2).toInt(), item.time.takeLast(2).toInt(), true).show()
    }

    private fun toggleRecord() {
        if (camera.isRecording) { camera.stopRecord(); status.text = "রেকর্ড সেভ হয়েছে"; return }
        val file = java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES), "tv-${System.currentTimeMillis()}.mp4")
        try {
            camera.startRecord(file.absolutePath) { }
            status.text = "⏺ রেকর্ড: ${file.name}"
        } catch (e: Exception) { status.text = "রেকর্ড হলো না" }
    }

    private fun toggleMusic() {
        if (music) { camera.changeAudioSource(MicrophoneSource()); music = false; muted = false; status.text = "মাইক চালু"; return }
        val uri = prefs.getString("music", null)?.takeIf { readable(it) } ?: return pickFile(9, "audio/*")
        try {
            camera.changeAudioSource(AudioFileSource(applicationContext, Uri.parse(uri), true) {})
            music = true
            status.text = "🎵 মিউজিক চলছে (মাইক বন্ধ)"
        } catch (e: Exception) { status.text = "মিউজিক চলল না" }
    }

    /** প্রতি ১০ সেকেন্ডে সাইটের tv/app.json থেকে লেখা আনে। */
    private fun syncSite() {
        Thread {
            try {
                val c = java.net.URL(BuildConfig.SITE + "/tv/app.json?t=" + System.currentTimeMillis()).openConnection()
                c.connectTimeout = 5000
                c.readTimeout = 5000
                val j = org.json.JSONObject(c.getInputStream().bufferedReader().use { it.readText() })
                if (j.optLong("v") > prefs.getLong("siteVersion", 0)) {
                    val e = prefs.edit().putLong("siteVersion", j.optLong("v"))
                    listOf("breaking", "ticker", "name").forEach { e.putString(it, j.optString(it)) }
                    e.apply()
                    val plan = j.optString("schedule")
                    runOnUiThread { siteSchedule(plan) }
                }
            } catch (e: Exception) { }
        }.start()
        handler.postDelayed({ syncSite() }, 10000)
    }

    /** সাইটের সূচি: ভিডিওর নাম ফোনের সূচিতে আগে যোগ করা ফাইলের সাথে মেলায়। */
    private fun siteSchedule(text: String) {
        val line = Regex("""(\d{4}-\d{2}-\d{2})\s+([0-2]\d:[0-5]\d)\s+(.+)""")
        var missed = 0
        text.lines().filter { it.isNotBlank() }.forEach { raw ->
            val m = line.matchEntire(raw.trim())
            val known = m?.let { x -> playlist.all().firstOrNull { it.name == x.groupValues[3] } }
            if (m == null || known == null) missed++
            else playlist.add(Item(m.groupValues[1], m.groupValues[2], known.uri, known.name))
        }
        if (missed > 0) status.text = "সূচির $missed লাইন মেলেনি"
    }

    private fun today(): String = Calendar.getInstance().let { "%04d-%02d-%02d".format(java.util.Locale.US, it.get(1), it.get(2) + 1, it.get(5)) }

    private fun chooseTime() {
        val c = Calendar.getInstance()
        DatePickerDialog(this, { _, y, m, day ->
            pickedDate = "%04d-%02d-%02d".format(java.util.Locale.US, y, m + 1, day)
            TimePickerDialog(this, { _, hour, minute ->
                pickedTime = "%02d:%02d".format(java.util.Locale.US, hour, minute)
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
                startActivityForResult(pick, 2)
            }, c.get(Calendar.HOUR_OF_DAY), 0, true).show()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (code in 4..9 && result == RESULT_OK && uri != null) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs.edit().putString(arrayOf("banner", "logo", "ad", "lshape", "scene", "music")[code - 4], uri.toString()).apply()
            return
        }
        if (code == 3 && result == RESULT_OK && uri != null) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs.edit().putString("standby", uri.toString()).apply()
            playing = ""
            return
        }
        if (code != 2 || result != RESULT_OK || uri == null) return
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        var name = "ভিডিও"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) }
        playlist.add(Item(pickedDate, pickedTime, uri.toString(), name))
        showPlan()
    }

    /** প্রতি আধা সেকেন্ডে সাইটের গ্রাফিক্স ভিডিওতে বসায়। */
    private fun drawGraphics() {
        handler.postDelayed({
            if ((camera.isOnPreview || camera.isStreaming) && graphics.width > 0) {
                val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                if (showGraphics) {
                    val canvas = Canvas(image)
                    canvas.scale(w.toFloat() / graphics.width, h.toFloat() / graphics.height)
                    graphics.draw(canvas)
                    overlay.draw(Canvas(image), w, camera.isStreaming)
                }
                filter.setImage(image)
                filter.setScale(100f, 100f)
                filter.setPosition(0f, 0f)
            }
            drawGraphics()
        }, 100)
    }

    private fun askStream() {
        fun field(hint: String, value: String, type: Int) = EditText(this).apply { this.hint = hint; setText(value); inputType = type }
        val server = field("Server URL", prefs.getString("server", "rtmp://a.rtmp.youtube.com/live2")!!, InputType.TYPE_TEXT_VARIATION_URI)
        val key = field("Stream Key", prefs.getString("key", "")!!, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(server); addView(key) }
        AlertDialog.Builder(this).setTitle("YouTube বা Facebook").setView(box).setPositiveButton("সংরক্ষণ") { _, _ ->
            prefs.edit().putString("server", server.text.toString().trim()).putString("key", key.text.toString().trim()).apply()
        }.show()
    }

    private fun toggleLive() {
        if (camera.isStreaming) {
            prefs.edit().putBoolean("live", false).apply()
            stopLive("বন্ধ")
        } else startLive()
    }

    private fun startLive() {
        val key = prefs.getString("key", "")!!
        if (key.isEmpty()) return askStream()
        val service = Intent(this, LiveService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        camera.getStreamClient().setReTries(1000)
        camera.startStream(prefs.getString("server", "rtmp://a.rtmp.youtube.com/live2")!!.trimEnd('/') + "/" + key)
        prefs.edit().putBoolean("live", true).apply()
        liveButton.text = "⏹ লাইভ বন্ধ"
    }

    private fun stopLive(message: String) {
        camera.stopStream()
        stopService(Intent(this, LiveService::class.java))
        liveButton.text = "🔴 লাইভ শুরু"
        status.text = message
    }

    private fun say(text: String) = runOnUiThread { status.text = text }
    override fun onConnectionStarted(url: String) { say("সংযোগ হচ্ছে…") }
    override fun onConnectionSuccess() = runOnUiThread { camera.getStreamClient().setReTries(1000); status.text = "● সরাসরি" }
    override fun onConnectionFailed(reason: String) = runOnUiThread {
        if (camera.getStreamClient().reTry(5000, reason)) status.text = "আবার সংযোগ হচ্ছে…"
        else stopLive("ব্যর্থ: $reason")
    }
    override fun onNewBitrate(bitrate: Long) { say("● সরাসরি · ${bitrate / 1000} kbps") }
    override fun onDisconnect() { say("বিচ্ছিন্ন") }
    override fun onAuthError() { say("Stream Key ভুল") }
    override fun onAuthSuccess() {}

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::camera.isInitialized && camera.isStreaming) moveTaskToBack(true) else super.onBackPressed()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!camera.isOnPreview) camera.startPreview(view)
        camera.getGlInterface().setFilter(filter)
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (camera.isOnPreview) camera.stopPreview()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::camera.isInitialized && camera.isStreaming) camera.stopStream()
        stopService(Intent(this, LiveService::class.java))
        super.onDestroy()
    }
}
