package com.example.music

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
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
fun NowPlayingScreen(player: Player, onClose: () -> Unit, onEdit: () -> Unit) {
    val track = player.current ?: return
    BackHandler { onClose() }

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
                TextButton(onClick = onClose) { Text("⌄ Свернуть") }
                TextButton(onClick = onEdit) { Text("✎") }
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
        }
    }
}

fun trackUri(id: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

// Полоса перемотки текущего трека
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
    Slider(
        value = (dragged ?: position.toFloat()).coerceIn(0f, max),
        onValueChange = { dragged = it },
        onValueChangeFinished = {
            dragged?.let {
                position = it.toLong()
                player.seekTo(position)
            }
            dragged = null
        },
        valueRange = 0f..max
    )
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