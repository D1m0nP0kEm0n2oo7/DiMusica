package com.example.music

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player as Media3Player

// Сколько миллисекунд реально прослушан каждый трек: id трека -> время
private fun listenedPrefs(context: Context) =
    context.getSharedPreferences("listened", Context.MODE_PRIVATE)

fun loadListened(context: Context): Map<Long, Long> =
    listenedPrefs(context).all.entries.associate { it.key.toLong() to it.value as Long }

private const val HISTORY_SIZE = 200

fun historyPrefs(context: Context) =
    context.getSharedPreferences("history", Context.MODE_PRIVATE)

// id треков, последние сверху
fun loadHistory(context: Context): List<Long> =
    historyPrefs(context).getString("ids", "").orEmpty()
        .split(",").mapNotNull { it.toLongOrNull() }

private fun addToHistory(context: Context, id: Long) {
    val ids = (listOf(id) + loadHistory(context)).take(HISTORY_SIZE)
    historyPrefs(context).edit().putString("ids", ids.joinToString(",")).apply()
}

// Считает время, пока музыка играет. Пауза и перемотка не считаются
class ListenCounter(private val context: Context, private val player: Media3Player) : Media3Player.Listener {
    private val prefs = listenedPrefs(context)
    private val handler = Handler(Looper.getMainLooper())
    private var id: String? = null // какой трек сейчас считаем
    private var since = 0L // с какого момента, 0 если не играет
    private var logged: String? = null // что уже записано в историю

    // Во время долгого трека сохраняем каждые 10 секунд, чтобы время не пропало
    private val tick = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 10_000)
        }
    }

    init {
        handler.postDelayed(tick, 10_000)
    }

    // Трек начался заново (повтор или следующий): в историю его нужно записать снова
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (reason != Media3Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) logged = null
    }

    override fun onEvents(player: Media3Player, events: Media3Player.Events) = update()

    // Записываем прошедшее время и запоминаем, что играет теперь
    private fun update() {
        val now = SystemClock.elapsedRealtime()
        val old = id
        if (since != 0L && old != null) {
            prefs.edit().putLong(old, prefs.getLong(old, 0L) + now - since).apply()
        }
        id = player.currentMediaItem?.mediaId
        since = if (player.isPlaying) now else 0L
        val current = id
        // пауза и продолжение того же трека вторую запись не создают
        if (player.isPlaying && current != null && current != logged) {
            logged = current
            current.toLongOrNull()?.let { addToHistory(context, it) }
        }
    }

    fun stop() {
        update()
        handler.removeCallbacks(tick)
    }
}