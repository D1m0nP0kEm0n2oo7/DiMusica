package com.example.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun ProfileScreen(albums: List<Album>, artists: List<Artist>, onBack: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    // то же время, что и для сортировки, поэтому прошлые прослушивания уже учтены
    val time = remember { loadListened(context) }
    fun total(tracks: List<Track>) = tracks.sumOf { time[it.id] ?: 0L }

    val track = albums.flatMap { it.tracks }.maxByOrNull { time[it.id] ?: 0L }
        ?.takeIf { (time[it.id] ?: 0L) > 0 }
    val album = albums.maxByOrNull { total(it.tracks) }?.takeIf { total(it.tracks) > 0 }
    val artist = artists.maxByOrNull { total(it.tracks) }?.takeIf { total(it.tracks) > 0 }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BackButton(onBack)
        Column(Modifier.padding(16.dp)) {
            Text("Всего прослушано", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                listenedText(time.values.sum()),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (track == null) Text("Послушайте что-нибудь, и здесь появятся любимые.", Modifier.padding(16.dp))
        track?.let { Favorite("Трек", it.title, it.artist, it, time[it.id] ?: 0L) }
        album?.let { Favorite("Альбом", it.title, it.artist, it.tracks.first(), total(it.tracks)) }
        artist?.let { Favorite("Исполнитель", it.name, null, it.tracks.first(), total(it.tracks)) }
    }
}

@Composable
private fun Favorite(kind: String, name: String, by: String?, cover: Track, millis: Long) {
    ListItem(
        leadingContent = { Cover(cover.uri, 72.dp) },
        overlineContent = { Text(kind) },
        headlineContent = { OneLine(name) },
        supportingContent = {
            OneLine(if (by == null) listenedText(millis) else "$by, ${listenedText(millis)}")
        }
    )
}

private fun listenedText(millis: Long): String {
    val minutes = millis / 60_000
    return if (minutes >= 60) "${minutes / 60} ч ${minutes % 60} мин" else "$minutes мин"
}