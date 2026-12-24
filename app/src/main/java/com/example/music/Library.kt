package com.example.music

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val albumId: Long,
    val album: String,
    val number: Int,
    val uri: Uri
)

data class Album(val id: Long, val title: String, val artist: String, val tracks: List<Track>)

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
    context.contentResolver.query(
        collection, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null
    )?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            if (c.columnCount > 6) {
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
                    uri = ContentUris.withAppendedId(collection, id)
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