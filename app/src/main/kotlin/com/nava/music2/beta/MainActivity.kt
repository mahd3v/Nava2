package com.nava.music2.beta

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Nava 2 — Persian RTL YouTube Music client, written from scratch.
 * Player controls stay LTR like the previous Nava.
 */
class MainActivity : Activity() {

    private lateinit var store: Store
    private lateinit var content: LinearLayout
    private lateinit var playerBar: LinearLayout
    private lateinit var navRow: LinearLayout
    private var section = "home"
    private val handler = Handler(Looper.getMainLooper())
    private var seekBar: SeekBar? = null
    private var timeLabel: TextView? = null
    private var seeking = false

    private val bg = Color.parseColor("#0B0B0D")
    private val card = Color.parseColor("#17171B")
    private val card2 = Color.parseColor("#1F1F24")
    private val silver = Color.parseColor("#E8E8EC")
    private val muted = Color.parseColor("#9A9AA3")
    private val accent = Color.parseColor("#2DD4BF")

    private fun font(bold: Boolean = false): Typeface =
        try {
            Typeface.createFromAsset(assets, if (bold) "fonts/vazirmatn_bold.ttf" else "fonts/vazirmatn.ttf")
        } catch (e: Exception) {
            if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(
        s: String, size: Float = 15f, color: Int = silver, bold: Boolean = false
    ): TextView = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = font(bold)
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun rounded(color: Int, radius: Int = 16): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        window.statusBarColor = bg
        window.navigationBarColor = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        root.addView(header())
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        scroll.addView(content)
        root.addView(scroll)
        playerBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(playerBar)
        navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(card)
            setPadding(dp(8), dp(6), dp(8), dp(10))
        }
        root.addView(navRow)
        setContentView(root)

