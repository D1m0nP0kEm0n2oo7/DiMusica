package com.example.music

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

// Копирует «Альбом - Исполнитель»
fun copyAlbumName(context: Context, album: Album) {
    val text = if (album.artist == "Разные исполнители") album.title
    else "${album.title} - ${album.artist}"
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Альбом", text))
    // с Android 13 система сама показывает, что текст скопирован
    if (Build.VERSION.SDK_INT < 33) {
        Toast.makeText(context, "Скопировано: $text", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumList(
    albums: List<Album>,
    state: LazyListState,
    sort: SortMode,
    onOpen: (Album) -> Unit
) {
    val context = LocalContext.current
    val sorted = remember(albums, sort) {
        val all = albums.sortedByAlphabet { it.title }
        when (sort) {
            SortMode.NAME -> all
            SortMode.ADDED -> all.sortedByDescending { album -> album.tracks.maxOf { it.added } }
            SortMode.LISTENED -> {
                val time = loadListened(context)
                all.sortedByDescending { album -> album.tracks.sumOf { time[it.id] ?: 0L } }
            }
        }
    }
    val rows = remember(sorted, sort) { sorted.withLetters(sort == SortMode.NAME) { it.title } }
    val names = remember(rows) { rows.map { it.letter.toString() } }
    IndexedList(names, state, sort == SortMode.NAME) { modifier ->
        LazyColumn(state = state, modifier = modifier) {
            letterItems(rows, key = { it.id }) { album ->
                ListItem(
                    leadingContent = { Cover(album.tracks.first().uri, 56.dp) },
                    headlineContent = {
                        Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = {
                        Row {
                            // длинное имя исполнителя обрезается, а время видно всегда
                            Text(
                                album.artist,
                                Modifier.weight(1f, fill = false),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(", ${formatDuration(album.tracks.sumOf { it.duration })}", maxLines = 1)
                        }
                    },
                    modifier = Modifier.combinedClickable(
                        onClick = { onOpen(album) },
                        onLongClick = { copyAlbumName(context, album) }
                    )
                )
            }
        }
    }
}

// 42:15, а если дольше часа, то 1:12:05
private fun formatDuration(millis: Long): String {
    val seconds = millis / 1000
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds % 60)
    else "%d:%02d".format(minutes, seconds % 60)
}

// Кнопка «Назад»: только стрелка
@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(AppIcons.Back, "Назад") }
}

// Строка списка: всегда одна, длинный текст обрезается многоточием
@Composable
fun OneLine(text: String, color: Color = Color.Unspecified) {
    Text(text, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

// Номер трека в колонке одной ширины, чтобы названия не сдвигались после 9
@Composable
fun TrackNumber(number: Int) {
    Text("$number", Modifier.width(32.dp), textAlign = TextAlign.Center, maxLines = 1)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(
    album: Album,
    player: Player,
    selection: Selection,
    onBack: () -> Unit,
    onEdit: (EditTarget) -> Unit,
    onReorder: () -> Unit
) {
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BackButton(onBack)
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(AppIcons.More, "Действия с альбомом") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Редактировать альбом") },
                            onClick = {
                                menu = false
                                onEdit(EditTarget(album.tracks, true))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Изменить порядок") },
                            onClick = {
                                menu = false
                                onReorder()
                            }
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Cover(
                    album.tracks.first().uri,
                    Modifier.fillMaxWidth(0.85f).aspectRatio(1f).clip(RoundedCornerShape(16.dp)),
                    1000
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    album.title,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = { copyAlbumName(context, album) }
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text(album.artist, textAlign = TextAlign.Center)
                if (album.year > 0) Text("${album.year}", textAlign = TextAlign.Center)
            }
        }
        itemsIndexed(album.tracks, key = { _, t -> t.id }) { index, track ->
            TrackRow(
                track, player, selection,
                leading = { TrackNumber(index + 1) },
                onClick = { player.play(album.tracks, index) }
            )
        }
    }
}