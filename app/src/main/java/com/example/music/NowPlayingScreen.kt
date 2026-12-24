package com.example.music

import android.content.ContentUris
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

    var position by remember(track.id) { mutableLongStateOf(player.position) }
    var duration by remember(track.id) { mutableLongStateOf(player.duration) }
    var dragged by remember(track.id) { mutableStateOf<Float?>(null) } // пока тянут ползунок
    LaunchedEffect(track.id) {
        while (true) {
            position = player.position
            duration = player.duration
            delay(500)
        }
    }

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
                val uri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.id
                )
                Cover(uri, Modifier.aspectRatio(1f).clip(RoundedCornerShape(16.dp)), 1000)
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(dragged?.toLong() ?: position))
                Text(formatTime(duration))
            }
            Spacer(Modifier.height(16.dp))
            PlayerButtons(player)
        }
    }
}

private fun formatTime(millis: Long): String {
    val seconds = millis / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}