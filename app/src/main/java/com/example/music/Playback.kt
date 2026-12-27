package com.example.music

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player as Media3Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

// Сервис играет музыку в фоне и показывает уведомление с кнопками
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var counter: ListenCounter? = null

    override fun onCreate() {
        super.onCreate()
        val audio = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(audio, true) // пауза при звонке
            .setHandleAudioBecomingNoisy(true) // пауза, если отключили наушники
            .build()
        exo.repeatMode = Media3Player.REPEAT_MODE_ALL
        counter = ListenCounter(this, exo).also { exo.addListener(it) }

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        session = MediaSession.Builder(this, exo)
            .setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map {
                        it.buildUpon().setUri(it.requestMetadata.mediaUri).build()
                    }.toMutableList()
                )
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        counter?.stop() // дописываем время, пока плеер ещё жив
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

data class NowPlaying(val id: Long, val title: String, val artist: String)

// Строка очереди. index: место трека в плеере
data class QueueItem(val index: Int, val track: NowPlaying)

private fun MediaItem.toNowPlaying() = NowPlaying(
    mediaId.toLong(),
    mediaMetadata.title.toString(),
    mediaMetadata.artist.toString()
)

// Что играло перед редактированием: очередь, трек и место в нём
data class Resume(val ids: List<Long>, val id: Long, val position: Long)

// Через этот класс экраны управляют сервисом
class Player(context: Context) {
    var current by mutableStateOf<NowPlaying?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeat by mutableIntStateOf(Media3Player.REPEAT_MODE_ALL)
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var queueVersion by mutableIntStateOf(0) // растёт, когда меняется состав очереди
        private set

    private var controller: MediaController? = null
    private val future = MediaController.Builder(
        context,
        SessionToken(context, ComponentName(context, PlaybackService::class.java))
    ).buildAsync()

    init {
        future.addListener({
            if (!future.isCancelled) {
                val c = future.get()
                controller = c
                c.addListener(object : Media3Player.Listener {
                    override fun onEvents(player: Media3Player, events: Media3Player.Events) {
                        if (events.contains(Media3Player.EVENT_TIMELINE_CHANGED)) queueVersion++
                        sync()
                    }
                })
                sync()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun sync() {
        val c = controller ?: return
        current = c.currentMediaItem?.toNowPlaying()
        currentIndex = c.currentMediaItemIndex
        isPlaying = c.isPlaying
        shuffle = c.shuffleModeEnabled
        repeat = c.repeatMode
    }

    // Очередь в том порядке, в котором она играет, с учётом перемешивания
    fun queue(): List<QueueItem> {
        val c = controller ?: return emptyList()
        val timeline = c.currentTimeline
        val shuffled = c.shuffleModeEnabled
        return buildList {
            var i = timeline.getFirstWindowIndex(shuffled)
            while (i != C.INDEX_UNSET) {
                add(QueueItem(i, c.getMediaItemAt(i).toNowPlaying()))
                i = timeline.getNextWindowIndex(i, Media3Player.REPEAT_MODE_OFF, shuffled)
            }
        }
    }

    // Включить трек из очереди, сама очередь не меняется
    fun playAt(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0L)
        c.play()
    }

    fun snapshot(): Resume? {
        val c = controller ?: return null
        val id = c.currentMediaItem?.mediaId?.toLong() ?: return null
        val ids = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId.toLong() }
        return Resume(ids, id, c.currentPosition)
    }

    fun play(tracks: List<Track>, index: Int, position: Long = 0L) {
        val c = controller ?: return
        if (tracks[index].id == current?.id) {
            toggle()
            return
        }
        val items = tracks.map {
            MediaItem.Builder()
                .setMediaId(it.id.toString())
                .setRequestMetadata(
                    MediaItem.RequestMetadata.Builder().setMediaUri(it.uri).build()
                )
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(it.title)
                        .setArtist(it.artist)
                        .setAlbumTitle(it.album)
                        .build()
                )
                .build()
        }
        c.setMediaItems(items, index, position)
        c.prepare()
        c.play()
    }

    // shuffled: начать со случайного трека и перемешать, иначе играть с начала по порядку
    fun playRandom(tracks: List<Track>, shuffled: Boolean) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        val index = if (shuffled) {
            // по возможности не тот трек, что играет сейчас
            tracks.indices.filter { tracks[it].id != current?.id }.randomOrNull() ?: 0
        } else 0
        c.shuffleModeEnabled = shuffled
        current = null // иначе play() поставит тот же трек на паузу
        play(tracks, index)
    }

    // Позиция и длина текущего трека в миллисекундах
    val position: Long get() = controller?.currentPosition ?: 0L
    val duration: Long get() = controller?.duration?.coerceAtLeast(0L) ?: 0L

    fun seekTo(position: Long) {
        controller?.seekTo(position)
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        controller?.seekToNext()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    fun switchShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun switchRepeat() {
        controller?.let {
            it.repeatMode = if (it.repeatMode == Media3Player.REPEAT_MODE_ALL) {
                Media3Player.REPEAT_MODE_ONE
            } else {
                Media3Player.REPEAT_MODE_ALL
            }
        }
    }

    // Убираем удалённые треки из очереди
    fun remove(ids: Set<Long>) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) {
            if (c.getMediaItemAt(i).mediaId.toLong() in ids) c.removeMediaItem(i)
        }
    }

    fun stop() {
        controller?.stop()
        controller?.clearMediaItems()
    }

    fun release() {
        MediaController.releaseFuture(future)
    }
}

// Плашка внизу: нажмите на неё или потяните вверх, чтобы открыть плеер
@Composable
fun NowPlayingBar(player: Player, onOpen: () -> Unit) {
    val track = player.current ?: return
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier
            .pointerInput(Unit) {
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = { if (dragged < -40.dp.toPx()) onOpen() }
                ) { _, amount -> dragged += amount }
            }
            .clickable { onOpen() }
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Cover(trackUri(track.id), 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(track.title, maxLines = 1)
                    Text(track.artist, maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            PlayerButtons(player)
        }
    }
}

// Кнопки общие для плашки и большого экрана
@Composable
fun PlayerButtons(player: Player) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { player.switchShuffle() }) {
            if (player.shuffle) Icon(AppIcons.Shuffle, "Случайно", tint = MaterialTheme.colorScheme.primary)
            else Icon(AppIcons.InOrder, "По порядку")
        }
        IconButton(onClick = { player.previous() }) { Icon(AppIcons.Previous, "Предыдущий") }
        FilledIconButton(onClick = { player.toggle() }, modifier = Modifier.size(56.dp)) {
            if (player.isPlaying) Icon(AppIcons.Pause, "Пауза")
            else Icon(AppIcons.Play, "Играть")
        }
        IconButton(onClick = { player.next() }) { Icon(AppIcons.Next, "Следующий") }
        IconButton(onClick = { player.switchRepeat() }) {
            if (player.repeat == Media3Player.REPEAT_MODE_ONE) {
                Icon(AppIcons.RepeatOne, "Повтор трека", tint = MaterialTheme.colorScheme.primary)
            } else Icon(AppIcons.RepeatAll, "Повтор всех")
        }
    }
}