package com.nava.music2.beta

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local library: liked songs, history and downloads, kept in SharedPreferences. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("nava2", Context.MODE_PRIVATE)

    private fun readList(key: String): MutableList<Song> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<Song>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(Song.fromJson(it)) }
        return out
    }

    private fun writeList(key: String, list: List<Song>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    fun liked(): MutableList<Song> = readList("liked")
    fun history(): MutableList<Song> = readList("history")
    fun downloads(): MutableList<Song> = readList("downloads")

    fun isLiked(id: String) = liked().any { it.id == id }

    fun toggleLike(song: Song): Boolean {
        val list = liked()
        val existing = list.firstOrNull { it.id == song.id }
        return if (existing != null) {
            list.remove(existing); writeList("liked", list); false
        } else {
            list.add(0, song); writeList("liked", list); true
        }
    }

    fun clearHistory() {
        prefs.edit().remove("history").apply()
    }

    fun addHistory(song: Song) {
        val list = history()
        list.removeAll { it.id == song.id }
        list.add(0, song)
        writeList("history", list.take(100))
    }

    fun addDownload(song: Song) {
        val list = downloads()
        list.removeAll { it.id == song.id }
        list.add(0, song)
        writeList("downloads", list)
    }

    fun removeDownload(id: String) {
        writeList("downloads", downloads().filter { it.id != id })
    }

    fun downloadedSong(id: String): Song? = downloads().firstOrNull { it.id == id }
}
