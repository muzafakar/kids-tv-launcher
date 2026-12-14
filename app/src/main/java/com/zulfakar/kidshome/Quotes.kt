package com.zulfakar.kidshome

import android.content.Context
import org.json.JSONArray

data class Quote(val en: String, val id: String)

object Quotes {
    fun load(ctx: Context): List<Quote> = runCatching {
        val text = ctx.resources.openRawResource(R.raw.quotes).bufferedReader().use { it.readText() }
        val arr = JSONArray(text)
        List(arr.length()) { i -> arr.getJSONObject(i).let { Quote(it.getString("en"), it.getString("id")) } }
    }.getOrDefault(listOf(Quote("You can do it!", "Kamu pasti bisa!")))
}
