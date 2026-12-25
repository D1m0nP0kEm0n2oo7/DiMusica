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
            TextButton(onClick = { selection.clear() }) { Text("✕") }
            Text("Выбрано: ${selection.ids.size}", Modifier.weight(1f))
            TextButton(onClick = { selection.selectAll(visible) }) { Text("Выбрать все") }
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
                Button(onClick = onRemove) { Text("Убрать из плейлиста") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = onDelete) { Text("Удалить") }
                TextButton(onClick = onAlbum) { Text("В альбом") }
                Box {
                    TextButton(onClick = { menu = true }) { Text("В плейлист") }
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