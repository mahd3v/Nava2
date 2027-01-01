package com.nava.music2.beta

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** In-app update check against GitHub releases of mahd3v/Nava2. */
object Updater {
    const val CURRENT_VERSION = "1.0.0-beta.1"
    private const val LATEST_API =
        "https://api.github.com/repos/mahd3v/Nava2/releases/latest"

    data class Release(val version: String, val apkUrl: String)

    fun checkLatest(): Release? {
        val conn = URL(LATEST_API).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", "Nava2")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode != 200) throw Exception("بررسی بروزرسانی ممکن نشد (${conn.responseCode})")
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val o = JSONObject(text)
        val tag = o.optString("tag_name").removePrefix("v")
        val assets = o.optJSONArray("assets")
        var apk = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (a.optString("name").endsWith(".apk")) {
                    apk = a.optString("browser_download_url")
                    break
                }
            }
        }
        if (tag.isEmpty() || apk.isEmpty()) return null
        return Release(tag, apk)
    }

    fun isNewer(remote: String): Boolean {
        fun parts(v: String) = v.split("-", ".").map { it.toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(CURRENT_VERSION)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun downloadAndInstall(context: Context, url: String, onProgress: (Int) -> Unit) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            throw Exception("اول اجازه نصب از نوا ۲ را بده، بعد دوباره بزن")
        }
        val dir = File(context.getExternalFilesDir(null), "update").apply { mkdirs() }
        val file = File(dir, "Nava2-update.apk")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.setRequestProperty("User-Agent", "Nava2")
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            file.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    done += n
                    if (total > 0) onProgress((done * 100 / total).toInt())
                }
            }
        }
        val uri = Uri.parse("content://" + context.packageName + ".files/update.apk")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