        PlayerService.listener = { runOnUiThread { renderPlayerBar() } }
        renderNav()
        showHome()
        renderPlayerBar()
        startTicker()
    }

    override fun onDestroy() {
        PlayerService.listener = null
        super.onDestroy()
    }

    private fun header(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(6))
        }
        val titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBox.addView(text("نوا ۲", 26f, silver, true))
        titleBox.addView(text("موسیقی کامل، بدون محدودیت", 13f, muted))
        row.addView(
            titleBox,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val badge = text("نسخه ${Updater.CURRENT_VERSION}", 12f, accent, true).apply {
            background = rounded(card2, 20)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        row.addView(badge)
        return row
    }

    private val navItems = listOf(
        "home" to "خانه",
        "search" to "جست‌وجو",
        "library" to "کتابخانه",
        "downloads" to "دانلودها",
        "settings" to "تنظیمات"
    )

    private fun renderNav() {
        navRow.removeAllViews()
        for ((key, label) in navItems) {
            val item = text(label, 14f, if (section == key) accent else muted, section == key)
                .apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                    if (section == key) background = rounded(card2, 14)
                    setOnClickListener {
                        section = key
                        renderNav()
                        when (key) {
                            "home" -> showHome()
                            "search" -> showSearch()
                            "library" -> showLibrary()
                            "downloads" -> showDownloads()
                            "settings" -> showSettings()
                        }
                    }
                }
            navRow.addView(
                item,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
    }

    private fun clearContent() = content.removeAllViews()

    private fun sectionTitle(s: String) {
        content.addView(text(s, 19f, silver, true).apply {
            setPadding(0, dp(14), 0, dp(8))
        })
    }

    private fun emptyNote(s: String) {
        content.addView(text(s, 14f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(28), dp(16), dp(28))
            background = rounded(card)
        })
    }

    private fun loadingNote(s: String = "در حال بارگذاری…") {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(24))
        }
        row.addView(ProgressBar(this))
        row.addView(text(s, 14f, muted).apply { setPadding(dp(12), 0, 0, 0) })
        content.addView(row)
    }

    // ---------- Home ----------
    private fun showHome() {
        clearContent()
        val history = store.history()
        val liked = store.liked()
        if (history.isNotEmpty() || liked.isNotEmpty()) {
            sectionTitle("میکس روزانه تو")
            val mix = (liked + history).distinctBy { it.id }.shuffled().take(20)
            content.addView(mixCard(mix))
            sectionTitle("اخیراً شنیده‌ای")
            history.take(10).forEachIndexed { i, song ->
                content.addView(songRow(song, history, i))
            }
        } else {
            sectionTitle("شروع کن")
            emptyNote("از بخش جست‌وجو آهنگ پیدا کن؛ میکس روزانه‌ات از سلیقه خودت ساخته می‌شود.")
        }
        sectionTitle("پیشنهاد امروز")
        loadingNote()
        thread {
            try {
                val songs = InnerTube.search("top hits 2026")
                runOnUiThread {
                    if (section != "home") return@runOnUiThread
                    // remove loading row (last view) then add songs
                    content.removeViewAt(content.childCount - 1)
                    songs.take(12).forEachIndexed { i, song ->
                        content.addView(songRow(song, songs, i))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (section != "home") return@runOnUiThread
                    content.removeViewAt(content.childCount - 1)
                    emptyNote("پیشنهادها بارگذاری نشد؛ اینترنت یا VPN را بررسی کن.")
                }
            }
        }
    }

    private fun mixCard(mix: List<Song>): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#123B36"), 20)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        box.addView(text("میکس روزانه", 20f, Color.WHITE, true))
        box.addView(
            text("${mix.size} آهنگ از علاقه‌مندی‌ها و شنیده‌هایت", 13f, Color.parseColor("#BFEDE6"))
        )
        val play = text("پخش میکس", 15f, Color.parseColor("#06231F"), true).apply {
            gravity = Gravity.CENTER
            background = rounded(accent, 14)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { playQueue(mix, 0) }
        }
        box.addView(play, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })
        return box
    }

    // ---------- Search ----------
    private fun showSearch(prefill: String = "") {
        clearContent()
        sectionTitle("جست‌وجوی آهنگ")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val input = EditText(this).apply {
            hint = "نام آهنگ یا خواننده…"
            setText(prefill)
            setTextColor(silver)
            setHintTextColor(muted)
            typeface = font()
            background = rounded(card2, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        val go = text("بگرد", 15f, Color.parseColor("#06231F"), true).apply {
            gravity = Gravity.CENTER
            background = rounded(accent, 14)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(go, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })
        content.addView(row)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(results)

        fun doSearch() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            results.removeAllViews()
            val loading = text("در حال جست‌وجو…", 14f, muted).apply {
                setPadding(0, dp(18), 0, dp(18))
            }
            results.addView(loading)
            thread {
                try {
                    val songs = InnerTube.search(q)
                    runOnUiThread {
                        results.removeAllViews()
                        if (songs.isEmpty()) {
                            results.addView(text("چیزی پیدا نشد.", 14f, muted))
                        } else {
                            songs.forEachIndexed { i, song ->
                                results.addView(songRow(song, songs, i))
                            }
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        results.removeAllViews()
                        results.addView(
                            text("جست‌وجو نشد؛ اینترنت یا VPN را بررسی کن.", 14f, muted)
                        )
                    }
                }
            }
        }
        go.setOnClickListener { doSearch() }
        input.setOnEditorActionListener { _, _, _ -> doSearch(); true }
        if (prefill.isNotEmpty()) doSearch()
    }

    // ---------- Library / Downloads ----------
    private fun showLibrary() {
        clearContent()
        sectionTitle("علاقه‌مندی‌ها")
        val liked = store.liked()
        if (liked.isEmpty()) emptyNote("هنوز آهنگی را لایک نکرده‌ای؛ روی قلب هر آهنگ بزن.")
        else liked.forEachIndexed { i, song -> content.addView(songRow(song, liked, i)) }
        sectionTitle("تاریخچه شنیدن")
        val history = store.history()
        if (history.isEmpty()) emptyNote("تاریخچه خالی است.")
        else history.take(30).forEachIndexed { i, song ->
            content.addView(songRow(song, history, i))
        }
    }

    private fun showDownloads() {
        clearContent()
        sectionTitle("دانلودشده‌ها")
        val downloads = store.downloads().filter { File(it.localPath).exists() }
        if (downloads.isEmpty()) {
            emptyNote("هنوز دانلودی نداری؛ از منوی هر آهنگ «دانلود» را بزن تا آفلاین گوش بدهی.")
        } else {
            downloads.forEachIndexed { i, song ->
                content.addView(songRow(song, downloads, i))
            }
        }
    }

    // ---------- Settings ----------
    private fun showSettings() {
        clearContent()
        sectionTitle("تنظیمات")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        box.addView(text("نوا ۲", 17f, silver, true))
        box.addView(text("نسخه ${Updater.CURRENT_VERSION}", 13f, muted))
        box.addView(text(
            "پخش از کاتالوگ یوتیوب موزیک انجام می‌شود؛ در ایران معمولاً VPN لازم است.",
            13f, muted
        ).apply { setPadding(0, dp(8), 0, dp(12)) })
        val status = text("", 13f, muted)
        val updateBtn = text("بروزرسانی", 15f, Color.parseColor("#06231F"), true).apply {
            gravity = Gravity.CENTER
            background = rounded(accent, 14)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                status.text = "در حال بررسی بروزرسانی…"
                thread {
                    try {
                        val rel = Updater.checkLatest()
                        runOnUiThread {
                            when {
                                rel == null -> status.text = "ریلیزی پیدا نشد."
                                !Updater.isNewer(rel.version) ->
                                    status.text = "آخرین نسخه را داری (${Updater.CURRENT_VERSION})."
                                else -> {
                                    status.text = "نسخه ${rel.version} آمده؛ در حال دانلود…"
                                    thread {
                                        try {
                                            Updater.downloadAndInstall(this@MainActivity, rel.apkUrl) { pct ->
                                                runOnUiThread { status.text = "دانلود بروزرسانی: $pct٪" }
                                            }
                                        } catch (e: Exception) {
                                            runOnUiThread {
                                                status.text = e.message ?: "دانلود بروزرسانی نشد."
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        runOnUiThread { status.text = e.message ?: "بررسی بروزرسانی نشد." }
                    }
                }
            }
        }
        box.addView(updateBtn)
        box.addView(status.apply { setPadding(0, dp(10), 0, 0) })
        content.addView(box)
    }

    // ---------- Song row ----------
    private fun songRow(song: Song, queue: List<Song>, index: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(card)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { playQueue(queue, index) }
        }
        val art = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(card2, 10)
        }
        loadArt(song.thumb, art)
        row.addView(art)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        texts.addView(text(song.title, 15f, silver, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val sub = listOf(song.artist, song.duration).filter { it.isNotBlank() }
            .joinToString(" • ")
        texts.addView(text(sub, 13f, muted).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val heart = text(if (store.isLiked(song.id)) "♥" else "♡", 20f,
            if (store.isLiked(song.id)) Color.parseColor("#F87171") else muted).apply {
            setPadding(dp(8), dp(6), dp(4), dp(6))
            setOnClickListener {
                val now = store.toggleLike(song)
                text = if (now) "♥" else "♡"
                setTextColor(if (now) Color.parseColor("#F87171") else muted)
                toast(if (now) "به علاقه‌مندی‌ها اضافه شد" else "از علاقه‌مندی‌ها حذف شد")
            }
        }
        row.addView(heart)
        val menu = text("⋮", 20f, muted).apply {
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { songMenu(song) }
        }
        row.addView(menu)
        return row
    }

    private fun songMenu(song: Song) {
        val downloaded = store.downloadedSong(song.id)
        val items = mutableListOf("متن آهنگ", "جست‌وجوی خواننده")
        items.add(if (downloaded != null) "حذف دانلود" else "دانلود")
        AlertDialog.Builder(this)
            .setTitle(song.title)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "متن آهنگ" -> showLyrics(song)
                    "جست‌وجوی خواننده" -> {
                        section = "search"; renderNav(); showSearch(song.artist)
                    }
                    "دانلود" -> downloadSong(song)
                    "حذف دانلود" -> {
                        downloaded?.let { File(it.localPath).delete() }
                        store.removeDownload(song.id)
                        toast("دانلود حذف شد")
                        if (section == "downloads") showDownloads()
                    }
                }
            }
            .show()
    }

    private fun showLyrics(song: Song) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(song.title)
            .setMessage("در حال گرفتن متن آهنگ…")
            .setPositiveButton("بستن", null)
            .show()
        thread {
            try {
                val lyrics = InnerTube.lyrics(song.title, song.artist)
                runOnUiThread { dialog.setMessage(lyrics) }
            } catch (e: Exception) {
                runOnUiThread { dialog.setMessage(e.message ?: "متن آهنگ پیدا نشد") }
            }
        }
    }

    private fun downloadSong(song: Song) {
        toast("دانلود شروع شد…")
        thread {
            try {
                val url = InnerTube.audioStreamUrl(song.id)
                val dir = File(getExternalFilesDir(null), "Music").apply { mkdirs() }
                val safe = (song.artist + " - " + song.title)
                    .replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
                val file = File(dir, "$safe.m4a")
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 20000
                conn.readTimeout = 60000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                conn.inputStream.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
                song.localPath = file.absolutePath
                store.addDownload(song)
                runOnUiThread { toast("دانلود شد: ${song.title}") }
            } catch (e: Exception) {
                runOnUiThread { toast("دانلود نشد؛ اینترنت یا VPN را بررسی کن") }
            }
        }
    }

    private val artCache = mutableMapOf<String, android.graphics.Bitmap>()
    private fun loadArt(url: String, view: ImageView) {
        if (url.isEmpty()) return
        artCache[url]?.let { view.setImageBitmap(it); return }
        thread {
            try {
                val bmp = BitmapFactory.decodeStream(URL(url).openStream())
                if (bmp != null) {
                    artCache[url] = bmp
                    runOnUiThread { view.setImageBitmap(bmp) }
                }
            } catch (e: Exception) { /* keep placeholder */ }
        }
    }

    // ---------- Playback ----------
    private fun playQueue(queue: List<Song>, index: Int) {
        val arr = JSONArray()
        queue.forEach { arr.put(it.toJson()) }
        val intent = Intent(this, PlayerService::class.java).apply {
            action = PlayerService.ACTION_PLAY_QUEUE
            putExtra("queue", arr.toString())
            putExtra("index", index)
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent)
        else startService(intent)
    }

    private fun serviceAction(action: String, pos: Int = -1) {
        val intent = Intent(this, PlayerService::class.java).apply {
            this.action = action
            if (pos >= 0) putExtra("pos", pos)
        }
        startService(intent)
    }

    private fun renderPlayerBar() {
        playerBar.removeAllViews()
        val song = PlayerService.current() ?: run {
            playerBar.visibility = View.GONE
            return
        }
        playerBar.visibility = View.VISIBLE
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card2, 0)
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val art = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(card, 8)
        }
        loadArt(song.thumb, art)
        top.addView(art)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
        }
        texts.addView(text(song.title, 14f, silver, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val status = when {
            PlayerService.isLoading -> "در حال بارگذاری…"
            PlayerService.error.isNotEmpty() -> PlayerService.error
            else -> song.artist
        }
        texts.addView(text(status, 12f,
            if (PlayerService.error.isNotEmpty()) Color.parseColor("#F87171") else muted
        ).apply { maxLines = 1 })
        top.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Controls stay LTR.
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
        }
        fun ctrl(label: String, size: Float, action: () -> Unit): TextView =
            text(label, size, silver, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { action() }
            }
        controls.addView(ctrl("⏮", 20f) { serviceAction(PlayerService.ACTION_PREV) })
        controls.addView(ctrl(
            if (PlayerService.isLoading) "…" else if (PlayerService.isPlaying) "⏸" else "▶",
            24f
        ) { serviceAction(PlayerService.ACTION_TOGGLE) })
        controls.addView(ctrl("⏭", 20f) { serviceAction(PlayerService.ACTION_NEXT) })
        top.addView(controls)
        box.addView(top)

        val seekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
        }
        val bar = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    seeking = false
                    val dur = PlayerService.durationMsStatic()
                    if (dur > 0) serviceAction(
                        PlayerService.ACTION_SEEK, (sb!!.progress * dur / 1000)
                    )
                }
            })
        }
        seekBar = bar
        val label = text("0:00 / 0:00", 11f, muted).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        timeLabel = label
        seekRow.addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        seekRow.addView(label)
        box.addView(seekRow)
        playerBar.addView(box)
    }

    private fun startTicker() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val dur = PlayerService.durationMsStatic()
                val pos = PlayerService.positionMsStatic()
                if (!seeking && dur > 0) {
                    seekBar?.progress = (pos * 1000 / dur)
                }
                timeLabel?.text = "${fmt(pos)} / ${fmt(dur)}"
                handler.postDelayed(this, 500)
            }
        }, 500)
    }

    private fun fmt(ms: Int): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
