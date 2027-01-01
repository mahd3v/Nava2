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

/** A home shelf: a titled row of playlist cards (or songs, when present). */
data class Shelf(val title: String, val cards: List<Card>)

/** A tappable home card. [browseId] opens a playlist; [song] plays directly. */
data class Card(
    val title: String,
    val subtitle: String,
    val thumb: String,
    val browseId: String = "",
    val song: Song? = null
)

/**
 * Clean-room InnerTube client written for Nava 2.
 *
 * Region note (verified live 2027-01-01): with gl="IR" the WEB_REMIX search
 * endpoint answers HTTP 400 INVALID_ARGUMENT, so nothing ever loaded. With
 * hl="fa" + gl="US" search and the FEmusic_home browse both answer 200.
 * Every client identity below therefore uses gl="US" while keeping the
 * Persian UI language. The visitorData handed back in responseContext is
 * captured and sent on later requests, like the real web client does.
 */
object InnerTube {

    @Volatile
    private var visitorData: String = ""

    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    // InnerTube "filter: songs" search params.
    private const val SONGS_PARAMS = "EgWKAQIIAWoMEAMQBBAJEA4QChAF"

    private fun post(url: String, body: JSONObject, ua: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", ua)
        conn.setRequestProperty("Origin", "https://music.youtube.com")
        conn.setRequestProperty("Referer", "https://music.youtube.com/")
        conn.setRequestProperty("Accept-Language", "fa-IR,fa;q=0.9,en;q=0.8")
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = if (stream != null) {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } else ""
        if (code !in 200..299) throw Exception("HTTP $code")
        val json = JSONObject(text)
        val vd = json.optJSONObject("responseContext")?.optString("visitorData") ?: ""
        if (vd.isNotBlank()) visitorData = vd
        return json
    }

    private fun context(name: String, version: String, extra: Map<String, Any> = emptyMap()): JSONObject {
        val client = JSONObject()
            .put("clientName", name)
            .put("clientVersion", version)
            .put("hl", "fa")
            .put("gl", "US")
        if (visitorData.isNotBlank()) client.put("visitorData", visitorData)
        for ((k, v) in extra) client.put(k, v)
        return JSONObject().put("client", client)
    }

    private fun webBody(): JSONObject =
        JSONObject().put("context", context("WEB_REMIX", "1.20241202.01.00"))

    // ---------- Search ----------

    fun search(query: String): List<Song> {
        val body = webBody()
            .put("query", query)
            .put("params", SONGS_PARAMS)
        val resp = post(
            "https://music.youtube.com/youtubei/v1/search?prettyPrint=false", body, WEB_UA
        )
        val out = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        collectItems(resp, out, seen)
        if (out.isEmpty()) {
            // Filtered search found nothing; retry once without the filter.
            val plain = webBody().put("query", query)
            val resp2 = post(
                "https://music.youtube.com/youtubei/v1/search?prettyPrint=false", plain, WEB_UA
            )
            collectItems(resp2, out, seen)
        }
        return out
    }

    // ---------- Home / browse ----------

    /** Trending shelves from the YouTube Music home feed. */
    fun home(): List<Shelf> {
        val body = webBody().put("browseId", "FEmusic_home")
        val resp = post(
            "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false", body, WEB_UA
        )
        val shelves = mutableListOf<Shelf>()
        collectShelves(resp, shelves)
        return shelves
    }

    private fun collectShelves(node: Any?, out: MutableList<Shelf>) {
        when (node) {
            is JSONObject -> {
                val shelf = node.optJSONObject("musicCarouselShelfRenderer")
                if (shelf != null) parseShelf(shelf)?.let { out.add(it) }
                val keys = node.keys()
                while (keys.hasNext()) collectShelves(node.opt(keys.next()), out)
            }
            is JSONArray -> for (i in 0 until node.length()) collectShelves(node.opt(i), out)
        }
    }

    private fun parseShelf(shelf: JSONObject): Shelf? {
        val header = shelf.optJSONObject("header")
            ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
        val title = runsText(header?.optJSONObject("title")).trim()
        val contents = shelf.optJSONArray("contents") ?: return null
        val cards = mutableListOf<Card>()
        for (i in 0 until contents.length()) {
            val item = contents.optJSONObject(i)
                ?.optJSONObject("musicTwoRowItemRenderer") ?: continue
            parseCard(item)?.let { cards.add(it) }
        }
        if (cards.isEmpty()) return null
        return Shelf(if (title.isEmpty()) "پیشنهادها" else title, cards)
    }

