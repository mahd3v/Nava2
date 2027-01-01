package com.nava.music2.beta

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import java.io.File
import java.net.URL
import kotlin.concurrent.thread

/**
 * Background playback service: MediaPlayer + MediaSession + notification.
 * Queue state lives in the companion so the activity can render it.
 */
class PlayerService : Service() {

    companion object {
        const val ACTION_PLAY_QUEUE = "com.nava.music2.beta.PLAY_QUEUE"
        const val ACTION_TOGGLE = "com.nava.music2.beta.TOGGLE"
        const val ACTION_NEXT = "com.nava.music2.beta.NEXT"
        const val ACTION_PREV = "com.nava.music2.beta.PREV"
        const val ACTION_SEEK = "com.nava.music2.beta.SEEK"
        const val ACTION_STOP = "com.nava.music2.beta.STOP"

        var queue: List<Song> = emptyList()
        var index: Int = -1
        var isPlaying: Boolean = false
        var isLoading: Boolean = false
        var error: String = ""
        var listener: (() -> Unit)? = null

        var instance: PlayerService? = null
        fun positionMsStatic(): Int = instance?.positionMs() ?: 0
        fun durationMsStatic(): Int = instance?.durationMs() ?: 0
        fun current(): Song? = queue.getOrNull(index)
        fun notifyUi() { listener?.invoke() }
    }

    private var player: MediaPlayer? = null
    private lateinit var session: MediaSession
    private var artwork: Bitmap? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("playback", "پخش موسیقی", NotificationManager.IMPORTANCE_LOW)
        )
        session = MediaSession(this, "Nava2")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = toggle(forcePlay = true)
            override fun onPause() = toggle(forcePlay = false)
            override fun onSkipToNext() = step(1)
            override fun onSkipToPrevious() = step(-1)
            override fun onSeekTo(pos: Long) { player?.seekTo(pos.toInt()) }
            override fun onStop() = stopAll()
        })
        session.isActive = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_QUEUE -> {
                val songsJson = intent.getStringExtra("queue") ?: "[]"
                val arr = org.json.JSONArray(songsJson)
                queue = (0 until arr.length()).mapNotNull {
                    arr.optJSONObject(it)?.let { o -> Song.fromJson(o) }
                }
                index = intent.getIntExtra("index", 0)
                playCurrent()
            }
            ACTION_TOGGLE -> toggle()
            ACTION_NEXT -> step(1)
            ACTION_PREV -> step(-1)
            ACTION_SEEK -> player?.seekTo(intent.getIntExtra("pos", 0))
            ACTION_STOP -> stopAll()
        }
        return START_STICKY
    }

    private fun playCurrent() {
        val song = current() ?: return
        error = ""
        isLoading = true
        isPlaying = false
        notifyUi()
        startForeground(1, buildNotification())
        thread {
            try {
                val store = Store(this)
                val downloaded = store.downloadedSong(song.id)
                val source = when {
                    song.localPath.isNotEmpty() && File(song.localPath).exists() -> song.localPath
                    downloaded != null && File(downloaded.localPath).exists() -> downloaded.localPath
                    else -> InnerTube.audioStreamUrl(song.id)
                }
                store.addHistory(song)
                artwork = try {
                    if (song.thumb.isNotEmpty())
                        BitmapFactory.decodeStream(URL(song.thumb).openStream()) else null
                } catch (e: Exception) { null }
                runOnMain {
                    player?.release()
                    player = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        setDataSource(source)
                        setOnPreparedListener {
                            isLoading = false
                            PlayerService.isPlaying = true
                            it.start()
                            updateSession()
                            startForeground(1, buildNotification())
                            notifyUi()
                        }
                        setOnCompletionListener { step(1) }
                        setOnErrorListener { _, _, _ ->
                            isLoading = false
                            PlayerService.isPlaying = false
                            error = "پخش این آهنگ ممکن نشد"
                            updateSession()
                            notifyUi()
                            true
                        }
                        prepareAsync()
                    }
                }
            } catch (e: Exception) {
                runOnMain {
                    isLoading = false
                    isPlaying = false
                    error = e.message ?: "پخش ممکن نشد؛ اینترنت یا VPN را بررسی کن"
                    updateSession()
                    startForeground(1, buildNotification())
                    notifyUi()
                }
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        android.os.Handler(mainLooper).post(block)
    }

    private fun toggle(forcePlay: Boolean? = null) {
        val p = player ?: run { if (current() != null) playCurrent(); return }
        val shouldPlay = forcePlay ?: !p.isPlaying
        if (shouldPlay) p.start() else p.pause()
        isPlaying = p.isPlaying
        updateSession()
        startForeground(1, buildNotification())
        notifyUi()
    }

    private fun step(delta: Int) {
        if (queue.isEmpty()) return
        val next = index + delta
        if (next !in queue.indices) {
            isPlaying = false
            player?.pause()
            updateSession()
            notifyUi()
            return
        }
        index = next
        playCurrent()
    }

    private fun stopAll() {
        player?.release()
        player = null
        isPlaying = false
        isLoading = false
        session.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        notifyUi()
        stopSelf()
    }

    fun positionMs(): Int = try { player?.currentPosition ?: 0 } catch (e: Exception) { 0 }
    fun durationMs(): Int = try { player?.duration ?: 0 } catch (e: Exception) { 0 }

    private fun updateSession() {
        val song = current()
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, song?.title ?: "نوا ۲")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, song?.artist ?: "")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs().toLong())
                .apply { artwork?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                .build()
        )
        val state = when {
            isLoading -> PlaybackState.STATE_BUFFERING
            isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(state, positionMs().toLong(), 1f)
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
                )
                .build()
        )
    }

    private fun actionIntent(action: String, code: Int): PendingIntent {
        val intent = Intent(this, PlayerService::class.java).setAction(action)
        return PendingIntent.getService(
            this, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val song = current()
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, "playback")
            .setContentTitle(song?.title ?: "نوا ۲")
            .setContentText(
                when {
                    isLoading -> "در حال بارگذاری…"
                    error.isNotEmpty() -> error
                    else -> song?.artist ?: ""
                }
            )
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous, "قبلی", actionIntent(ACTION_PREV, 1)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    if (isPlaying) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play,
                    if (isPlaying) "توقف" else "پخش", actionIntent(ACTION_TOGGLE, 2)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next, "بعدی", actionIntent(ACTION_NEXT, 3)
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        artwork?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        player?.release()
        session.release()
        super.onDestroy()
    }
}
