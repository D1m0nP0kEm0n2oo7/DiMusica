package com.example.music

import android.content.Context
import android.graphics.BitmapFactory
import android.util.AtomicFile
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File

data class Playlist(val id: Long, val name: String, val trackIds: List<Long>)

// Плейлисты храним в самом приложении, файлы музыки не меняются
private fun playlistFile(context: Context) = AtomicFile(File(context.filesDir, "playlists.json"))

private fun coverFile(context: Context, id: Long) = File(context.filesDir, "playlist_$id.jpg")

fun loadPlaylists(context: Context): List<Playlist> {
    val file = playlistFile(context)
    if (!file.baseFile.exists()) return emptyList()
    val array = JSONArray(String(file.readFully()))
    return (0 until array.length()).map { i ->
        val item = array.getJSONObject(i)
        val ids = item.getJSONArray("tracks")
        Playlist(item.getLong("id"), item.getString("name"),
            (0 until ids.length()).map { ids.getLong(it) })
    }
}

fun savePlaylists(context: Context, playlists: List<Playlist>) {
    val array = JSONArray()
    playlists.forEach {
        array.put(JSONObject().put("id", it.id).put("name", it.name)
            .put("tracks", JSONArray(it.trackIds)))
    }
    val file = playlistFile(context)
    val out = file.startWrite()
    try {
        out.write(array.toString().toByteArray())
        file.finishWrite(out)
    } catch (e: Exception) {
        file.failWrite(out)
        throw e
    }
}

fun saveCover(context: Context, id: Long, bytes: ByteArray) = coverFile(context, id).writeBytes(bytes)

fun deleteCover(context: Context, id: Long) {
    coverFile(context, id).delete()
}

// Своя обложка, а если её нет, то обложка первого трека
@Composable
private fun PlaylistCover(playlist: Playlist, tracks: List<Track>, modifier: Modifier, pixels: Int = 400) {
    val context = LocalContext.current
    val image = remember(playlist.id) {
        BitmapFactory.decodeFile(coverFile(context, playlist.id).path)?.asImageBitmap()
    }
    when {
        image != null -> Image(image, null, modifier, contentScale = ContentScale.Crop)
        tracks.isNotEmpty() -> Cover(tracks.first().uri, modifier, pixels)
        else -> Box(modifier, contentAlignment = Alignment.Center) { Text("♪") }
    }
}

@Composable
fun PlaylistList(
    playlists: List<Playlist>,
    byId: Map<Long, Track>,
    state: LazyListState,
    sort: SortMode,
    onOpen: (Playlist) -> Unit
) {
    // id плейлиста это время его создания
    val context = LocalContext.current
    val sorted = remember(playlists, sort) {
        val all = playlists.sortedByAlphabet { it.name }
        when (sort) {
            SortMode.NAME -> all
            SortMode.ADDED -> all.sortedByDescending { it.id }
            SortMode.LISTENED -> {
                val time = loadListened(context)
                all.sortedByDescending { list -> list.trackIds.sumOf { time[it] ?: 0L } }
            }
        }
    }
    if (playlists.isEmpty()) {
        Text("Плейлистов пока нет. Выделите треки и нажмите «В плейлист».", Modifier.padding(16.dp))
    }
    val rows = remember(sorted, sort) { sorted.withLetters(sort == SortMode.NAME) { it.name } }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        letterItems(rows, key = { it.id }) { playlist ->
            val tracks = playlist.trackIds.mapNotNull { byId[it] }
            ListItem(
                leadingContent = { PlaylistCover(playlist, tracks, Modifier.size(56.dp)) },
                headlineContent = { OneLine(playlist.name) },
                supportingContent = { OneLine("Треков: ${tracks.size}") },
                modifier = Modifier.clickable { onOpen(playlist) }
            )
        }
    }
}

@Composable
fun PlaylistScreen(
    playlist: Playlist,
    tracks: List<Track>,
    player: Player,
    selection: Selection,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onReorder: () -> Unit,
    onDelete: () -> Unit
) {
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Удалить плейлист?") },
            text = { Text("Сами треки останутся на устройстве.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } }
        )
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BackButton(onBack)
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(AppIcons.More, "Действия с плейлистом") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Редактировать плейлист") },
                            onClick = { menu = false; onEdit() }
                        )
                        DropdownMenuItem(
                            text = { Text("Изменить порядок") },
                            onClick = { menu = false; onReorder() }
                        )
                        DropdownMenuItem(
                            text = { Text("Удалить плейлист") },
                            onClick = { menu = false; confirm = true }
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PlaylistCover(
                    playlist, tracks,
                    Modifier.fillMaxWidth(0.85f).aspectRatio(1f).clip(RoundedCornerShape(16.dp)),
                    1000
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text("Треков: ${tracks.size}", textAlign = TextAlign.Center)
            }
        }
        itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
            TrackRow(
                track, player, selection,
                leading = { TrackNumber(index + 1) },
                onClick = { player.play(tracks, index) }
            )
        }
    }
}

@Composable
fun PlaylistEditorScreen(
    playlist: Playlist?, // null, если плейлист новый
    tracks: List<Track>,
    onCancel: () -> Unit,
    onSave: (String, ByteArray?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(playlist?.name ?: "") }
    var cover by remember { mutableStateOf<ByteArray?>(null) }
    BackHandler { onCancel() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            cover = withContext(Dispatchers.IO) { readPicture(context, uri) }
        }
    }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(if (playlist == null) "Новый плейлист" else "Редактирование плейлиста", style = MaterialTheme.typography.headlineSmall)
        val picked = remember(cover) {
            cover?.let { BitmapFactory.decodeByteArray(it, 0, it.size).asImageBitmap() }
        }
        if (picked != null) Image(picked, null, Modifier.size(180.dp))
        else if (playlist != null) PlaylistCover(playlist, tracks, Modifier.size(180.dp))
        OutlinedButton(onClick = { picker.launch("image/*") }) { Text("Выбрать обложку") }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(),
            label = { Text("Название") })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), cover) }) {
                Text(if (playlist == null) "Создать" else "Сохранить")
            }
            TextButton(onClick = onCancel) { Text("Отмена") }
        }
    }
}

@Composable
fun ReorderPlaylistScreen(
    initial: List<Track>,
    onCancel: () -> Unit,
    onSave: (List<Long>) -> Unit
) {
    var tracks by remember { mutableStateOf(initial) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        tracks = tracks.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }
    BackHandler { onCancel() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onSave(tracks.map { it.id }) }) { Text("Сохранить порядок") }
            TextButton(onClick = onCancel) { Text("Отмена") }
        }
        Text("Перетаскивайте треки за значок ☰", Modifier.padding(horizontal = 16.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                ReorderableItem(reorderState, key = track.id) { dragging ->
                    ListItem(
                        leadingContent = { TrackNumber(index + 1) },
                        headlineContent = { OneLine(track.title) },
                        supportingContent = { OneLine(track.artist) },
                        tonalElevation = if (dragging) 6.dp else 0.dp,
                        trailingContent = {
                            IconButton(onClick = {}, modifier = Modifier.draggableHandle()) {
                                Text("☰")
                            }
                        }
                    )
                }
            }
        }
    }
}