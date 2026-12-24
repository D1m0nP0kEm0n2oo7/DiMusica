package com.example.music

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.music.ui.theme.MusicTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MusicTheme { MusicApp() }
        }
    }
}

@Composable
fun MusicApp() {
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, permission) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { hasPermission = it }

    var albums by remember { mutableStateOf<List<Album>?>(null) }
    var openedId by remember { mutableStateOf<Long?>(null) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var reordering by remember { mutableStateOf<Album?>(null) }
    var version by remember { mutableIntStateOf(0) } // растёт после сохранения
    val albumListState = rememberLazyListState()
    val player = remember { Player(context.applicationContext) }
    DisposableEffect(Unit) { onDispose { player.release() } }

    LaunchedEffect(hasPermission, version) {
        if (hasPermission) {
            albums = withContext(Dispatchers.IO) { loadAlbums(context) }
        } else {
            launcher.launch(permission)
        }
    }

    Scaffold(
        bottomBar = { NowPlayingBar(player) }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val list = albums
            val opened = list?.find { album -> album.tracks.any { it.id == openedId } }
            val target = editing
            val toReorder = reordering
            when {
                !hasPermission -> Button(onClick = { launcher.launch(permission) }) {
                    Text("Разрешить доступ к музыке")
                }
                list == null -> Text("Ищу музыку…", Modifier.padding(16.dp))
                target != null -> TagEditorScreen(
                    target,
                    onCancel = { editing = null },
                    onSaved = {
                        editing = null
                        albums = null // не показываем старый порядок
                        version++
                    }
                )
                toReorder != null -> ReorderScreen(
                    toReorder,
                    onCancel = { reordering = null },
                    onSaved = {
                        reordering = null
                        albums = null // не показываем старый порядок
                        version++
                    }
                )
                opened != null -> {
                    BackHandler { openedId = null }
                    AlbumScreen(
                        opened,
                        player,
                        onBack = { openedId = null },
                        onEdit = {
                            player.stop() // не меняем файл, который сейчас играет
                            editing = it
                        },
                        onReorder = {
                            player.stop()
                            reordering = opened
                        }
                    )
                }
                list.isEmpty() -> Text("Музыка не найдена", Modifier.padding(16.dp))
                else -> AlbumList(list, albumListState) { openedId = it.tracks.first().id }
            }
        }
    }
}