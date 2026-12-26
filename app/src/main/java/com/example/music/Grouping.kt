package com.example.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Строка списка: заголовок с буквой (item == null) или сам элемент
data class Section<T>(val letter: Char, val item: T?)

// Список уже отсортирован по алфавиту. enabled = false: без заголовков
fun <T> List<T>.withLetters(enabled: Boolean, name: (T) -> String): List<Section<T>> = buildList {
    var last: Char? = null
    this@withLetters.forEach {
        val letter = letterOf(name(it))
        if (enabled && letter != last) add(Section<T>(letter, null))
        last = letter
        add(Section(letter, it))
    }
}

// Заголовок остаётся сверху, пока листаете свою букву
@OptIn(ExperimentalFoundationApi::class)
fun <T> LazyListScope.letterItems(
    rows: List<Section<T>>,
    key: (T) -> Any,
    content: @Composable (T) -> Unit
) {
    rows.forEach { row ->
        val value = row.item
        if (value == null) stickyHeader(key = row.letter) {
            Text(
                row.letter.toString(),
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium
            )
        } else item(key = key(value)) { content(value) }
    }
}