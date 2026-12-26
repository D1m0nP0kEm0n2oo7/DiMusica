package com.example.music

import android.app.Activity
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun ReorderScreen(album: Album, onCancel: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf(album.tracks) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Перетаскивайте треки за значок ☰") }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        tracks = tracks.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }

    BackHandler { if (!saving) onCancel() }

    // Номера записываем всем трекам альбома, чтобы они были в одном формате
    fun changed() = tracks.withIndex().toList()

    fun save() {
        val items = changed()
        saving = true
        message = "Сохраняю…"
        scope.launch {
            val errors = withContext(Dispatchers.IO + NonCancellable) {
                val failed = items.mapNotNull { (i, track) ->
                    try {
                        val tags = mapOf("TRACKNUMBER" to "${i + 1}", "DISCNUMBER" to "1")
                        saveTrack(context, track, Changes(tags, null))
                        null
                    } catch (e: Exception) {
                        "${track.title}: ${e.message}"
                    }
                }
                rescan(context, items.map { it.value })
                failed
            }
            saving = false
            if (errors.isEmpty()) onSaved()
            else message = "Не сохранено:\n" + errors.joinToString("\n")
        }
    }

    val writeRequest = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) save()
        else message = "Без разрешения изменить файлы нельзя"
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = !saving,
                onClick = {
                    if (tracks == album.tracks) onCancel()
                    else if (Build.VERSION.SDK_INT >= 30) {
                        val request = MediaStore.createWriteRequest(
                            context.contentResolver, changed().map { it.value.uri }
                        )
                        writeRequest.launch(
                            IntentSenderRequest.Builder(request.intentSender).build()
                        )
                    } else message = "Пока это работает на Android 11 и новее"
                }
            ) { Text("Сохранить порядок") }
            TextButton(onClick = onCancel, enabled = !saving) { Text("Отмена") }
        }
        Text(message, Modifier.padding(horizontal = 16.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                ReorderableItem(reorderState, key = track.id) { dragging ->
                    ListItem(
                        leadingContent = { TrackNumber(index + 1) },
                        headlineContent = { OneLine(track.title) },
                        tonalElevation = if (dragging) 6.dp else 0.dp,
                        trailingContent = {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle()
                            ) { Text("☰") }
                        }
                    )
                }
            }
        }
    }
}