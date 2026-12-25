package com.example.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

// Готовые обложки держим в памяти, чтобы не читать файл при каждой прокрутке.
// image == null значит, что обложки в файле нет: это тоже запоминаем
private class CoverEntry(val image: ImageBitmap?)

private val coverCache = object : LruCache<String, CoverEntry>(
    (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt() // восьмая часть памяти, в КБ
) {
    override fun sizeOf(key: String, value: CoverEntry) =
        value.image?.let { it.asAndroidBitmap().allocationByteCount / 1024 } ?: 1
}

fun clearCoverCache() = coverCache.evictAll()

// Не больше четырёх файлов одновременно, чтобы не мешать отрисовке
private val coverDispatcher = Dispatchers.IO.limitedParallelism(4)

// Берём обложку прямо из самого файла
private fun readCover(context: Context, uri: Uri, pixels: Int): ImageBitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.embeddedPicture?.let { bytes ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            // уменьшаем в 2, 4, 8... раз, пока картинка не меньше нужной
            val side = minOf(options.outWidth, options.outHeight)
            var sample = 1
            while (side / (sample * 2) >= pixels) sample *= 2
            options.inSampleSize = sample
            options.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?.asImageBitmap()
                ?.also { it.prepareToDraw() } // загружаем в видеопамять заранее
        }
    } catch (e: Exception) {
        null
    } finally {
        retriever.release()
    }
}

// Маленькие копии обложек лежат на диске: прочитать их намного быстрее, чем разбирать mp3.
// Дата изменения в имени: после редактирования файла обложка прочитается заново
private fun loadCover(context: Context, uri: Uri, pixels: Int): ImageBitmap? {
    val modified = try {
        context.contentResolver.query(
            uri, arrayOf(MediaStore.MediaColumns.DATE_MODIFIED), null, null, null
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }
    } catch (e: Exception) {
        null
    } ?: return readCover(context, uri, pixels)

    val dir = File(context.cacheDir, "covers").apply { mkdirs() }
    val file = File(dir, "${uri.lastPathSegment}_${pixels}_$modified")
    if (file.exists()) {
        // пустой файл означает, что обложки нет
        if (file.length() == 0L) return null
        BitmapFactory.decodeFile(file.path)?.let {
            return it.asImageBitmap().also { image -> image.prepareToDraw() }
        }
    }

    val image = readCover(context, uri, pixels)
    try {
        // пишем во временный файл, чтобы никто не прочитал недописанный
        val temp = File.createTempFile("cover", null, dir)
        if (image != null) temp.outputStream().use {
            image.asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, 90, it)
        }
        if (!temp.renameTo(file)) temp.delete()
    } catch (e: IOException) {
        // нет места на диске: просто обойдёмся без копии
    }
    return image
}

@Composable
fun Cover(uri: Uri, size: Dp) {
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    Cover(uri, Modifier.size(size), pixels)
}

// pixels: примерная ширина картинки, для большой обложки нужна побольше
@Composable
fun Cover(uri: Uri, modifier: Modifier, pixels: Int = 400) {
    val context = LocalContext.current
    val key = "$uri@$pixels"
    var image by remember(key) { mutableStateOf(coverCache.get(key)?.image) }
    LaunchedEffect(key) {
        coverCache.get(key)?.let {
            image = it.image
            return@LaunchedEffect
        }
        image = withContext(coverDispatcher) {
            loadCover(context, uri, pixels).also { coverCache.put(key, CoverEntry(it)) }
        }
    }
    val bitmap = image
    if (bitmap != null) {
        Image(bitmap, null, modifier, contentScale = ContentScale.Crop)
    } else {
        Box(
            modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) { Text("♪") }
    }
}

@Composable
fun AlbumList(albums: List<Album>, state: LazyListState, onOpen: (Album) -> Unit) {
    val sorted = remember(albums) { albums.sortedByAlphabet { it.title } }
    val names = remember(sorted) { sorted.map { it.title } }
    IndexedList(names, state) { modifier ->
        LazyColumn(state = state, modifier = modifier) {
            items(sorted, key = { it.id }) { album ->
                ListItem(
                    leadingContent = { Cover(album.tracks.first().uri, 56.dp) },
                    headlineContent = { Text(album.title) },
                    supportingContent = { Text("${album.artist}, треков: ${album.tracks.size}") },
                    modifier = Modifier.clickable { onOpen(album) }
                )
            }
        }
    }
}

@Composable
fun AlbumScreen(
    album: Album,
    player: Player,
    selection: Selection,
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
            TrackRow(
                track, player, selection,
                leading = { Text("${index + 1}") },
                onClick = { player.play(album.tracks, index) }
            )
        }
    }
}