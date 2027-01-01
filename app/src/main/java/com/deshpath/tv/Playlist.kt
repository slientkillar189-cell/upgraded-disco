package com.deshpath.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** মাসের অনুষ্ঠানসূচি: তারিখ, সময়, ভিডিও। ফোনেই জমা থাকে। */
data class Item(val date: String, val time: String, val uri: String, val name: String)

class Playlist(context: Context) {
    private val prefs = context.getSharedPreferences("playlist", Context.MODE_PRIVATE)
    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val clock = SimpleDateFormat("HH:mm", Locale.US)

    fun all(): MutableList<Item> {
        val a = JSONArray(prefs.getString("items", "[]"))
        return MutableList(a.length()) { i -> a.getJSONObject(i).let { Item(it.getString("d"), it.getString("t"), it.getString("u"), it.getString("n")) } }
    }

    fun save(items: List<Item>) {
        val a = JSONArray()
        items.sortedBy { it.date + it.time }.forEach { a.put(JSONObject().put("d", it.date).put("t", it.time).put("u", it.uri).put("n", it.name)) }
        prefs.edit().putString("items", a.toString()).apply()
    }

    fun add(item: Item) = save(all().filterNot { it.date == item.date && it.time == item.time } + item)

    /** এখন যেটি চলার কথা: সূচির শেষ যে সময় পার হয়েছে। */
    fun current(): Item? {
        val now = Calendar.getInstance().time
        val stamp = day.format(now) + clock.format(now)
        return all().lastOrNull { it.date + it.time <= stamp }
    }

    /** যে তারিখ থেকে শুরু, তার ৭ দিনের সূচি পরের সপ্তাহগুলোতে বসিয়ে ৩১ দিন ভরে। ফাঁকা দিনেই শুধু বসে। */
    fun fillMonth(start: String): Int {
        val items = all()
        val first = Calendar.getInstance().apply { time = day.parse(start)!! }
        fun shift(n: Int) = day.format((first.clone() as Calendar).apply { add(Calendar.DATE, n) }.time)
        var added = 0
        for (n in 7 until 31) {
            val target = shift(n)
            if (items.any { it.date == target }) continue
            val copies = items.filter { it.date == shift(n % 7) }.map { it.copy(date = target) }
            items.addAll(copies)
            added += copies.size
        }
        save(items)
        return added
    }
}
