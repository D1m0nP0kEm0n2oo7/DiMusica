package com.example.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// albums: только альбомы этого исполнителя и только с его треками
data class Artist(val key: String, val name: String, val albums: List<Album>) {
    val tracks = albums.flatMap { it.tracks }
}

private fun artistKey(track: Track) = track.artist.trim().lowercase()

fun groupArtists(albums: List<Album>): List<Artist> =
    albums.flatMap { it.tracks }.groupBy(::artistKey).map { (key, own) ->
        Artist(
            key = key,
            name = own.first().artist.trim(),
            albums = albums.mapNotNull { album ->
                val tracks = album.tracks.filter { artistKey(it) == key }
                if (tracks.isEmpty()) null else album.copy(tracks = tracks)
            }
        )
    }.sortedBy { it.key }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    player: Player,
    selection: Selection,
    leading: @Composable () -> Unit,
    onClick: () -> Unit
) {
    ListItem(
        leadingContent = {
            if (selection.active) Checkbox(checked = track.id in selection.ids, onCheckedChange = null)
            else leading()
        },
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
        modifier = Modifier.combinedClickable(
            onClick = { if (selection.active) selection.toggle(track.id) else onClick() },
            onLongClick = { selection.toggle(track.id) }
        )
    )
}

@Composable
fun TrackList(
    albums: List<Album>,
    state: LazyListState,
    player: Player,
    selection: Selection
) {
    val tracks = remember(albums) {
        albums.flatMap { it.tracks }.sortedByAlphabet { it.title }
    }
    val names = remember(tracks) { tracks.map { it.title } }
    IndexedList(names, state) { modifier ->
        LazyColumn(state = state, modifier = modifier) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                TrackRow(
                    track, player, selection,
                    leading = { Cover(track.uri, 48.dp) },
                    onClick = { player.play(tracks, index) }
                )
            }
        }
    }
}

@Composable
fun ArtistList(artists: List<Artist>, state: LazyListState, onOpen: (Artist) -> Unit) {
    val sorted = remember(artists) { artists.sortedByAlphabet { it.name } }
    val names = remember(sorted) { sorted.map { it.name } }
    IndexedList(names, state) { modifier ->
        LazyColumn(state = state, modifier = modifier) {
            items(sorted, key = { it.key }) { artist ->
                ListItem(
                    leadingContent = { Cover(artist.tracks.first().uri, 56.dp) },
                    headlineContent = { Text(artist.name) },
                    supportingContent = {
                        Text("Альбомов: ${artist.albums.size}, треков: ${artist.tracks.size}")
                    },
                    modifier = Modifier.clickable { onOpen(artist) }
                )
            }
        }
    }
}

@Composable
fun ArtistScreen(
    artist: Artist,
    player: Player,
    selection: Selection,
    onBack: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TextButton(onClick = onBack) { Text("← Исполнители") }
            Text(
                artist.name,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(16.dp)
            )
        }
        artist.albums.forEach { album ->
            item(key = "album-${album.id}") {
                Row(
                    Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Cover(album.tracks.first().uri, 72.dp)
                    Text(album.title, style = MaterialTheme.typography.titleLarge)
                }
            }
            itemsIndexed(album.tracks, key = { _, t -> t.id }) { index, track ->
                TrackRow(
                    track, player, selection,
                    leading = { Text("${index + 1}") },
                    // играем всё у исполнителя, начиная с выбранного трека
                    onClick = { player.play(artist.tracks, artist.tracks.indexOf(track)) }
                )
            }
        }
    }
}