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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
    var showPlayer by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var openedArtist by remember { mutableStateOf<String?>(null) }
    val trackListState = rememberLazyListState()
    val artistListState = rememberLazyListState()
    val player = remember { Player(context.applicationContext) }
    DisposableEffect(Unit) { onDispose { player.release() } }

    // После редактора снова включаем тот же трек и открываем плеер
    var resume by remember { mutableStateOf<Resume?>(null) }
    LaunchedEffect(resume, editing, albums) {
        val saved = resume ?: return@LaunchedEffect
        val list = albums ?: return@LaunchedEffect // после сохранения ждём новый список
        if (editing != null) return@LaunchedEffect
        val byId = list.flatMap { it.tracks }.associateBy { it.id }
        val queue = saved.ids.mapNotNull { byId[it] }
        val index = queue.indexOfFirst { it.id == saved.id }
        if (index >= 0) {
            player.play(queue, index, saved.position)
            showPlayer = true
        }
        resume = null
    }

    LaunchedEffect(hasPermission, version) {
        if (hasPermission) {
            albums = withContext(Dispatchers.IO) { loadAlbums(context) }
        } else {
            launcher.launch(permission)
        }
    }

    // Если музыку остановили, закрываем большой экран
    LaunchedEffect(player.current == null) {
        if (player.current == null) showPlayer = false
    }

    Scaffold(
        bottomBar = { NowPlayingBar(player) { showPlayer = true } }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val list = albums
            val opened = list?.find { album -> album.tracks.any { it.id == openedId } }
            val target = editing
            val toReorder = reordering
            val artists = remember(list) { groupArtists(list.orEmpty()) }
            val artist = artists.find { it.key == openedArtist }
            val edit: (EditTarget) -> Unit = {
                player.stop() // не меняем файл, который сейчас играет
                editing = it
            }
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
                        onEdit = edit,
                        onReorder = {
                            player.stop()
                            reordering = opened
                        }
                    )
                }
                list.isEmpty() -> Text("Музыка не найдена", Modifier.padding(16.dp))
                artist != null -> {
                    BackHandler { openedArtist = null }
                    ArtistScreen(artist, player, onBack = { openedArtist = null })
                }
                else -> Column {
                    TabRow(selectedTabIndex = tab) {
                        listOf("Треки", "Исполнители", "Альбомы").forEachIndexed { i, name ->
                            Tab(
                                selected = tab == i,
                                onClick = { tab = i },
                                text = { Text(name, maxLines = 1) }
                            )
                        }
                    }
                    when (tab) {
                        0 -> TrackList(list, trackListState, player)
                        1 -> ArtistList(artists, artistListState) { openedArtist = it.key }
                        else -> AlbumList(list, albumListState) { openedId = it.tracks.first().id }
                    }
                }
            }
        }
    }

    // Рисуется поверх всего остального и выезжает снизу
    AnimatedVisibility(
        visible = showPlayer,
        enter = slideInVertically { it },
        exit = slideOutVertically { it }
    ) {
        NowPlayingScreen(
            player,
            onClose = { showPlayer = false },
            onEdit = {
                val track = albums?.flatMap { it.tracks }?.find { it.id == player.current?.id }
                if (track != null) {
                    showPlayer = false
                    resume = player.snapshot()
                    player.stop() // не меняем файл, который сейчас играет
                    editing = EditTarget(listOf(track), false)
                }
            }
        )
    }
}