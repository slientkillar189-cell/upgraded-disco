package com.deshpath.tv

import android.content.Context
import android.graphics.*
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** অ্যাপের নিজের গ্রাফিক্স: ব্রেকিং, টিকার, নাম, ব্যানার, লোগো, ঘড়ি, LIVE। ১২৮০×৭২০ মাপে আঁকা। */
class Overlay(private val context: Context) {
    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val cache = HashMap<String, Bitmap?>()

    var lUntil = 0L
    var scene = false

    private fun image(key: String): Bitmap? {
        val uri = prefs.getString(key, null) ?: return null
        return cache.getOrPut(uri) {
            try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, o) }
                o.inSampleSize = maxOf(1, o.outWidth / 1280)
                o.inJustDecodeBounds = false
                context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, o) }
            } catch (e: Exception) { null }
        }
    }

    private fun bar(c: Canvas, text: String, x: Float, y: Float, width: Float, height: Float, back: Int, fore: Int) {
        paint.color = back
        c.drawRect(x, y, x + width, y + height, paint)
        paint.color = fore
        paint.textSize = height * 0.6f
        c.save()
        c.clipRect(x, y, x + width, y + height)
        c.drawText(text, x + 16, y + height * 0.72f, paint)
        c.restore()
    }

    fun draw(c: Canvas, width: Int, live: Boolean) {
        c.save()
        c.scale(width / 1280f, width / 1280f)
        if (scene) image("scene")?.let { c.drawBitmap(it, null, RectF(0f, 0f, 1280f, 720f), null) }
        var bottom = 720f
        image("banner")?.let { bottom = 640f; c.drawBitmap(it, null, RectF(0f, bottom, 1280f, 720f), null) }
        val ticker = prefs.getString("ticker", "")!!
        if (ticker.isNotEmpty()) {
            bottom -= 48
            paint.color = Color.rgb(10, 35, 100)
            c.drawRect(0f, bottom, 1280f, bottom + 48, paint)
            paint.color = Color.WHITE
            paint.textSize = 29f
            val length = 1280 + paint.measureText(ticker)
            c.drawText(ticker, 1280 - (System.currentTimeMillis() % 10_000_000L) * 0.12f % length, bottom + 35, paint)
        }
        val breaking = prefs.getString("breaking", "")!!
        if (breaking.isNotEmpty()) {
            bottom -= 60
            bar(c, "ব্রেকিং", 0f, bottom, 170f, 60f, Color.WHITE, Color.RED)
            bar(c, breaking, 170f, bottom, 1110f, 60f, Color.RED, Color.WHITE)
        }
        val name = prefs.getString("name", "")!!
        if (name.isNotEmpty()) bar(c, name, 40f, bottom - 66, 560f, 54f, Color.WHITE, Color.rgb(10, 35, 100))
        image("logo")?.let { c.drawBitmap(it, null, RectF(30f, 24f, 30f + 80f * it.width / it.height, 104f), null) }
        if (prefs.getBoolean("clock", false)) {
            bar(c, SimpleDateFormat("hh:mm a", Locale.US).format(Date()), 1090f, 24f, 160f, 44f, Color.argb(180, 0, 0, 0), Color.WHITE)
            if (live) bar(c, "LIVE", 990f, 24f, 92f, 44f, Color.RED, Color.WHITE)
        }
        if (System.currentTimeMillis() < lUntil) image("lshape")?.let { c.drawBitmap(it, null, RectF(0f, 0f, 1280f, 720f), null) }
        c.restore()
    }
}
