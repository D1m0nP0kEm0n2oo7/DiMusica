package com.example.music

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

// isNew: собираем новый альбом из выбранных треков
data class EditTarget(val tracks: List<Track>, val isAlbum: Boolean, val isNew: Boolean = false)

// tags: только те поля, которые нужно изменить
class Changes(val tags: Map<String, String>, val cover: ByteArray?)

private fun <T> File.withFd(block: (Int) -> T): T =
    ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_WRITE).use {
        block(it.dup().detachFd())
    }

private fun writeBack(context: Context, source: File, target: Uri) {
    context.contentResolver.openOutputStream(target, "rwt")!!.use { out ->
        source.inputStream().use { it.copyTo(out) }
    }
}

// Меняем копию, проверяем её и только потом заменяем оригинал
fun saveTrack(context: Context, track: Track, changes: Changes) {
    val backup = File(context.cacheDir, "backup_${track.id}")
    val work = File(context.cacheDir, "work_${track.id}")
    context.contentResolver.openInputStream(track.uri)!!.use { input ->
        backup.outputStream().use { input.copyTo(it) }
    }
    backup.copyTo(work, overwrite = true)
    repairMp3IfNeeded(work)

    if (changes.tags.isNotEmpty()) {
        val map = work.withFd { TagLib.getMetadata(it) }?.propertyMap
            ?: error("формат не поддерживается")
        changes.tags.forEach { (key, value) -> map[key] = arrayOf(value) }
        check(work.withFd { TagLib.savePropertyMap(it, map) }) { "не удалось записать теги" }
        val saved = work.withFd { TagLib.getMetadata(it) }?.propertyMap
        check(changes.tags.all { saved?.get(it.key)?.firstOrNull() == it.value }) {
            "проверка записи не пройдена"
        }
    }
    changes.cover?.let { bytes ->
        val picture = Picture(
            data = bytes,
            description = "Front Cover",
            pictureType = "Front Cover",
            mimeType = "image/jpeg"
        )
        check(work.withFd { TagLib.savePictures(it, arrayOf(picture)) }) {
            "не удалось записать обложку"
        }
    }

    try {
        writeBack(context, work, track.uri)
    } catch (e: Exception) {
        writeBack(context, backup, track.uri) // возвращаем как было
        throw e
    }
    work.delete()
    backup.delete()
}

// Просим Android перечитать изменённые файлы
suspend fun rescan(context: Context, tracks: List<Track>) {
    val paths = tracks.mapNotNull { track ->
        context.contentResolver.query(
            track.uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }
    if (paths.isEmpty()) return
    val left = AtomicInteger(paths.size)
    suspendCoroutine { done ->
        MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
            if (left.decrementAndGet() == 0) done.resume(Unit)
        }
    }
}

// Выбранную картинку уменьшаем и переводим в JPEG
fun readPicture(context: Context, uri: Uri): ByteArray? {
    val original = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it)
    } ?: return null
    val scale = minOf(1f, 1000f / maxOf(original.width, original.height))
    val small = Bitmap.createScaledBitmap(
        original, (original.width * scale).toInt(), (original.height * scale).toInt(), true
    )
    return ByteArrayOutputStream().also {
        small.compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()
}

// «1975-08», а без месяца просто «1975»
private fun dateText(year: String, month: String): String =
    if (month.isEmpty()) year else "$year-${month.padStart(2, '0')}"

// Читаем один тег прямо из файла
fun readTag(context: Context, uri: Uri, key: String): String =
    context.contentResolver.openFileDescriptor(uri, "r")?.use {
        TagLib.getMetadata(it.dup().detachFd())?.propertyMap?.get(key)?.firstOrNull()
    } ?: ""

