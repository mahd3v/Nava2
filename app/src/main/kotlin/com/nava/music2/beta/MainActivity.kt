package com.nava.music2.beta

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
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
 * Silver/black/teal design; player controls stay LTR like the previous Nava.
 * Every network load shows a visible loading state and, on failure, a
 * Persian error card with a retry button — never a blank screen.
 */
class MainActivity : Activity() {

    private lateinit var store: Store
    private lateinit var content: LinearLayout
    private lateinit var playerBar: LinearLayout
    private lateinit var navRow: LinearLayout
    private lateinit var sheetBox: FrameLayout
    private var section = "home"
    private var returnSection = "home"
    private var loadGen = 0
    private val handler = Handler(Looper.getMainLooper())

    // Mini-player + full-player progress views (rebuilt on state changes).
    private var miniProgress: ProgressBar? = null
    private var sheetSeek: SeekBar? = null
    private var sheetTime: TextView? = null
    private var sheetSeeking = false
    private var sheetVisible = false

    // Palette: silver / black / teal.
    private val bg = Color.parseColor("#0A0A0C")
    private val card = Color.parseColor("#16161A")
    private val card2 = Color.parseColor("#1E1E24")
    private val stroke = Color.parseColor("#2A2A32")
    private val silver = Color.parseColor("#EDEDF2")
    private val muted = Color.parseColor("#A3A3AF")
    private val accent = Color.parseColor("#2DD4BF")
    private val accentDark = Color.parseColor("#06231F")
    private val danger = Color.parseColor("#F87171")

    private val fontRegular: Typeface by lazy { loadFont(false) }
    private val fontBold: Typeface by lazy { loadFont(true) }

