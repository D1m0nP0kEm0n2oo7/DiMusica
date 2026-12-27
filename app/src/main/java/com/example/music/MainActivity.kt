package com.example.music

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.music.ui.theme.MusicTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

@OptIn(ExperimentalMaterial3Api::class)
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
    var playlists by remember { mutableStateOf(loadPlaylists(context)) }
    var openedPlaylist by remember { mutableStateOf<Long?>(null) }
    var newPlaylist by remember { mutableStateOf<List<Long>?>(null) }
    var editingPlaylist by remember { mutableStateOf<Long?>(null) }
    var reorderingPlaylist by remember { mutableStateOf<Long?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var showProfile by remember { mutableStateOf(false) }
    val historyIds = rememberHistory()
    val historyListState = rememberLazyListState()
    var openedArtist by remember { mutableStateOf<String?>(null) }
    val trackListState = rememberLazyListState()
    val artistListState = rememberLazyListState()
    val playlistListState = rememberLazyListState()
    var sorts by remember { mutableStateOf(List(4) { loadSort(context, it) }) }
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
            clearCoverCache() // после редактирования обложки могли измениться
            albums = withContext(Dispatchers.IO) { loadAlbums(context) }
        } else {
            launcher.launch(permission)
        }
    }

    // Обновление свайпом: старый список виден, пока не готов новый
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    fun refresh() {
        refreshing = true
        scope.launch {
            try {
                scanMusic(context)
                val fresh = withContext(Dispatchers.IO) { loadAlbums(context) }
                clearCoverCache()
                albums = fresh
            } finally {
                refreshing = false
            }
        }
    }

    // Если музыку остановили, закрываем большой экран
    LaunchedEffect(player.current == null) {
        if (player.current == null) showPlayer = false
    }

    val list = albums
    val opened = list?.find { album -> album.tracks.any { it.id == openedId } }
    val artists = remember(list) { groupArtists(list.orEmpty()) }
    val artist = artists.find { it.key == openedArtist }
    // помним место в списке исполнителя, чтобы вернуться туда же из альбома
    val artistScreenState = remember(openedArtist) { LazyListState() }
    // какие альбомы развёрнуты; у нового исполнителя все свёрнуты
    var expandedAlbums by remember(openedArtist) { mutableStateOf(emptySet<Long>()) }

    val selection = remember { Selection() }
    val byId = remember(list) { list.orEmpty().flatMap { it.tracks }.associateBy { it.id } }
    val playlist = playlists.find { it.id == openedPlaylist }
    val playlistTracks = playlist?.trackIds?.mapNotNull { byId[it] }
    val history = remember(historyIds, byId) { historyIds.mapNotNull { byId[it] } }
    // Треки текущего экрана: их выделяет «Выбрать все»
    val visible = opened?.tracks ?: artist?.tracks ?: playlistTracks
    ?: if (tab == 4) history else list.orEmpty().flatMap { it.tracks }

    // Что сейчас удаляется: выделенные треки или трек из плеера
    var pendingDelete by remember { mutableStateOf(emptySet<Long>()) }

    // Система сама спрашивает подтверждение и удаляет файлы
    val deleteRequest = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val deleted = pendingDelete
            player.remove(deleted)
            // альбом ищется по треку, поэтому запоминаем один из оставшихся
            openedId = opened?.tracks?.firstOrNull { it.id !in deleted }?.id
            selection.clear()
            version++
        }
    }

    fun delete(ids: Set<Long>) {
        if (Build.VERSION.SDK_INT < 30) {
            toast(context, "Пока удаление работает на Android 11 и новее")
        } else if (ids.size > 2000) {
            toast(context, "За один раз можно удалить не больше 2000 треков")
        } else {
            val request = MediaStore.createDeleteRequest(
                context.contentResolver, ids.map { trackUri(it) }
            )
            pendingDelete = ids
            deleteRequest.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }
    }

    fun updatePlaylists(new: List<Playlist>) {
        playlists = new
        savePlaylists(context, new)
    }

    fun change(id: Long, edit: (Playlist) -> Playlist) =
        updatePlaylists(playlists.map { if (it.id == id) edit(it) else it })

    Scaffold(
        topBar = { if (selection.active) SelectionTopBar(selection, visible) },
        bottomBar = {
            if (selection.active) SelectionBottomBar(
                playlists = playlists,
                onDelete = { delete(selection.ids) },
                onAlbum = {
                    // порядок тот же, в котором треки выделяли
                    val tracks = selection.ids.mapNotNull { byId[it] }
                    selection.clear()
                    player.stop()
                    editing = EditTarget(tracks, isAlbum = true, isNew = true)
                },
                onNewPlaylist = {
                    newPlaylist = selection.ids.toList()
                    selection.clear()
                },
                onAddTo = { target ->
                    // то, что уже есть в плейлисте, второй раз не добавляем
                    change(target.id) { it.copy(trackIds = (it.trackIds + selection.ids).distinct()) }
                    toast(context, "Добавлено в «${target.name}»")
                    selection.clear()
                },
                onRemove = playlist?.let { current ->
                    {
                        change(current.id) { it.copy(trackIds = it.trackIds - selection.ids) }
                        selection.clear()
                    }
                }
            )
            else NowPlayingBar(player) { showPlayer = true }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val target = editing
            val toReorder = reordering
            val toPlaylist = newPlaylist
            val edit: (EditTarget) -> Unit = {
                selection.clear()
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
                playlist != null && editingPlaylist == playlist.id -> PlaylistEditorScreen(
                    playlist, playlistTracks.orEmpty(),
                    onCancel = { editingPlaylist = null },
                    onSave = { name, cover ->
                        if (cover != null) saveCover(context, playlist.id, cover)
                        change(playlist.id) { it.copy(name = name) }
                        editingPlaylist = null
                    }
                )
                playlist != null && reorderingPlaylist == playlist.id -> ReorderPlaylistScreen(
                    playlistTracks.orEmpty(),
                    onCancel = { reorderingPlaylist = null },
                    onSave = { ids ->
                        // пропавшие файлы, если такие есть, остаются в конце
                        change(playlist.id) { it.copy(trackIds = ids + (it.trackIds - ids.toSet())) }
                        reorderingPlaylist = null
                    }
                )
                toPlaylist != null -> PlaylistEditorScreen(
                    null, emptyList(),
                    onCancel = { newPlaylist = null },
                    onSave = { name, cover ->
                        val id = System.currentTimeMillis()
                        if (cover != null) saveCover(context, id, cover)
                        updatePlaylists(playlists + Playlist(id, name, toPlaylist))
                        newPlaylist = null
                        openedId = null
                        openedArtist = null
                        tab = 3
                        openedPlaylist = id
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
                showProfile -> ProfileScreen(list, artists) { showProfile = false }
                opened != null -> {
                    BackHandler { openedId = null }
                    AlbumScreen(
                        opened,
                        player,
                        selection,
                        onBack = {
                            selection.clear()
                            openedId = null
                        },
                        onEdit = edit,
                        onReorder = {
                            selection.clear()
                            player.stop()
                            reordering = opened
                        }
                    )
                }
                list.isEmpty() -> PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { refresh() },
                    modifier = Modifier.fillMaxSize()
                ) {
                    // прокрутка нужна, чтобы свайп работал и на пустом экране
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Text("Музыка не найдена. Потяните вниз, чтобы поискать снова.", Modifier.padding(16.dp))
                    }
                }
                artist != null -> {
                    BackHandler { openedArtist = null }
                    ArtistScreen(
                        artist, player, selection, artistScreenState,
                        expanded = expandedAlbums,
                        onToggle = { id ->
                            expandedAlbums =
                                if (id in expandedAlbums) expandedAlbums - id else expandedAlbums + id
                        },
                        onBack = {
                            selection.clear()
                            openedArtist = null
                        },
                        onOpenAlbum = {
                            selection.clear()
                            openedId = it.tracks.first().id
                        }
                    )
                }
                playlist != null -> {
                    BackHandler { openedPlaylist = null }
                    PlaylistScreen(
                        playlist, playlistTracks.orEmpty(), player, selection,
                        onBack = {
                            selection.clear()
                            openedPlaylist = null
                        },
                        onEdit = {
                            selection.clear()
                            editingPlaylist = playlist.id
                        },
                        onReorder = {
                            selection.clear()
                            reorderingPlaylist = playlist.id
                        },
                        onDelete = {
                            selection.clear()
                            updatePlaylists(playlists - playlist)
                            deleteCover(context, playlist.id)
                            openedPlaylist = null
                        }
                    )
                }
                else -> Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScrollableTabRow(
                            selectedTabIndex = tab,
                            modifier = Modifier.weight(1f),
                            edgePadding = 0.dp
                        ) {
                            listOf("Треки", "Исполнители", "Альбомы", "Плейлисты", "История")
                                .forEachIndexed { i, name ->
                                    Tab(
                                        selected = tab == i,
                                        onClick = {
                                            selection.clear()
                                            tab = i
                                        },
                                        text = { Text(name, maxLines = 1) }
                                    )
                                }
                        }
                        IconButton(onClick = {
                            selection.clear()
                            showProfile = true
                        }) { Icon(AppIcons.Profile, "Профиль") }
                    }
                    if (tab < 4) {
                        // что можно запустить на этой вкладке: каждый элемент это список треков
                        val choices = when (tab) {
                            0 -> listOf(list.flatMap { it.tracks })
                            1 -> artists.map { it.tracks }
                            2 -> list.map { it.tracks }
                            else -> playlists.map { p -> p.trackIds.mapNotNull { byId[it] } }
                        }.filter { it.isNotEmpty() }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledIconButton(
                                enabled = choices.isNotEmpty(),
                                onClick = {
                                    // по возможности не тот исполнитель, альбом или плейлист, что играет
                                    val other = choices.filter { group ->
                                        group.none { it.id == player.current?.id }
                                    }
                                    player.playRandom(other.ifEmpty { choices }.random(), shuffled = tab == 0)
                                }
                            ) {
                                Icon(AppIcons.Shuffle, "Включить случайно")
                            }
                            SortButton(sorts[tab]) { mode ->
                                selection.clear()
                                sorts = sorts.toMutableList().also { it[tab] = mode }
                                saveSort(context, tab, mode)
                                // новый порядок показываем с начала
                                listOf(trackListState, artistListState, albumListState, playlistListState)[tab]
                                    .requestScrollToItem(0)
                            }
                        }
                    }
                    PullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = { refresh() },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        when (tab) {
                            0 -> TrackList(list, trackListState, player, selection, sorts[0])
                            1 -> ArtistList(artists, artistListState, sorts[1]) { openedArtist = it.key }
                            2 -> AlbumList(list, albumListState, sorts[2]) { openedId = it.tracks.first().id }
                            3 -> PlaylistList(playlists, byId, playlistListState, sorts[3]) { openedPlaylist = it.id }
                            else -> HistoryList(history, historyListState, player, selection)
                        }
                    }
                }
            }
            if (selection.active) BackHandler { selection.clear() }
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
            playlists = playlists,
            onClose = { showPlayer = false },
            onDelete = { player.current?.let { delete(setOf(it.id)) } },
            onNewPlaylist = {
                player.current?.let {
                    showPlayer = false
                    editingPlaylist = null
                    reorderingPlaylist = null
                    newPlaylist = listOf(it.id)
                }
            },
            onAddTo = { target ->
                player.current?.let { track ->
                    change(target.id) { it.copy(trackIds = (it.trackIds + track.id).distinct()) }
                    toast(context, "Добавлено в «${target.name}»")
                }
            },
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

private fun toast(context: Context, text: String) =
    Toast.makeText(context, text, Toast.LENGTH_LONG).show()