@Composable
fun TagEditorScreen(target: EditTarget, onCancel: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = target.tracks.first()
    val sameArtist = target.tracks.map { it.artist }.distinct().size == 1
    val oldArtist = if (sameArtist) first.artist else ""

    var title by remember { mutableStateOf(first.title) }
    var artist by remember { mutableStateOf(oldArtist) }
    var album by remember { mutableStateOf(if (target.isNew) "" else first.album) }
    var albumArtist by remember { mutableStateOf("") }
    var oldAlbumArtist by remember { mutableStateOf<String?>(null) } // null, пока читаем
    var cover by remember { mutableStateOf<ByteArray?>(null) }
    var year by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var oldDate by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    BackHandler { if (!saving) onCancel() }

    LaunchedEffect(Unit) {
        val values = withContext(Dispatchers.IO) {
            target.tracks.map { readTag(context, it.uri, "ALBUMARTIST") }.distinct()
        }
        if (target.isAlbum) {
            val dates = withContext(Dispatchers.IO) {
                target.tracks.map { parseDate(readTag(context, it.uri, "DATE")) }.distinct()
            }
            val (y, m) = dates.singleOrNull() ?: (0 to 0)
            year = if (y > 0) "$y" else ""
            month = if (m > 0) "$m" else ""
            // в новом альбоме записываем дату всем трекам
            oldDate = if (target.isNew) "" else dateText(year, month)
        }
        albumArtist = values.singleOrNull() ?: "" // у треков разные значения
        oldAlbumArtist = albumArtist
        if (target.isNew) {
            albumArtist = oldArtist // подсказка, если исполнитель у всех один
            oldAlbumArtist = "" // записываем в любом случае
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            cover = withContext(Dispatchers.IO) { readPicture(context, uri) }
        }
    }

    fun buildChanges(): Changes {
        val tags = mutableMapOf<String, String>()
        if (!target.isAlbum && title.isNotBlank() && title != first.title) tags["TITLE"] = title
        if (album.isNotBlank() && (target.isNew || album != first.album)) tags["ALBUM"] = album
        if (artist.isNotBlank() && artist != oldArtist) tags["ARTIST"] = artist
        if (albumArtist.isNotBlank() && albumArtist != oldAlbumArtist) {
            tags["ALBUMARTIST"] = albumArtist
        }
        val date = dateText(year, month)
        if (year.length == 4 && date != oldDate) tags["DATE"] = date
        return Changes(tags, cover)
    }

    fun save() {
        val changes = buildChanges()
        saving = true
        message = "Сохраняю…"
        scope.launch {
            val errors = withContext(Dispatchers.IO + NonCancellable) {
                val failed = target.tracks.withIndex().mapNotNull { (i, track) ->
                    try {
                        // в новом альбоме нумеруем в порядке выделения
                        val own = if (!target.isNew) changes else Changes(
                            changes.tags + mapOf("TRACKNUMBER" to "${i + 1}", "DISCNUMBER" to "1"),
                            changes.cover
                        )
                        saveTrack(context, track, own)
                        null
                    } catch (e: Exception) {
                        "${track.title}: ${e.message}"
                    }
                }
                rescan(context, target.tracks)
                failed
            }
            saving = false
            if (errors.isEmpty()) onSaved()
            else message = "Не сохранено:\n" + errors.joinToString("\n")
        }
    }

    // Системное окно «разрешить изменить эти файлы»
    val writeRequest = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) save()
        else message = "Без разрешения изменить файлы нельзя"
    }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            if (target.isNew) "Новый альбом: треков ${target.tracks.size}"
            else if (target.isAlbum) "Альбом: треков ${target.tracks.size}" else "Редактирование трека",
            style = MaterialTheme.typography.headlineSmall
        )
        val picked = remember(cover) {
            cover?.let { BitmapFactory.decodeByteArray(it, 0, it.size).asImageBitmap() }
        }
        if (picked != null) Image(picked, null, Modifier.size(180.dp))
        else Cover(first.uri, 180.dp)
        OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !saving) {
            Text("Выбрать обложку")
        }
        if (!target.isAlbum) {
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(),
                label = { Text("Название") })
        }
        if (!target.isNew) OutlinedTextField(artist, { artist = it }, Modifier.fillMaxWidth(),
            label = { Text(if (target.isAlbum) "Исполнитель всех треков" else "Исполнитель") })
        OutlinedTextField(albumArtist, { albumArtist = it }, Modifier.fillMaxWidth(),
            label = { Text("Исполнитель альбома") })
        OutlinedTextField(album, { album = it }, Modifier.fillMaxWidth(),
            label = { Text("Альбом") })
        if (target.isAlbum) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                year,
                { text -> year = text.filter { it in '0'..'9' }.take(4) },
                Modifier.weight(1f),
                label = { Text("Год выхода") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedTextField(
                month,
                { text -> month = text.filter { it in '0'..'9' }.take(2) },
                Modifier.weight(1f),
                label = { Text("Месяц (1–12)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = !saving && oldAlbumArtist != null && (year.isEmpty() || year.length == 4) &&
                        // месяц без года не записать
                        (month.isEmpty() || (year.length == 4 && month.toInt() in 1..12)) &&
                        (!target.isNew || (album.isNotBlank() && albumArtist.isNotBlank())),
                onClick = {
                    val changes = buildChanges()
                    if (changes.tags.isEmpty() && changes.cover == null) onCancel()
                    else if (Build.VERSION.SDK_INT >= 30) {
                        val request = MediaStore.createWriteRequest(
                            context.contentResolver, target.tracks.map { it.uri }
                        )
                        writeRequest.launch(
                            IntentSenderRequest.Builder(request.intentSender).build()
                        )
                    } else message = "Пока редактирование работает на Android 11 и новее"
                }
            ) { Text("Сохранить") }
            TextButton(onClick = onCancel, enabled = !saving) { Text("Отмена") }
        }
        Text(message)
    }
}