    private fun parseCard(item: JSONObject): Card? {
        val title = runsText(item.optJSONObject("title")).trim()
        if (title.isEmpty()) return null
        val subtitle = runsText(item.optJSONObject("subtitle")).trim()
        var thumb = bestThumb(
            item.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        )
        val nav = item.optJSONObject("navigationEndpoint")
        val browseId = nav?.optJSONObject("browseEndpoint")?.optString("browseId") ?: ""
        val videoId = nav?.optJSONObject("watchEndpoint")?.optString("videoId") ?: ""
        if (thumb.isEmpty() && videoId.isNotEmpty()) {
            thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        }
        return when {
            browseId.isNotEmpty() -> Card(title, subtitle, thumb, browseId = browseId)
            videoId.isNotEmpty() -> Card(
                title, subtitle, thumb,
                song = Song(videoId, title, subtitle, "", thumb)
            )
            else -> null
        }
    }

    /** Songs inside a playlist browseId (e.g. "VLRDCLAK5uy_…"). */
    fun playlist(browseId: String): List<Song> {
        val body = webBody().put("browseId", browseId)
        val resp = post(
            "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false", body, WEB_UA
        )
        val out = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        collectItems(resp, out, seen)
        return out
    }

    // ---------- Item parsing (search + playlist share the renderer) ----------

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

    private fun runsText(textObj: JSONObject?): String {
        val runs = textObj?.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text") ?: "")
        return sb.toString()
    }

    private fun columnText(col: JSONObject?): String {
        val renderer = col?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?: col?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
        return runsText(renderer?.optJSONObject("text"))
    }

    private fun bestThumb(thumbs: JSONArray?): String {
        if (thumbs == null || thumbs.length() == 0) return ""
        val url = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url") ?: ""
        return url.replace(Regex("=w\\d+-h\\d+"), "=w400-h400")
    }

    private fun parseItem(item: JSONObject): Song? {
        val videoId = item.optJSONObject("playlistItemData")?.optString("videoId")
            ?.takeIf { it.isNotEmpty() }
            ?: Regex(""""videoId"\s*:\s*"([\w-]{11})"""")
                .find(item.toString())?.groupValues?.get(1)
            ?: return null
        val cols = item.optJSONArray("flexColumns") ?: return null
        val title = columnText(cols.optJSONObject(0)).trim()
        if (title.isEmpty()) return null

        // Search (songs filter): col2 = "Artist • Album • 4:56"
        // Search (unfiltered):   col2 = "Song • Artist • Album • 4:56"
        // Playlist:              col2 = "Artist", col3 = "Album",
        //                        duration in fixedColumns.
        var artist = ""
        var duration = ""
        val second = columnText(cols.optJSONObject(1)).trim()
        val parts = second.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        for (p in parts) {
            when {
                p.matches(Regex("""\d+:\d{2}(:\d{2})?""")) -> duration = p
                p.equals("Song", true) || p.equals("Video", true) ||
                    p == "آهنگ" || p == "ویدیو" -> Unit
                artist.isEmpty() -> artist = p
            }
        }
        if (duration.isEmpty()) {
            val fixed = item.optJSONArray("fixedColumns")
            if (fixed != null) {
                for (i in 0 until fixed.length()) {
                    val t = columnText(fixed.optJSONObject(i)).trim()
                    if (t.matches(Regex("""\d+:\d{2}(:\d{2})?"""))) { duration = t; break }
                }
            }
        }
        var thumb = bestThumb(
            item.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        )
        if (thumb.isEmpty()) thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return Song(videoId, title, artist, duration, thumb)
    }

    // ---------- Playback ----------

    private data class ClientTry(
        val name: String, val version: String, val ua: String, val extra: Map<String, Any>
    )

    private val clients = listOf(
        ClientTry(
            "ANDROID_VR", "1.60.19",
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            mapOf(
                "deviceMake" to "Oculus", "deviceModel" to "Quest 3",
                "osName" to "Android", "osVersion" to "12L", "androidSdkVersion" to 32
            )
        ),
        ClientTry(
            "ANDROID_MUSIC", "7.27.52",
            "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 13) gzip",
            mapOf("osName" to "Android", "osVersion" to "13", "androidSdkVersion" to 33)
        ),
        ClientTry(
            "IOS", "19.45.4",
            "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)",
            mapOf(
                "deviceMake" to "Apple", "deviceModel" to "iPhone16,2",
                "osName" to "iOS", "osVersion" to "17.5.1.21F90"
            )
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

    // ---------- Lyrics ----------

    fun lyrics(title: String, artist: String): String {
        val t = URLEncoder.encode(title, "UTF-8")
        val a = URLEncoder.encode(artist, "UTF-8")
        val conn = URL("https://lrclib.net/api/get?track_name=$t&artist_name=$a")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", "Nava2/1.0.0-beta.2")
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
