package com.nava.music2.beta

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val duration: String = "",
    val thumb: String = "",
    var localPath: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("artist", artist)
        .put("duration", duration).put("thumb", thumb).put("local", localPath)

    companion object {
        fun fromJson(o: JSONObject) = Song(
            o.optString("id"), o.optString("title"), o.optString("artist"),
            o.optString("duration"), o.optString("thumb"), o.optString("local")
        )
    }
}

/**
 * Clean-room InnerTube client written for Nava 2.
 * Search uses the YouTube Music web client; stream extraction tries several
 * official client identities in order until one returns a playable audio URL.
 */
object InnerTube {

    private fun post(url: String, body: JSONObject, ua: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", ua)
        conn.setRequestProperty("Origin", "https://music.youtube.com")
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
        return JSONObject(text)
    }

    private fun context(name: String, version: String, extra: Map<String, Any> = emptyMap()): JSONObject {
        val client = JSONObject()
            .put("clientName", name)
            .put("clientVersion", version)
            .put("hl", "fa")
            .put("gl", "IR")
        for ((k, v) in extra) client.put(k, v)
        return JSONObject().put("client", client)
    }

    fun search(query: String): List<Song> {
        val body = JSONObject()
            .put("context", context("WEB_REMIX", "1.20241202.01.00"))
            .put("query", query)
        val resp = post(
            "https://music.youtube.com/youtubei/v1/search?prettyPrint=false", body,
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        )
        val out = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        collectItems(resp, out, seen)
        return out
    }

    private fun collectItems(node: Any?, out: MutableList<Song>, seen: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                val item = node.optJSONObject("musicResponsiveListItemRenderer")
                if (item != null) parseItem(item)?.let {
                    if (seen.add(it.id)) out.add(it)
                }
                val keys = node.keys()
                while (keys.hasNext()) collectItems(node.opt(keys.next()), out, seen)
            }
            is JSONArray -> for (i in 0 until node.length()) collectItems(node.opt(i), out, seen)
        }
    }

    private fun runsText(col: JSONObject?): String {
        val runs = col?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text") ?: "")
        return sb.toString()
    }

    private fun parseItem(item: JSONObject): Song? {
        val raw = item.toString()
        val videoId = Regex(""""videoId"\s*:\s*"([\w-]{11})"""").find(raw)?.groupValues?.get(1)
            ?: return null
        val cols = item.optJSONArray("flexColumns") ?: return null
        val title = runsText(cols.optJSONObject(0)).trim()
        if (title.isEmpty()) return null
        val second = runsText(cols.optJSONObject(1)).trim()
        // second column looks like: "Song • Artist • Album • 3:07" or "Song • 3:07"
        val parts = second.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        var artist = ""
        var duration = ""
        for (p in parts) {
            when {
                p.matches(Regex("""\d+:\d{2}(:\d{2})?""")) -> duration = p
                p.equals("Song", true) || p.equals("Video", true) || p == "آهنگ" || p == "ویدیو" -> Unit
                artist.isEmpty() -> artist = p
            }
        }
        var thumb = ""
        val thumbs = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        if (thumbs != null && thumbs.length() > 0) {
            thumb = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url") ?: ""
            thumb = thumb.replace(Regex("=w\\d+-h\\d+"), "=w400-h400")
        }
        if (thumb.isEmpty()) thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return Song(videoId, title, artist, duration, thumb)
    }

    private data class ClientTry(val name: String, val version: String, val ua: String, val extra: Map<String, Any>)

    private val clients = listOf(
        ClientTry(
            "ANDROID_VR", "1.60.19",
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "osName" to "Android", "osVersion" to "12L", "androidSdkVersion" to 32)
        ),
        ClientTry(
            "ANDROID_MUSIC", "7.27.52",
            "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 13) gzip",
            mapOf("osName" to "Android", "osVersion" to "13", "androidSdkVersion" to 33)
        ),
        ClientTry(
            "IOS", "19.45.4",
            "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)",
            mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iOS", "osVersion" to "17.5.1.21F90")
        ),
        ClientTry(
            "TVHTML5", "7.20241201.18.00",
            "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/538.1",
            emptyMap()
        )
    )

    /** Returns a direct audio stream URL, preferring ~256k opus/m4a. */
    fun audioStreamUrl(videoId: String): String {
        var lastError = "پخش ممکن نشد"
        for (c in clients) {
            try {
                val body = JSONObject()
                    .put("context", context(c.name, c.version, c.extra))
                    .put("videoId", videoId)
                    .put(
                        "playbackContext", JSONObject().put(
                            "contentPlaybackContext",
                            JSONObject().put("html5Preference", "HTML5_PREF_WANTS")
                        )
                    )
                val resp = post(
                    "https://music.youtube.com/youtubei/v1/player?prettyPrint=false", body, c.ua
                )
                val status = resp.optJSONObject("playabilityStatus")?.optString("status") ?: ""
                if (status != "OK") {
                    lastError = resp.optJSONObject("playabilityStatus")?.optString("reason")
                        ?.takeIf { it.isNotBlank() } ?: status
                    continue
                }
                val formats = resp.optJSONObject("streamingData")
                    ?.optJSONArray("adaptiveFormats") ?: continue
                var best: JSONObject? = null
                var bestScore = -1
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val mime = f.optString("mimeType")
                    if (!mime.startsWith("audio/")) continue
                    if (!f.has("url")) continue
                    val bitrate = f.optInt("bitrate")
                    // prefer opus around 160-256k, then m4a
                    var score = bitrate / 1000
                    if (mime.contains("opus")) score += 40
                    if (bitrate > 320000) score -= 100
                    if (score > bestScore) { bestScore = score; best = f }
                }
                val url = best?.optString("url") ?: ""
                if (url.isNotEmpty()) return url
                lastError = "لینک صدا پیدا نشد"
            } catch (e: Exception) {
                lastError = e.message ?: lastError
            }
        }
        throw Exception(lastError)
    }

    fun lyrics(title: String, artist: String): String {
        val t = URLEncoder.encode(title, "UTF-8")
        val a = URLEncoder.encode(artist, "UTF-8")
        val conn = URL("https://lrclib.net/api/get?track_name=$t&artist_name=$a")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", "Nava2/1.0.0-beta.1")
        if (conn.responseCode != 200) throw Exception("متن آهنگ پیدا نشد")
        val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
            .use { it.readText() }
        val o = JSONObject(text)
        val synced = o.optString("syncedLyrics")
        val plain = o.optString("plainLyrics")
        val raw = if (synced.isNotBlank()) synced else plain
        if (raw.isBlank()) throw Exception("متن آهنگ پیدا نشد")
        return raw.lines().joinToString("\n") {
            it.replace(Regex("""\[\d{2}:\d{2}\.\d{2,3}]"""), "").trim()
        }.trim()
    }
}