    private fun loadFont(bold: Boolean): Typeface =
        try {
            Typeface.createFromAsset(
                assets, if (bold) "fonts/vazirmatn_bold.ttf" else "fonts/vazirmatn.ttf"
            )
        } catch (e: Exception) {
            if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(
        s: String, size: Float = 15f, color: Int = silver, bold: Boolean = false,
        gravity: Int = Gravity.START, maxLines: Int = 0
    ): TextView = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = if (bold) fontBold else fontRegular
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        this.gravity = gravity
        if (maxLines > 0) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }
        includeFontPadding = true
    }

    private fun rounded(color: Int, radius: Int = 16, withStroke: Boolean = false) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (withStroke) setStroke(dp(1), stroke)
        }

    private fun gradient(c1: String, c2: String, radius: Int): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor(c1), Color.parseColor(c2))
        ).apply { cornerRadius = dp(radius).toFloat() }

    private fun vBox(): LinearLayout =
        LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun hBox(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight)

    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val match = ViewGroup.LayoutParams.MATCH_PARENT

    // ---------- Line icons drawn on canvas (no emoji, no icon font) ----------

    private enum class Icon {
        HOME, SEARCH, HEART, DOWNLOAD, SLIDERS, PLAY, PAUSE, NEXT, PREV,
        CHEVRON_DOWN, CHEVRON_RIGHT, MUSIC
    }

    private inner class IconView(
        private val kind: Icon,
        private val color: Int,
        private val filled: Boolean = false
    ) : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val u = minOf(w, h) / 24f // design on a 24-unit grid
            fun x(v: Float) = (w - 24f * u) / 2f + v * u
            fun y(v: Float) = (h - 24f * u) / 2f + v * u
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                canvas.drawLine(x(x1), y(y1), x(x2), y(y2), paint)
            fun path(fill: Boolean, block: Path.() -> Unit) {
                paint.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
                canvas.drawPath(Path().apply(block), paint)
                paint.style = Paint.Style.STROKE
            }
            when (kind) {
                Icon.HOME -> path(false) {
                    moveTo(x(4f), y(11f)); lineTo(x(12f), y(4f)); lineTo(x(20f), y(11f))
                    moveTo(x(6f), y(9.5f)); lineTo(x(6f), y(20f)); lineTo(x(18f), y(20f))
                    lineTo(x(18f), y(9.5f))
                    moveTo(x(10f), y(20f)); lineTo(x(10f), y(14.5f)); lineTo(x(14f), y(14.5f))
                    lineTo(x(14f), y(20f))
                }
                Icon.SEARCH -> {
                    canvas.drawCircle(x(11f), y(11f), 6.5f * u, paint)
                    line(16f, 16f, 20.5f, 20.5f)
                }
                Icon.HEART -> path(filled) {
                    moveTo(x(12f), y(20f))
                    cubicTo(x(5f), y(15.5f), x(3.5f), y(11.5f), x(3.5f), y(8.5f))
                    cubicTo(x(3.5f), y(5.5f), x(6f), y(3.5f), x(8.7f), y(3.5f))
                    cubicTo(x(10.4f), y(3.5f), x(11.6f), y(4.4f), x(12f), y(5.6f))
                    cubicTo(x(12.4f), y(4.4f), x(13.6f), y(3.5f), x(15.3f), y(3.5f))
                    cubicTo(x(18f), y(3.5f), x(20.5f), y(5.5f), x(20.5f), y(8.5f))
                    cubicTo(x(20.5f), y(11.5f), x(19f), y(15.5f), x(12f), y(20f))
                    close()
                }
                Icon.DOWNLOAD -> {
                    line(12f, 4f, 12f, 15f)
                    path(false) {
                        moveTo(x(6.5f), y(10f)); lineTo(x(12f), y(15.5f)); lineTo(x(17.5f), y(10f))
                        moveTo(x(4.5f), y(17f)); lineTo(x(4.5f), y(20f)); lineTo(x(19.5f), y(20f))
                        lineTo(x(19.5f), y(17f))
                    }
                }
                Icon.SLIDERS -> {
                    line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(x(9f), y(7f), 2.2f * u, paint)
                    canvas.drawCircle(x(15f), y(12f), 2.2f * u, paint)
                    canvas.drawCircle(x(8f), y(17f), 2.2f * u, paint)
                    paint.style = Paint.Style.STROKE
                }
                Icon.PLAY -> path(true) {
                    moveTo(x(8f), y(5f)); lineTo(x(19f), y(12f)); lineTo(x(8f), y(19f)); close()
                }
                Icon.PAUSE -> {
                    paint.style = Paint.Style.FILL
                    canvas.drawRoundRect(x(7f), y(5f), x(10.5f), y(19f), 1.5f * u, 1.5f * u, paint)
                    canvas.drawRoundRect(x(13.5f), y(5f), x(17f), y(19f), 1.5f * u, 1.5f * u, paint)
                    paint.style = Paint.Style.STROKE
                }
                Icon.NEXT -> {
                    path(true) {
                        moveTo(x(6f), y(6f)); lineTo(x(15f), y(12f)); lineTo(x(6f), y(18f)); close()
                    }
                    paint.style = Paint.Style.FILL
                    canvas.drawRoundRect(x(16.5f), y(6f), x(19f), y(18f), 1f * u, 1f * u, paint)
                    paint.style = Paint.Style.STROKE
                }
                Icon.PREV -> {
                    path(true) {
                        moveTo(x(18f), y(6f)); lineTo(x(9f), y(12f)); lineTo(x(18f), y(18f)); close()
                    }
                    paint.style = Paint.Style.FILL
                    canvas.drawRoundRect(x(5f), y(6f), x(7.5f), y(18f), 1f * u, 1f * u, paint)
                    paint.style = Paint.Style.STROKE
                }
                Icon.CHEVRON_DOWN -> path(false) {
                    moveTo(x(5f), y(9f)); lineTo(x(12f), y(16f)); lineTo(x(19f), y(9f))
                }
                Icon.CHEVRON_RIGHT -> path(false) {
                    moveTo(x(9f), y(5f)); lineTo(x(16f), y(12f)); lineTo(x(9f), y(19f))
                }
                Icon.MUSIC -> {
                    line(9f, 18f, 9f, 6f); line(9f, 6f, 18f, 4f); line(18f, 4f, 18f, 16f)
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(x(6.8f), y(18f), 2.6f * u, paint)
                    canvas.drawCircle(x(15.8f), y(16f), 2.6f * u, paint)
                    paint.style = Paint.Style.STROKE
                }
            }
        }
    }

    private fun iconBtn(
        kind: Icon, color: Int, sizeDp: Int, iconDp: Int,
        filled: Boolean = false, onClick: () -> Unit
    ): FrameLayout {
        val box = FrameLayout(this).apply {
            layoutParams = lp(dp(sizeDp), dp(sizeDp))
            isClickable = true
            setOnClickListener { onClick() }
        }
        val iv = IconView(kind, color, filled).apply {
            layoutParams = FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER)
        }
        box.addView(iv)
        return box
    }

    // ---------- Lifecycle / shell ----------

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

        val rootFrame = FrameLayout(this).apply { setBackgroundColor(bg) }
        val main = vBox().apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        main.addView(header())
        val scroll = ScrollView(this).apply { layoutParams = lp(match, 0, 1f) }
        content = vBox().apply { setPadding(dp(16), dp(4), dp(16), dp(20)) }
        scroll.addView(content)
        main.addView(scroll)
        playerBar = vBox()
        main.addView(playerBar)
        navRow = hBox().apply {
            setBackgroundColor(card)
            setPadding(dp(10), dp(8), dp(10), dp(12))
        }
        main.addView(navRow)
        rootFrame.addView(main, FrameLayout.LayoutParams(match, match))

        sheetBox = FrameLayout(this).apply {
            setBackgroundColor(bg)
            visibility = View.GONE
            isClickable = true
        }
        rootFrame.addView(sheetBox, FrameLayout.LayoutParams(match, match))
        setContentView(rootFrame)

        PlayerService.listener = {
            runOnUiThread {
                renderPlayerBar()
                if (sheetVisible) buildSheet()
            }
        }
        renderNav()
        showHome()
        renderPlayerBar()
        startTicker()
    }

    override fun onDestroy() {
        PlayerService.listener = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            sheetVisible -> closeSheet()
            section == "playlist" -> showSection(returnSection)
            else -> super.onBackPressed()
        }
    }

    private fun header(): View {
        val row = hBox().apply { setPadding(dp(16), dp(16), dp(16), dp(10)) }
        val logo = FrameLayout(this).apply {
            background = gradient("#2DD4BF", "#0E7C6F", 14)
            layoutParams = lp(dp(46), dp(46))
        }
        logo.addView(IconView(Icon.MUSIC, Color.WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        })
        row.addView(logo)
        val titleBox = vBox().apply { setPadding(dp(12), 0, dp(8), 0) }
        titleBox.addView(text("نوا ۲", 24f, silver, true))
        titleBox.addView(text("موسیقی کامل، بدون محدودیت", 13f, muted))
        row.addView(titleBox, lp(0, wrap, 1f))
        val badge = text("نسخه ${Updater.CURRENT_VERSION}", 12f, accent, true).apply {
            background = rounded(card2, 20, withStroke = true)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        row.addView(badge)
        return row
    }

    private val navItems = listOf(
        Triple("home", "خانه", Icon.HOME),
        Triple("search", "جست‌وجو", Icon.SEARCH),
        Triple("library", "کتابخانه", Icon.HEART),
        Triple("downloads", "دانلودها", Icon.DOWNLOAD),
        Triple("settings", "تنظیمات", Icon.SLIDERS)
    )

    private fun renderNav() {
        navRow.removeAllViews()
        for ((key, label, icon) in navItems) {
            val selected = section == key ||
                (section == "playlist" && returnSection == key)
            val item = vBox().apply {
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(7), dp(2), dp(7))
                if (selected) background = rounded(card2, 16)
                isClickable = true
                setOnClickListener { showSection(key) }
            }
            item.addView(IconView(icon, if (selected) accent else muted, filled = selected && icon == Icon.HEART).apply {
                layoutParams = lp(dp(24), dp(24)).apply { gravity = Gravity.CENTER_HORIZONTAL }
            })
            item.addView(text(label, 12f, if (selected) accent else muted, selected, Gravity.CENTER))
            navRow.addView(item, lp(0, wrap, 1f))
        }
    }

    private fun showSection(key: String) {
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

    // ---------- Shared building blocks ----------

    private fun sectionTitle(s: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        val row = hBox().apply { setPadding(0, dp(18), 0, dp(10)) }
        row.addView(text(s, 19f, silver, true), lp(0, wrap, 1f))
        if (actionLabel != null && action != null) {
            row.addView(text(actionLabel, 13f, accent, true).apply {
                setPadding(dp(10), dp(6), dp(2), dp(6))
                isClickable = true
                setOnClickListener { action() }
            })
        }
        content.addView(row)
    }

    private fun emptyNote(parent: LinearLayout, s: String) {
        val box = vBox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(card, 18, withStroke = true)
            setPadding(dp(20), dp(26), dp(20), dp(26))
        }
        box.addView(IconView(Icon.MUSIC, muted).apply {
            layoutParams = lp(dp(34), dp(34)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        })
        box.addView(text(s, 14f, muted, gravity = Gravity.CENTER).apply {
            setPadding(0, dp(10), 0, 0)
        })
        parent.addView(box)
    }

    private fun loadingNote(parent: LinearLayout, s: String = "در حال بارگذاری…"): View {
        val row = hBox().apply {
            gravity = Gravity.CENTER
            background = rounded(card, 18, withStroke = true)
            setPadding(dp(16), dp(22), dp(16), dp(22))
        }
        row.addView(ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(accent)
            layoutParams = lp(dp(26), dp(26))
        })
        row.addView(text(s, 14f, muted).apply { setPadding(dp(12), 0, 0, 0) })
        parent.addView(row)
        return row
    }

    /** Visible Persian error card with retry — used by every network load. */
    private fun errorNote(parent: LinearLayout, message: String, retry: () -> Unit) {
        val box = vBox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Color.parseColor("#211417"), 18, withStroke = true)
            setPadding(dp(20), dp(22), dp(20), dp(22))
        }
        box.addView(text("بارگذاری نشد", 16f, danger, true, Gravity.CENTER))
        box.addView(text(message, 13.5f, muted, gravity = Gravity.CENTER).apply {
            setPadding(0, dp(6), 0, dp(14))
        })
        box.addView(primaryButton("تلاش دوباره") { retry() })
        parent.addView(box)
    }

    private fun primaryButton(label: String, onClick: () -> Unit): TextView =
        text(label, 15f, accentDark, true, Gravity.CENTER).apply {
            background = gradient("#2DD4BF", "#14B8A6", 14)
            setPadding(dp(22), dp(12), dp(22), dp(12))
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun netError(e: Exception): String {
        val m = e.message ?: ""
        return when {
            m.startsWith("HTTP") ->
                "سرور پاسخ نداد ($m). اینترنت یا VPN را بررسی کن و دوباره بزن."
            m.contains("Unable to resolve") || m.contains("failed to connect") ||
                m.contains("timeout", true) ->
                "اتصال برقرار نشد. اینترنت یا VPN را بررسی کن و دوباره بزن."
            m.isNotBlank() -> "$m — اینترنت یا VPN را بررسی کن و دوباره بزن."
            else -> "اینترنت یا VPN را بررسی کن و دوباره بزن."
        }
    }

    // ---------- Home ----------
    private fun showHome() {
        val gen = ++loadGen
        content.removeAllViews()
        val history = store.history()
        val liked = store.liked()

        if (history.isNotEmpty() || liked.isNotEmpty()) {
            val mix = (liked + history).distinctBy { it.id }.shuffled().take(25)
            content.addView(mixCard(mix))
            if (history.isNotEmpty()) {
                sectionTitle("اخیراً شنیده‌ای")
                history.take(8).forEachIndexed { i, song ->
                    content.addView(songRow(song, history, i))
                }
            }
            if (liked.isNotEmpty()) {
                sectionTitle("علاقه‌مندی‌های تو", "همه") { showSection("library") }
                liked.take(5).forEachIndexed { i, song ->
                    content.addView(songRow(song, liked, i))
                }
            }
        } else {
            content.addView(welcomeCard())
        }

        // Trending shelves from the real home feed.
        val trendingBox = vBox()
        content.addView(trendingBox)
        loadTrending(trendingBox, gen)
    }

    private fun welcomeCard(): View {
        val box = vBox().apply {
            background = gradient("#123B36", "#0B0B0D", 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
            layoutParams = lp(match, wrap).apply { topMargin = dp(6) }
        }
        box.addView(text("به نوا ۲ خوش آمدی", 21f, Color.WHITE, true))
        box.addView(text(
            "هر آهنگی را کامل گوش بده، دانلود کن و آفلاین بشنو. " +
                "از بخش جست‌وجو شروع کن؛ میکس روزانه‌ات از سلیقه خودت ساخته می‌شود.",
            14f, Color.parseColor("#C9EDE7")
        ).apply { setPadding(0, dp(8), 0, dp(16)) })
        val btn = primaryButton("جست‌وجوی آهنگ") { showSection("search") }
        box.addView(btn, lp(wrap, wrap))
        return box
    }

    private fun mixCard(mix: List<Song>): View {
        val box = vBox().apply {
            background = gradient("#134E46", "#0C2422", 22)
            setPadding(dp(20), dp(18), dp(20), dp(18))
            layoutParams = lp(match, wrap).apply { topMargin = dp(6) }
        }
        box.addView(text("میکس روزانه تو", 21f, Color.WHITE, true))
        box.addView(text(
            "${mix.size} آهنگ از علاقه‌مندی‌ها و شنیده‌هایت",
            13.5f, Color.parseColor("#BFEDE6")
        ).apply { setPadding(0, dp(4), 0, dp(14)) })
        val row = hBox()
        row.addView(primaryButton("پخش میکس") { playQueue(mix, 0) })
        row.addView(text("درهم پخش کن", 14f, accent, true).apply {
            setPadding(dp(16), dp(12), dp(8), dp(12))
            isClickable = true
            setOnClickListener { playQueue(mix.shuffled(), 0) }
        })
        box.addView(row)
        return box
    }

    private fun loadTrending(box: LinearLayout, gen: Int) {
        box.removeAllViews()
        val titleRow = hBox().apply { setPadding(0, dp(18), 0, dp(10)) }
        titleRow.addView(text("پرطرفدارها", 19f, silver, true), lp(0, wrap, 1f))
        box.addView(titleRow)
        loadingNote(box, "در حال گرفتن پرطرفدارها…")
        thread {
            try {
                val shelves = InnerTube.home()
                runOnUiThread {
                    if (gen != loadGen || section != "home") return@runOnUiThread
                    box.removeAllViews()
                    if (shelves.isEmpty()) {
                        errorNote(box, "پیشنهادی از سرور نیامد.") { loadTrending(box, gen) }
                    } else {
                        shelves.forEach { shelf -> box.addView(shelfView(shelf)) }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen != loadGen || section != "home") return@runOnUiThread
                    box.removeAllViews()
                    val t = hBox().apply { setPadding(0, dp(18), 0, dp(10)) }
                    t.addView(text("پرطرفدارها", 19f, silver, true), lp(0, wrap, 1f))
                    box.addView(t)
                    errorNote(box, netError(e)) { loadTrending(box, gen) }
                }
            }
        }
    }

    private fun shelfView(shelf: Shelf): View {
        val box = vBox()
        val titleRow = hBox().apply { setPadding(0, dp(18), 0, dp(10)) }
        titleRow.addView(text(shelf.title, 19f, silver, true, maxLines = 1), lp(0, wrap, 1f))
        box.addView(titleRow)
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        shelf.cards.forEach { card -> strip.addView(cardView(card)) }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroller.addView(strip)
        box.addView(scroller)
        return box
    }

    private fun cardView(card: Card): View {
        val box = vBox().apply {
            layoutParams = lp(dp(150), wrap).apply { marginEnd = dp(12) }
            isClickable = true
            setOnClickListener {
                val song = card.song
                if (song != null) playQueue(listOf(song), 0)
                else if (card.browseId.isNotEmpty()) showPlaylist(card)
            }
        }
        val art = artView(dp(150), dp(150), 18)
        loadArt(card.thumb, art)
        box.addView(art)
        box.addView(text(card.title, 14.5f, silver, true, maxLines = 2).apply {
            setPadding(dp(2), dp(8), dp(2), 0)
        })
        if (card.subtitle.isNotBlank()) {
            box.addView(text(card.subtitle, 12.5f, muted, maxLines = 1).apply {
                setPadding(dp(2), dp(2), dp(2), 0)
            })
        }
        return box
    }

    // ---------- Playlist (opened from a home card) ----------
    private fun showPlaylist(card: Card) {
        returnSection = if (section == "playlist") returnSection else section
        section = "playlist"
        renderNav()
        val gen = ++loadGen
        content.removeAllViews()

        val head = hBox().apply { setPadding(0, dp(8), 0, dp(6)) }
        head.addView(iconBtn(Icon.CHEVRON_RIGHT, silver, 44, 26) {
            showSection(returnSection)
        })
        val titles = vBox().apply { setPadding(dp(6), 0, 0, 0) }
        titles.addView(text(card.title, 20f, silver, true, maxLines = 2))
        if (card.subtitle.isNotBlank()) {
            titles.addView(text(card.subtitle, 13f, muted, maxLines = 1))
        }
        head.addView(titles, lp(0, wrap, 1f))
        content.addView(head)

        val body = vBox()
        content.addView(body)
        loadingNote(body, "در حال گرفتن آهنگ‌های این لیست…")
        thread {
            try {
                val songs = InnerTube.playlist(card.browseId)
                runOnUiThread {
                    if (gen != loadGen || section != "playlist") return@runOnUiThread
                    body.removeAllViews()
                    if (songs.isEmpty()) {
                        errorNote(body, "آهنگی در این لیست پیدا نشد.") { showPlaylist(card) }
                    } else {
                        val playAll = primaryButton("پخش همه (${songs.size} آهنگ)") {
                            playQueue(songs, 0)
                        }
                        body.addView(playAll, lp(match, wrap).apply {
                            topMargin = dp(8); bottomMargin = dp(14)
                        })
                        songs.forEachIndexed { i, song ->
                            body.addView(songRow(song, songs, i))
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen != loadGen || section != "playlist") return@runOnUiThread
                    body.removeAllViews()
                    errorNote(body, netError(e)) { showPlaylist(card) }
                }
            }
        }
    }

    // ---------- Search ----------
    private fun showSearch(prefill: String = "") {
        ++loadGen
        content.removeAllViews()
        sectionTitle("جست‌وجوی آهنگ")

        val row = hBox()
        val input = EditText(this).apply {
            hint = "نام آهنگ یا خواننده…"
            setText(prefill)
            setTextColor(silver)
            setHintTextColor(muted)
            textSize = 16f
            typeface = fontRegular
            background = rounded(card2, 16, withStroke = true)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val go = primaryButton("بگرد") { }
        row.addView(input, lp(0, wrap, 1f))
        row.addView(go, lp(wrap, wrap).apply { marginStart = dp(8) })
        content.addView(row)

        // Quick suggestions.
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, dp(12), 0, dp(4))
        }
        listOf("آهنگ فارسی جدید", "top hits", "چارت هفتگی", "موسیقی سنتی", "رپ فارسی")
            .forEach { q ->
                chips.addView(text(q, 13f, silver).apply {
                    background = rounded(card, 20, withStroke = true)
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    layoutParams = lp(wrap, wrap).apply { marginEnd = dp(8) }
                    isClickable = true
                    setOnClickListener {
                        input.setText(q)
                        doSearch(input, q)
                    }
                })
            }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        chipScroll.addView(chips)
        content.addView(chipScroll)

        val results = vBox().apply { setPadding(0, dp(12), 0, 0) }
        results.tag = "results"
        content.addView(results)
        if (prefill.isEmpty()) {
            emptyNote(results, "اسم آهنگ یا خواننده را بنویس تا پیدایش کنیم.")
        }

        go.setOnClickListener { doSearch(input, input.text.toString()) }
        input.setOnEditorActionListener { _, _, _ ->
            doSearch(input, input.text.toString()); true
        }
        if (prefill.isNotEmpty()) doSearch(input, prefill)
    }

    private fun doSearch(input: EditText, rawQuery: String) {
        val q = rawQuery.trim()
        if (q.isEmpty()) {
            toast("اول اسم آهنگ یا خواننده را بنویس")
            return
        }
        val results = content.findViewWithTag<LinearLayout>("results") ?: return
        val gen = ++loadGen
        results.removeAllViews()
        loadingNote(results, "در حال جست‌وجوی «$q»…")
        thread {
            try {
                val songs = InnerTube.search(q)
                runOnUiThread {
                    if (gen != loadGen || section != "search") return@runOnUiThread
                    results.removeAllViews()
                    if (songs.isEmpty()) {
                        emptyNote(results, "برای «$q» چیزی پیدا نشد؛ املایش را چک کن.")
                    } else {
                        results.addView(text("${songs.size} نتیجه برای «$q»", 13f, muted)
                            .apply { setPadding(0, 0, 0, dp(10)) })
                        songs.forEachIndexed { i, song ->
                            results.addView(songRow(song, songs, i))
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen != loadGen || section != "search") return@runOnUiThread
                    results.removeAllViews()
                    errorNote(results, netError(e)) { doSearch(input, q) }
                }
            }
        }
    }

    // ---------- Library / Downloads ----------
    private fun showLibrary() {
        ++loadGen
        content.removeAllViews()
        val liked = store.liked()
        sectionTitle("علاقه‌مندی‌ها")
        if (liked.isEmpty()) {
            emptyNote(content, "هنوز آهنگی را لایک نکرده‌ای؛ روی قلب هر آهنگ بزن.")
        } else {
            val playAll = primaryButton("پخش همه علاقه‌مندی‌ها (${liked.size})") {
                playQueue(liked, 0)
            }
            content.addView(playAll, lp(match, wrap).apply { bottomMargin = dp(14) })
            liked.forEachIndexed { i, song -> content.addView(songRow(song, liked, i)) }
        }
        sectionTitle("تاریخچه شنیدن")
        val history = store.history()
        if (history.isEmpty()) {
            emptyNote(content, "تاریخچه خالی است؛ هر آهنگی بشنوی اینجا می‌آید.")
        } else {
            history.take(40).forEachIndexed { i, song ->
                content.addView(songRow(song, history, i))
            }
        }
    }

    private fun showDownloads() {
        ++loadGen
        content.removeAllViews()
        sectionTitle("دانلودشده‌ها")
        val downloads = store.downloads().filter { File(it.localPath).exists() }
        if (downloads.isEmpty()) {
            emptyNote(
                content,
                "هنوز دانلودی نداری؛ از منوی هر آهنگ «دانلود» را بزن تا آفلاین گوش بدهی."
            )
        } else {
            val totalMb = downloads.sumOf { File(it.localPath).length() } / (1024.0 * 1024.0)
            content.addView(text(
                "${downloads.size} آهنگ • %.1f مگابایت • بدون اینترنت هم پخش می‌شوند"
                    .format(totalMb),
                13f, muted
            ).apply { setPadding(0, 0, 0, dp(12)) })
            downloads.forEachIndexed { i, song ->
                content.addView(songRow(song, downloads, i))
            }
        }
    }

    // ---------- Settings ----------
    private fun showSettings() {
        ++loadGen
        content.removeAllViews()
        sectionTitle("تنظیمات")

        val box = vBox().apply {
            background = rounded(card, 20, withStroke = true)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        box.addView(text("نوا ۲", 18f, silver, true))
        box.addView(text("نسخه ${Updater.CURRENT_VERSION}", 13.5f, muted))
        box.addView(text(
            "پخش از کاتالوگ یوتیوب موزیک انجام می‌شود؛ در ایران معمولاً VPN لازم است. " +
                "دانلودشده‌ها بدون اینترنت پخش می‌شوند.",
            13.5f, muted
        ).apply { setPadding(0, dp(10), 0, dp(14)) })

        val stats = hBox()
        fun stat(value: String, label: String): View {
            val cell = vBox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = rounded(card2, 14)
                setPadding(dp(8), dp(12), dp(8), dp(12))
            }
            cell.addView(text(value, 18f, accent, true, Gravity.CENTER))
            cell.addView(text(label, 12f, muted, gravity = Gravity.CENTER))
            return cell
        }
        stats.addView(stat("${store.liked().size}", "علاقه‌مندی"), lp(0, wrap, 1f))
        stats.addView(stat("${store.downloads().size}", "دانلود"),
            lp(0, wrap, 1f).apply { marginStart = dp(8) })
        stats.addView(stat("${store.history().size}", "شنیده‌شده"),
            lp(0, wrap, 1f).apply { marginStart = dp(8) })
        box.addView(stats)

        val status = text("", 13.5f, muted).apply { setPadding(0, dp(12), 0, 0) }
        val updateBtn = primaryButton("بروزرسانی") {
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
                                        Updater.downloadAndInstall(
                                            this@MainActivity, rel.apkUrl
                                        ) { pct ->
                                            runOnUiThread {
                                                status.text = "دانلود بروزرسانی: $pct٪"
                                            }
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
                    runOnUiThread { status.text = netError(e) }
                }
            }
        }
        box.addView(updateBtn, lp(match, wrap).apply { topMargin = dp(16) })
        box.addView(status)
        content.addView(box)

        val clearBtn = text("پاک کردن تاریخچه شنیدن", 14.5f, danger, true, Gravity.CENTER)
            .apply {
                background = rounded(card, 16, withStroke = true)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                isClickable = true
                setOnClickListener {
                    store.clearHistory()
                    toast("تاریخچه پاک شد")
                    showSettings()
                }
            }
        content.addView(clearBtn, lp(match, wrap).apply { topMargin = dp(14) })
    }

    // ---------- Song row ----------
    private fun artView(w: Int, h: Int, radius: Int): ImageView =
        ImageView(this).apply {
            layoutParams = lp(w, h)
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(card2)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(radius).toFloat())
                }
            }
            clipToOutline = true
        }

    private fun songRow(song: Song, queue: List<Song>, index: Int): View {
        val isCurrent = PlayerService.current()?.id == song.id
        val row = hBox().apply {
            background = rounded(
                if (isCurrent) Color.parseColor("#12302B") else card, 18, withStroke = true
            )
            setPadding(dp(10), dp(10), dp(6), dp(10))
            layoutParams = lp(match, wrap).apply { bottomMargin = dp(8) }
            isClickable = true
            setOnClickListener { playQueue(queue, index) }
        }
        val art = artView(dp(56), dp(56), 14)
        loadArt(song.thumb, art)
        row.addView(art)

        val texts = vBox().apply { setPadding(dp(12), 0, dp(6), 0) }
        texts.addView(text(song.title, 15.5f, if (isCurrent) accent else silver, true, maxLines = 1))
        val subParts = mutableListOf<String>()
        if (song.artist.isNotBlank()) subParts.add(song.artist)
        if (song.duration.isNotBlank()) subParts.add(song.duration)
        if (store.downloadedSong(song.id) != null) subParts.add("آفلاین")
        texts.addView(text(subParts.joinToString(" • "), 13f, muted, maxLines = 1)
            .apply { setPadding(0, dp(3), 0, 0) })
        row.addView(texts, lp(0, wrap, 1f))

        val likedNow = store.isLiked(song.id)
        row.addView(iconBtn(
            Icon.HEART, if (likedNow) danger else muted, 42, 23, filled = likedNow
        ) {
            val now = store.toggleLike(song)
            toast(if (now) "به علاقه‌مندی‌ها اضافه شد" else "از علاقه‌مندی‌ها حذف شد")
            if (section == "library" || section == "home") showSection(section)
            else {
                // Refresh just this row's heart by rebuilding the list screen state.
                val parent = row.parent as? ViewGroup
                val pos = parent?.indexOfChild(row) ?: -1
                if (parent != null && pos >= 0) {
                    parent.removeViewAt(pos)
                    parent.addView(songRow(song, queue, index), pos)
                }
            }
        })
        row.addView(text("⋮", 22f, muted, gravity = Gravity.CENTER).apply {
            setPadding(dp(8), dp(8), dp(10), dp(8))
            isClickable = true
            setOnClickListener { songMenu(song) }
        })
        return row
    }

    private fun songMenu(song: Song) {
        val downloaded = store.downloadedSong(song.id)
        val items = mutableListOf(
            if (store.isLiked(song.id)) "حذف از علاقه‌مندی‌ها" else "افزودن به علاقه‌مندی‌ها",
            "متن آهنگ",
            "جست‌وجوی خواننده",
            if (downloaded != null) "حذف دانلود" else "دانلود"
        )
        AlertDialog.Builder(this)
            .setTitle(song.title)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "افزودن به علاقه‌مندی‌ها", "حذف از علاقه‌مندی‌ها" -> {
                        store.toggleLike(song)
                        if (section != "playlist") showSection(section)
                    }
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
                runOnUiThread {
                    dialog.setMessage(
                        "متن آهنگ پیدا نشد. اینترنت یا VPN را بررسی کن و دوباره تلاش کن."
                    )
                }
            }
        }
    }

    private fun downloadSong(song: Song) {
        if (store.downloadedSong(song.id) != null) {
            toast("این آهنگ قبلاً دانلود شده")
            return
        }
        toast("دانلود «${song.title}» شروع شد…")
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
                conn.setRequestProperty("Referer", "https://music.youtube.com/")
                if (conn.responseCode !in 200..299) {
                    throw Exception("HTTP ${conn.responseCode}")
                }
                conn.inputStream.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
                song.localPath = file.absolutePath
                store.addDownload(song)
                runOnUiThread {
                    toast("دانلود شد: ${song.title}")
                    if (section == "downloads") showDownloads()
                }
            } catch (e: Exception) {
                runOnUiThread { toast("دانلود نشد؛ اینترنت یا VPN را بررسی کن") }
            }
        }
    }

    private val artCache = mutableMapOf<String, Bitmap>()
    private fun loadArt(url: String, view: ImageView) {
        if (url.isEmpty()) return
        artCache[url]?.let { view.setImageBitmap(it); return }
        view.tag = url
        thread {
            try {
                val bmp = BitmapFactory.decodeStream(URL(url).openStream())
                if (bmp != null) {
                    artCache[url] = bmp
                    runOnUiThread { if (view.tag == url) view.setImageBitmap(bmp) }
                }
            } catch (e: Exception) { /* keep placeholder */ }
        }
    }

    // ---------- Playback ----------
    private fun playQueue(queue: List<Song>, index: Int) {
        if (queue.isEmpty()) return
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

    private fun retryCurrent() {
        val q = PlayerService.queue
        val i = PlayerService.index
        if (q.isNotEmpty() && i in q.indices) playQueue(q, i)
    }

    // ---------- Mini player ----------
    private fun renderPlayerBar() {
        playerBar.removeAllViews()
        val song = PlayerService.current() ?: run {
            playerBar.visibility = View.GONE
            miniProgress = null
            return
        }
        playerBar.visibility = View.VISIBLE
        val box = vBox().apply {
            background = rounded(card2, 20, withStroke = true)
            setPadding(dp(12), dp(10), dp(12), dp(8))
            layoutParams = lp(match, wrap).apply {
                marginStart = dp(12); marginEnd = dp(12)
                topMargin = dp(6); bottomMargin = dp(8)
            }
            isClickable = true
            setOnClickListener { openSheet() }
        }
        val top = hBox()
        val art = artView(dp(50), dp(50), 12)
        loadArt(song.thumb, art)
        top.addView(art)
        val texts = vBox().apply { setPadding(dp(11), 0, dp(6), 0) }
        texts.addView(text(song.title, 15f, silver, true, maxLines = 1))
        val status = when {
            PlayerService.isLoading -> "در حال بارگذاری…"
            PlayerService.error.isNotEmpty() -> "پخش نشد؛ برای تلاش دوباره بزن"
            else -> song.artist
        }
        texts.addView(text(
            status, 12.5f,
            if (PlayerService.error.isNotEmpty()) danger else muted, maxLines = 1
        ).apply { setPadding(0, dp(2), 0, 0) })
        top.addView(texts, lp(0, wrap, 1f))

        // Controls stay LTR.
        val controls = hBox().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        controls.addView(iconBtn(Icon.PREV, silver, 42, 24) {
            serviceAction(PlayerService.ACTION_PREV)
        })
        val playCircle = FrameLayout(this).apply {
            background = gradient("#2DD4BF", "#14B8A6", 100)
            layoutParams = lp(dp(46), dp(46))
            isClickable = true
            setOnClickListener {
                if (PlayerService.error.isNotEmpty()) retryCurrent()
                else serviceAction(PlayerService.ACTION_TOGGLE)
            }
        }
        if (PlayerService.isLoading) {
            playCircle.addView(ProgressBar(this).apply {
                indeterminateTintList = ColorStateList.valueOf(accentDark)
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            })
        } else {
            playCircle.addView(
                IconView(if (PlayerService.isPlaying) Icon.PAUSE else Icon.PLAY, accentDark)
                    .apply {
                        layoutParams =
                            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
                    }
            )
        }
        controls.addView(playCircle)
        controls.addView(iconBtn(Icon.NEXT, silver, 42, 24) {
            serviceAction(PlayerService.ACTION_NEXT)
        })
        top.addView(controls)
        box.addView(top)

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            .apply {
                max = 1000
                progressTintList = ColorStateList.valueOf(accent)
                progressBackgroundTintList = ColorStateList.valueOf(stroke)
                layoutParams = lp(match, dp(3)).apply { topMargin = dp(9) }
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
        miniProgress = progress
        box.addView(progress)
        playerBar.addView(box)
    }

    // ---------- Full player sheet ----------
    private fun openSheet() {
        if (PlayerService.current() == null) return
        sheetVisible = true
        sheetBox.visibility = View.VISIBLE
        buildSheet()
    }

    private fun closeSheet() {
        sheetVisible = false
        sheetBox.visibility = View.GONE
        sheetBox.removeAllViews()
        sheetSeek = null
        sheetTime = null
    }

    private fun buildSheet() {
        val song = PlayerService.current() ?: run { closeSheet(); return }
        sheetBox.removeAllViews()
        val col = vBox().apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(24), dp(14), dp(24), dp(24))
        }

        val topRow = hBox()
        topRow.addView(iconBtn(Icon.CHEVRON_DOWN, silver, 46, 28) { closeSheet() })
        topRow.addView(
            text("در حال پخش", 14f, muted, true, Gravity.CENTER), lp(0, wrap, 1f)
        )
        topRow.addView(text("⋮", 24f, silver, gravity = Gravity.CENTER).apply {
            layoutParams = lp(dp(46), dp(46))
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { songMenu(song) }
        })
        col.addView(topRow)

        val artSize = resources.displayMetrics.widthPixels - dp(72)
        val art = artView(artSize, artSize, 26).apply {
            layoutParams = lp(artSize, artSize).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(14); bottomMargin = dp(22)
            }
        }
        loadArt(song.thumb, art)
        col.addView(art)

        col.addView(text(song.title, 23f, silver, true, Gravity.CENTER, maxLines = 2))
        col.addView(text(song.artist, 15.5f, muted, gravity = Gravity.CENTER, maxLines = 1)
            .apply { setPadding(0, dp(6), 0, 0) })

        when {
            PlayerService.isLoading -> col.addView(
                text("در حال بارگذاری…", 13.5f, accent, gravity = Gravity.CENTER)
                    .apply { setPadding(0, dp(12), 0, 0) }
            )
            PlayerService.error.isNotEmpty() -> {
                col.addView(
                    text(
                        "پخش نشد؛ اینترنت یا VPN را بررسی کن.",
                        13.5f, danger, gravity = Gravity.CENTER
                    ).apply { setPadding(0, dp(12), 0, dp(10)) }
                )
                val retry = primaryButton("تلاش دوباره") { retryCurrent() }
                col.addView(retry, lp(wrap, wrap).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                })
            }
        }

        // Seek row stays LTR.
        val seekRow = hBox().apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(0, dp(20), 0, dp(4))
        }
        val posLabel = text("0:00", 12.5f, muted).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val bar = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(stroke)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: SeekBar?) { sheetSeeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    sheetSeeking = false
                    val dur = PlayerService.durationMsStatic()
                    if (dur > 0 && sb != null) {
                        serviceAction(PlayerService.ACTION_SEEK, sb.progress * dur / 1000)
                    }
                }
            })
        }
        sheetSeek = bar
        sheetTime = posLabel
        val durLabel = text(fmt(PlayerService.durationMsStatic()), 12.5f, muted).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        seekRow.addView(posLabel)
        seekRow.addView(bar, lp(0, wrap, 1f))
        seekRow.addView(durLabel)
        col.addView(seekRow)

        // Main controls stay LTR.
        val controls = hBox().apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(6))
        }
        controls.addView(iconBtn(Icon.PREV, silver, 64, 36) {
            serviceAction(PlayerService.ACTION_PREV)
        })
        val playCircle = FrameLayout(this).apply {
            background = gradient("#2DD4BF", "#0E7C6F", 100)
            layoutParams = lp(dp(78), dp(78)).apply {
                marginStart = dp(18); marginEnd = dp(18)
            }
            isClickable = true
            setOnClickListener {
                if (PlayerService.error.isNotEmpty()) retryCurrent()
                else serviceAction(PlayerService.ACTION_TOGGLE)
            }
        }
        if (PlayerService.isLoading) {
            playCircle.addView(ProgressBar(this).apply {
                indeterminateTintList = ColorStateList.valueOf(accentDark)
                layoutParams = FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
            })
        } else {
            playCircle.addView(
                IconView(if (PlayerService.isPlaying) Icon.PAUSE else Icon.PLAY, accentDark)
                    .apply {
                        layoutParams =
                            FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
                    }
            )
        }
        controls.addView(playCircle)
        controls.addView(iconBtn(Icon.NEXT, silver, 64, 36) {
            serviceAction(PlayerService.ACTION_NEXT)
        })
        col.addView(controls)

        // Secondary actions.
        val actions = hBox().apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        fun action(icon: Icon, label: String, color: Int, filled: Boolean, click: () -> Unit) {
            val cell = vBox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(18), dp(8), dp(18), dp(8))
                isClickable = true
                setOnClickListener { click() }
            }
            cell.addView(IconView(icon, color, filled).apply {
                layoutParams = lp(dp(26), dp(26)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            })
            cell.addView(text(label, 12.5f, muted, gravity = Gravity.CENTER)
                .apply { setPadding(0, dp(5), 0, 0) })
            actions.addView(cell)
        }
        val likedNow = store.isLiked(song.id)
        action(
            Icon.HEART, "علاقه‌مندی", if (likedNow) danger else silver, likedNow
        ) {
            store.toggleLike(song)
            buildSheet()
        }
        val isDownloaded = store.downloadedSong(song.id) != null
        action(
            Icon.DOWNLOAD,
            if (isDownloaded) "دانلودشده" else "دانلود",
            if (isDownloaded) accent else silver, false
        ) { downloadSong(song) }
        action(Icon.MUSIC, "متن آهنگ", silver, false) { showLyrics(song) }
        col.addView(actions)

        val scroller = ScrollView(this)
        scroller.addView(col)
        sheetBox.addView(scroller, FrameLayout.LayoutParams(match, match))
    }

    private fun startTicker() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val dur = PlayerService.durationMsStatic()
                val pos = PlayerService.positionMsStatic()
                if (dur > 0) {
                    miniProgress?.progress = pos * 1000 / dur
                    if (!sheetSeeking) sheetSeek?.progress = pos * 1000 / dur
                }
                sheetTime?.text = fmt(pos)
                handler.postDelayed(this, 500)
            }
        }, 500)
    }

    private fun fmt(ms: Int): String {
        if (ms <= 0) return "0:00"
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
