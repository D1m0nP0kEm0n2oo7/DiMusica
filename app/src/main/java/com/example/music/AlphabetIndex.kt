package com.example.music

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.Normalizer

// Буква, под которой стоит название: A-Z, А-Я или # для всего остального
fun letterOf(name: String): Char {
    var c = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: return '#'
    if (c == 'Ё') c = 'Е'
    if (c in 'A'..'Z' || c in 'А'..'Я') return c
    // É, Ö и подобные относим к обычной латинской букве
    val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
    return if (base in 'A'..'Z') base else '#'
}

// Порядок: латиница, потом #, потом русские буквы
fun <T> List<T>.sortedByAlphabet(name: (T) -> String): List<T> = sortedWith(
    compareBy<T>(
        { letterOf(name(it)).let { c -> if (c == '#') 'Z'.code + 1 else c.code } },
        { name(it).trim().lowercase().replace('ё', 'е') }
    )
)

private fun isRussian(letter: Char) = letter in 'А'..'Я'

// Строка на полосе. switch: кнопка перехода в другой алфавит
private data class Entry(val letter: Char, val switch: Boolean = false)

// Список с алфавитной полосой справа. names идут в том же порядке, что и строки списка
@Composable
fun IndexedList(
    names: List<String>,
    state: LazyListState,
    showIndex: Boolean, // полоса нужна только при сортировке по алфавиту
    list: @Composable (Modifier) -> Unit
) {
    if (!showIndex) {
        list(Modifier.fillMaxSize())
        return
    }
    // Для каждой буквы номер первой строки; букв, которых нет в списке, на полосе тоже нет
    val positions = remember(names) {
        buildMap<Char, Int> {
            names.forEachIndexed { i, name -> getOrPut(letterOf(name)) { i } }
        }
    }
    var touched by remember { mutableStateOf<Char?>(null) } // пока палец на полосе
    val visible by remember(names) {
        derivedStateOf { names.getOrNull(state.firstVisibleItemIndex)?.let(::letterOf) }
    }
    // Алфавит, выбранный нажатием на полосу. Нужен, когда раздел в конце списка
    // короче экрана и не может подняться наверх
    var chosen by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { if (it) chosen = null }
    }

    val (russian, other) = positions.keys.partition(::isRussian)
    val showRussian = other.isEmpty() ||
            (russian.isNotEmpty() && (chosen ?: visible?.let(::isRussian) ?: false))
    val entries = buildList {
        if (showRussian) {
            if (other.isNotEmpty()) add(Entry(other.first(), switch = true))
            russian.forEach { add(Entry(it)) }
        } else {
            other.forEach { add(Entry(it)) }
            if (russian.isNotEmpty()) add(Entry(russian.first(), switch = true))
        }
    }
    val currentEntries by rememberUpdatedState(entries)
    val currentRussian by rememberUpdatedState(showRussian)

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            list(Modifier.weight(1f).fillMaxHeight())
            BoxWithConstraints(Modifier.width(36.dp).fillMaxHeight().padding(vertical = 4.dp)) {
                if (entries.isEmpty()) return@BoxWithConstraints
                val fontSize = with(LocalDensity.current) {
                    minOf(maxHeight / entries.size * 0.85f, 18.dp).toSp()
                }
                Column(
                    Modifier.fillMaxSize().pointerInput(positions) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            // буквы, которые были на полосе в момент нажатия
                            val shown = currentEntries
                            if (shown.isEmpty()) return@awaitEachGesture
                            val wasRussian = currentRussian

                            fun entryAt(y: Float) =
                                shown[(y / size.height * shown.size).toInt().coerceIn(0, shown.lastIndex)]

                            fun scrollTo(letter: Char) =
                                state.requestScrollToItem(positions.getValue(letter))

                            fun pick(entry: Entry) {
                                if (!entry.switch && entry.letter != touched) {
                                    touched = entry.letter
                                    chosen = wasRussian
                                    scrollTo(entry.letter)
                                }
                            }

                            val first = entryAt(down.position.y)
                            if (first.switch) {
                                chosen = !wasRussian
                                scrollTo(first.letter)
                            } else {
                                pick(first)
                            }
                            drag(down.id) {
                                // после переключения алфавита ждём нового нажатия
                                if (!first.switch) pick(entryAt(it.position.y))
                                it.consume()
                            }
                            touched = null
                        }
                    },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    entries.forEach { entry ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                // на кнопке перехода всегда буква «А» другого алфавита
                                text = when {
                                    !entry.switch -> entry.letter.toString()
                                    showRussian -> "A"
                                    else -> "А"
                                },
                                fontSize = fontSize,
                                lineHeight = fontSize,
                                fontWeight = if (entry.switch) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    entry.switch -> MaterialTheme.colorScheme.tertiary
                                    entry.letter == (touched ?: visible) -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
        // Крупная буква, пока ведёте по полосе
        touched?.let {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 56.dp).size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        it.toString(),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}