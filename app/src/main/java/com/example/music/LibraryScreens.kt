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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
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
            // от старых к новым, альбомы без года в конце
            }.sortedBy { if (it.year > 0) it.year * 100 + it.month else Int.MAX_VALUE }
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
            OneLine(
                track.title,
                color = if (track.id == player.current?.id) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        },
        supportingContent = { OneLine(track.artist) },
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
    selection: Selection,
    sort: SortMode
) {
    val context = LocalContext.current
    val tracks = remember(albums, sort) {
        val all = albums.flatMap { it.tracks }.sortedByAlphabet { it.title }
        when (sort) {
            SortMode.NAME -> all
            SortMode.ADDED -> all.sortedByDescending { it.added }
            SortMode.LISTENED -> {
                val time = loadListened(context)
                all.sortedByDescending { time[it.id] ?: 0L }
            }
        }
    }
    val rows = remember(tracks, sort) { tracks.withLetters(sort == SortMode.NAME) { it.title } }
    val names = remember(rows) { rows.map { it.letter.toString() } }
    IndexedList(names, state, sort == SortMode.NAME) { modifier ->
        LazyColumn(state = state, modifier = modifier) {
            letterItems(rows, key = { it.id }) { track ->
                TrackRow(
                    track, player, selection,
                    leading = { Cover(track.uri, 48.dp) },
                    onClick = { player.play(tracks, tracks.indexOf(track)) }
                )
            }
        }
    }
}

@Composable
fun ArtistList(
    artists: List<Artist>,
    state: LazyListState,
    sort: SortMode,
    onOpen: (Artist) -> Unit
) {
    // по дате: сначала те, у кого есть самые новые треки
    val context = LocalContext.current
    val sorted = remember(artists, sort) {
        val all = artists.sortedByAlphabet { it.name }
        when (sort) {
            SortMode.NAME -> all
            SortMode.ADDED -> all.sortedByDescending { artist -> artist.tracks.maxOf { it.added } }
            SortMode.LISTENED -> {
                val time = loadListened(context)
                all.sortedByDescending { artist -> artist.tracks.sumOf { time[it.id] ?: 0L } }
            }
        }
    }
    val rows = remember(sorted, sort) { sorted.withLetters(sort == SortMode.NAME) { it.name } }
    val names = remember(rows) { rows.map { it.letter.toString() } }
    IndexedList(names, state, sort == SortMode.NAME) { modifier ->
        LazyColumn(state = state, modifier = modifier) {
            letterItems(rows, key = { it.key }) { artist ->
                ListItem(
                    leadingContent = { Cover(artist.tracks.first().uri, 56.dp) },
                    headlineContent = { OneLine(artist.name) },
                    supportingContent = {
                        OneLine("Альбомов: ${artist.albums.size}, треков: ${artist.tracks.size}")
                    },
                    modifier = Modifier.clickable { onOpen(artist) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistScreen(
    artist: Artist,
    player: Player,
    selection: Selection,
    state: LazyListState,
    expanded: Set<Long>, // id развёрнутых альбомов
    onToggle: (Long) -> Unit,
    onBack: () -> Unit,
    onOpenAlbum: (Album) -> Unit
) {
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        item {
            BackButton(onBack)
            Text(
                artist.name,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(16.dp)
            )
        }
        artist.albums.forEach { album ->
            val open = album.id in expanded
            item(key = "album-${album.id}") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { onOpenAlbum(album) },
                            onLongClick = { copyAlbumName(context, album) }
                        )
                        .padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Cover(album.tracks.first().uri, 96.dp)
                    // название занимает всё место до стрелки
                    Column(Modifier.weight(1f)) {
                        Text(
                            album.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (album.year > 0) Text(
                            "${album.year}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onToggle(album.id) }) {
                        Icon(
                            AppIcons.Collapse,
                            if (open) "Свернуть альбом" else "Развернуть альбом",
                            // у развёрнутого альбома стрелка смотрит вверх
                            modifier = Modifier.rotate(if (open) 180f else 0f)
                        )
                    }
                }
            }
            if (open) itemsIndexed(album.tracks, key = { _, t -> t.id }) { index, track ->
                TrackRow(
                    track, player, selection,
                    leading = { TrackNumber(index + 1) },
                    // играем всё у исполнителя, начиная с выбранного трека
                    onClick = { player.play(artist.tracks, artist.tracks.indexOf(track)) }
                )
            }
        }
    }
}