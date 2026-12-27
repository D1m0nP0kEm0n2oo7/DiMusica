package com.example.music

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun NowPlayingScreen(
    player: Player,
    playlists: List<Playlist>,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onNewPlaylist: () -> Unit,
    onAddTo: (Playlist) -> Unit
) {
    val track = player.current ?: return
    BackHandler { onClose() }
    var showQueue by remember { mutableStateOf(false) }
    if (showQueue) QueueSheet(player) { showQueue = false }

    // Surface не пропускает нажатия к списку под ним
    Surface(
        Modifier.fillMaxSize().pointerInput(Unit) {
            var swipe = 0f
            detectVerticalDragGestures(
                onDragStart = { swipe = 0f },
                onDragEnd = { if (swipe > 100.dp.toPx()) onClose() }
            ) { _, amount -> swipe += amount }
        }
    ) {
        Column(
            Modifier.statusBarsPadding().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = onClose) { Icon(AppIcons.Collapse, "Свернуть") }
                TrackMenu(playlists, onEdit, onDelete, onNewPlaylist, onAddTo)
            }
            // Обложка занимает всё свободное место и остаётся квадратной
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Cover(trackUri(track.id), Modifier.aspectRatio(1f).clip(RoundedCornerShape(16.dp)), 1000)
            }
            Spacer(Modifier.height(24.dp))
            Text(
                track.title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.artist,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(16.dp))
            SeekBar(player, showTime = true)
            Spacer(Modifier.height(16.dp))
            PlayerButtons(player)
            // кнопка снизу заодно поднимает обложку и управление
            IconButton(onClick = { showQueue = true }) { Icon(AppIcons.Queue, "Очередь") }
        }
    }
}

// Очередь выезжает снизу и открывается на текущем треке
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(player: Player, onClose: () -> Unit) {
    val queue = remember(player.queueVersion, player.shuffle) { player.queue() }
    val state = rememberLazyListState(
        queue.indexOfFirst { it.index == player.currentIndex }.coerceAtLeast(0)
    )
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Text(
            "Очередь",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        LazyColumn(state = state) {
            items(queue, key = { it.index }) { item ->
                val color = if (item.index == player.currentIndex) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                ListItem(
                    leadingContent = { Cover(trackUri(item.track.id), 48.dp) },
                    headlineContent = { OneLine(item.track.title, color) },
                    supportingContent = { OneLine(item.track.artist) },
                    // цвет строки такой же, как у самой панели
                    colors = ListItemDefaults.colors(containerColor = BottomSheetDefaults.ContainerColor),
                    modifier = Modifier.clickable {
                        if (item.index != player.currentIndex) player.playAt(item.index)
                    }
                )
            }
        }
    }
}

// Три точки: сначала действия с треком, после «Добавить в плейлист» список плейлистов
@Composable
private fun TrackMenu(
    playlists: List<Playlist>,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onNewPlaylist: () -> Unit,
    onAddTo: (Playlist) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }

    @Composable
    fun item(text: String, action: () -> Unit) {
        DropdownMenuItem(
            text = { Text(text) },
            onClick = {
                open = false
                action()
            }
        )
    }

    Box {
        IconButton(onClick = {
            choosing = false
            open = true
        }) { Icon(AppIcons.More, "Действия с треком") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (choosing) {
                item("+ Новый плейлист", onNewPlaylist)
                playlists.forEach { playlist -> item(playlist.name) { onAddTo(playlist) } }
            } else {
                item("Редактировать", onEdit)
                item("Удалить", onDelete)
                DropdownMenuItem(
                    text = { Text("Добавить в плейлист") },
                    onClick = { choosing = true }
                )
            }
        }
    }
}

fun trackUri(id: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

// Полоса перемотки текущего трека
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeekBar(player: Player, showTime: Boolean) {
    val id = player.current?.id ?: return
    var position by remember(id) { mutableLongStateOf(player.position) }
    var duration by remember(id) { mutableLongStateOf(player.duration) }
    var dragged by remember(id) { mutableStateOf<Float?>(null) } // пока тянут ползунок
    LaunchedEffect(id) {
        while (true) {
            position = player.position
            duration = player.duration
            delay(500)
        }
    }

    val max = duration.coerceAtLeast(1L).toFloat()
    val value = (dragged ?: position.toFloat()).coerceIn(0f, max)
    val onValueChange: (Float) -> Unit = { dragged = it }
    val onFinished = {
        dragged?.let {
            position = it.toLong()
            player.seekTo(position)
        }
        dragged = null
    }
    if (showTime) {
        // На экране проигрывания: тонкая полоса и круглая ручка
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onFinished,
            valueRange = 0f..max,
            thumb = {
                Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            },
            track = {
                Box(
                    Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        Modifier.fillMaxWidth(value / max).fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        )
    } else {
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onFinished,
            valueRange = 0f..max
        )
    }
    if (showTime) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(dragged?.toLong() ?: position))
            Text(formatTime(duration))
        }
    }
}

private fun formatTime(millis: Long): String {
    val seconds = millis / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}