package com.example.music

import android.os.ParcelFileDescriptor
import com.kyant.taglib.TagLib
import java.io.File

// Убирает лишние байты между тегом и звуком, из-за которых TagLib не узнаёт mp3.
// Вызывается для рабочей копии, оригинал здесь не меняется.
fun repairMp3IfNeeded(file: File) {
    val readable = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE).use {
        TagLib.getMetadata(it.dup().detachFd()) != null
    }
    if (readable) return

    val data = file.readBytes()
    if (data.size < 10 || String(data, 0, 3, Charsets.ISO_8859_1) != "ID3") return

    // Размер тега записан в байтах 6..9, по 7 бит в каждом
    val footer = if (data[5].toInt() and 0x10 != 0) 10 else 0
    val tagEnd = 10 + footer +
            (6..9).fold(0) { sum, i -> (sum shl 7) or (data[i].toInt() and 0x7F) }
    if (tagEnd >= data.size) return

    // Ищем место, где идут четыре звуковых кадра подряд
    val limit = minOf(data.size, tagEnd + 1_000_000)
    val start = (tagEnd until limit).firstOrNull { from ->
        var position = from
        (1..4).all {
            val length = frameLength(data, position)
            position += length
            length > 0
        }
    } ?: return
    if (start == tagEnd) return

    file.outputStream().use {
        it.write(data, 0, tagEnd)
        it.write(data, start, data.size - start)
    }
}

// Длина кадра MP3 (Layer III) или 0, если в этом месте кадра нет
private fun frameLength(data: ByteArray, p: Int): Int {
    if (p + 4 > data.size) return 0
    val b0 = data[p].toInt() and 0xFF
    val b1 = data[p + 1].toInt() and 0xFF
    val b2 = data[p + 2].toInt() and 0xFF
    if (b0 != 0xFF || b1 and 0xE0 != 0xE0 || b1 and 0x06 != 0x02) return 0
    val version = (b1 shr 3) and 3 // 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5
    val bitrateIndex = b2 shr 4
    val rateIndex = (b2 shr 2) and 3
    if (version == 1 || bitrateIndex == 0 || bitrateIndex == 15 || rateIndex == 3) return 0

    val bitrates = if (version == 3) {
        intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    } else {
        intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
    }
    val divider = when (version) { 3 -> 1; 2 -> 2; else -> 4 }
    val sampleRate = intArrayOf(44100, 48000, 32000)[rateIndex] / divider
    val factor = if (version == 3) 144 else 72
    return factor * bitrates[bitrateIndex] * 1000 / sampleRate + ((b2 shr 1) and 1)
}