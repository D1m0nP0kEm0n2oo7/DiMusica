package com.example.music

import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val albumId: Long,
    val album: String,
    val number: Int,
    val uri: Uri,
    val duration: Long, // в миллисекундах
    val added: Long // когда файл появился на устройстве, в секундах
)

data class Album(val id: Long, val title: String, val artist: String, val tracks: List<Track>)

// Просим Android поискать новые файлы в папках «Музыка» и «Загрузки».
// Ждём не дольше 10 секунд, чтобы обновление не зависло
suspend fun scanMusic(context: Context) {
    val paths = listOf(Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DOWNLOADS)
        .map { Environment.getExternalStoragePublicDirectory(it).path }
        .toTypedArray()
    val left = AtomicInteger(paths.size)
    withTimeoutOrNull(10_000) {
        suspendCancellableCoroutine<Unit> { done ->
            MediaScannerConnection.scanFile(context, paths, null) { _, _ ->
                if (left.decrementAndGet() == 0) done.resume(Unit)
            }
        }
    }
}

fun loadAlbums(context: Context): List<Album> {
    val tracks = mutableListOf<Track>()
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val albumArtists = mutableMapOf<Long, String>()
    var columns = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.TRACK
    )
    // Поле «исполнитель альбома» доступно с Android 11
    if (Build.VERSION.SDK_INT >= 30) columns += MediaStore.Audio.Media.ALBUM_ARTIST
    columns += MediaStore.Audio.Media.DURATION
    columns += MediaStore.Audio.Media.DATE_ADDED
    context.contentResolver.query(
        collection, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null
    )?.use { c ->
        val durationColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val addedColumn = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        while (c.moveToNext()) {
            val id = c.getLong(0)
            if (Build.VERSION.SDK_INT >= 30) {
                c.getString(6)?.takeIf { it.isNotBlank() }?.let { albumArtists[id] = it }
            }
            tracks.add(
                Track(
                    id = id,
                    title = c.getString(1) ?: "Без названия",
                    artist = c.getString(2) ?: "Неизвестный исполнитель",
                    albumId = c.getLong(3),
                    album = c.getString(4) ?: "Неизвестный альбом",
                    number = c.getInt(5),
                    uri = ContentUris.withAppendedId(collection, id),
                    duration = c.getLong(durationColumn),
                    added = c.getLong(addedColumn)
                )
            )
        }
    }
    // Сначала группы Android, затем склеиваем те, где совпадают название и исполнитель
    val merged = tracks.groupBy { it.albumId }.values.groupBy { list ->
        val artist = list.firstNotNullOfOrNull { albumArtists[it.id] }
            ?: list.map { it.artist }.distinct().singleOrNull()
            ?: "разные ${list.first().albumId}"
        list.first().album.trim().lowercase() to artist.trim().lowercase()
    }
    return merged.values.map { groups ->
        val list = groups.flatten()
        val artist = list.firstNotNullOfOrNull { albumArtists[it.id] }
            ?: list.map { it.artist }.distinct().singleOrNull()
            ?: "Разные исполнители"
        Album(
            id = list.first().albumId,
            title = list.first().album,
            artist = artist,
            tracks = list.sortedWith(compareBy<Track> { it.number }.thenBy { it.title })
        )
    }.sortedBy { it.title.lowercase() }
}