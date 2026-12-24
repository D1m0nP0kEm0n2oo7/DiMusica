package com.example.music

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Берём обложку прямо из самого файла
private fun readCover(context: Context, uri: Uri): ImageBitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.embeddedPicture?.let { bytes ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inSampleSize = maxOf(1, options.outWidth / 400)
            options.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }
    } catch (e: Exception) {
        null
    } finally {
        retriever.release()
    }
}

@Composable
fun Cover(uri: Uri, size: Dp) {
    val context = LocalContext.current
    var image by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        image = withContext(Dispatchers.IO) { readCover(context, uri) }
    }
    val bitmap = image
    if (bitmap != null) {
        Image(bitmap, null, Modifier.size(size), contentScale = ContentScale.Crop)
    } else {
        Box(
            Modifier.size(size).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) { Text("♪") }
    }
}

@Composable
fun AlbumList(albums: List<Album>, state: LazyListState, onOpen: (Album) -> Unit) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        items(albums, key = { it.id }) { album ->
            ListItem(
                leadingContent = { Cover(album.tracks.first().uri, 56.dp) },
                headlineContent = { Text(album.title) },
                supportingContent = { Text("${album.artist}, треков: ${album.tracks.size}") },
                modifier = Modifier.clickable { onOpen(album) }
            )
        }
    }
}

@Composable
fun AlbumScreen(
    album: Album,
    player: Player,
    onBack: () -> Unit,
    onEdit: (EditTarget) -> Unit,
    onReorder: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TextButton(onClick = onBack) { Text("← Альбомы") }
            Column(Modifier.padding(16.dp)) {
                Cover(album.tracks.first().uri, 200.dp)
                Text(album.title, style = MaterialTheme.typography.headlineSmall)
                Text(album.artist)
                OutlinedButton(onClick = { onEdit(EditTarget(album.tracks, true)) }) {
                    Text("Редактировать альбом")
                }
                OutlinedButton(onClick = onReorder) { Text("Изменить порядок") }
            }
        }
        itemsIndexed(album.tracks, key = { _, t -> t.id }) { index, track ->
            ListItem(
                leadingContent = { Text("${index + 1}") },
                headlineContent = {
                    Text(
                        track.title,
                        color = if (track.id == player.current?.id) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                },
                supportingContent = { Text(track.artist) },
                trailingContent = {
                    TextButton(onClick = { onEdit(EditTarget(listOf(track), false)) }) {
                        Text("✎")
                    }
                },
                modifier = Modifier.clickable { player.play(album.tracks, index) }
            )
        }
    }
}