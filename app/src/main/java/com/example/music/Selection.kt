package com.example.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Какие треки выделены. Пусто значит обычный режим
class Selection {
    var ids by mutableStateOf(emptySet<Long>())
        private set
    val active get() = ids.isNotEmpty()

    fun toggle(id: Long) {
        ids = if (id in ids) ids - id else ids + id
    }

    fun selectAll(tracks: List<Track>) {
        ids = tracks.map { it.id }.toSet()
    }

    fun clear() {
        ids = emptySet()
    }
}

@Composable
fun SelectionTopBar(selection: Selection, visible: List<Track>) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { selection.clear() }) { Icon(AppIcons.Close, "Отменить выбор") }
            Text("Выбрано: ${selection.ids.size}", Modifier.weight(1f))
            IconButton(onClick = { selection.selectAll(visible) }) { Icon(AppIcons.SelectAll, "Выбрать все") }
        }
    }
}

// Сюда потом можно добавить другие действия
@Composable
fun SelectionBottomBar(
    playlists: List<Playlist>,
    onDelete: () -> Unit,
    onAlbum: () -> Unit,
    onNewPlaylist: () -> Unit,
    onAddTo: (Playlist) -> Unit,
    onRemove: (() -> Unit)? // есть только внутри плейлиста
) {
    var menu by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (onRemove != null) {
                FilledIconButton(onClick = onRemove) { Icon(AppIcons.PlaylistRemove, "Убрать из плейлиста") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton(onClick = onDelete) { Icon(AppIcons.Delete, "Удалить") }
                IconButton(onClick = onAlbum) { Icon(AppIcons.Album, "В альбом") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(AppIcons.PlaylistAdd, "В плейлист") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("+ Новый плейлист") },
                            onClick = {
                                menu = false
                                onNewPlaylist()
                            }
                        )
                        playlists.forEach { playlist ->
                            DropdownMenuItem(
                                text = { Text(playlist.name) },
                                onClick = {
                                    menu = false
                                    onAddTo(playlist)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}