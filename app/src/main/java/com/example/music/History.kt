package com.example.music

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// История, которая сама обновляется, когда начинается новый трек
@Composable
fun rememberHistory(): List<Long> {
    val context = LocalContext.current
    var ids by remember { mutableStateOf(loadHistory(context)) }
    DisposableEffect(Unit) {
        val prefs = historyPrefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            ids = loadHistory(context)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        ids = loadHistory(context)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return ids
}

@Composable
fun HistoryList(tracks: List<Track>, state: LazyListState, player: Player, selection: Selection) {
    if (tracks.isEmpty()) {
        Text("Здесь появятся треки, которые вы послушаете.", Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        // один трек может встречаться несколько раз, поэтому без key по id
        itemsIndexed(tracks) { _, track ->
            TrackRow(
                track, player, selection,
                leading = { Cover(track.uri, 48.dp) },
                onClick = {
                    val queue = tracks.distinct()
                    player.play(queue, queue.indexOf(track))
                }
            )
        }
    }
}