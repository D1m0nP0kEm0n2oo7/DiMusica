package com.example.music

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*

enum class SortMode(val title: String) {
    NAME("По алфавиту"),
    ADDED("По дате добавления"), // новые сверху
    LISTENED("По времени прослушивания") // самые прослушиваемые сверху
}

private fun sortPrefs(context: Context) = context.getSharedPreferences("sort", Context.MODE_PRIVATE)

// У каждой вкладки свой режим, он сохраняется после закрытия приложения
fun loadSort(context: Context, tab: Int): SortMode =
    SortMode.entries.find { it.name == sortPrefs(context).getString("tab$tab", null) } ?: SortMode.NAME

fun saveSort(context: Context, tab: Int, mode: SortMode) {
    sortPrefs(context).edit().putString("tab$tab", mode.name).apply()
}

@Composable
fun SortButton(current: SortMode, onSelect: (SortMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(AppIcons.Sort, "Сортировка") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = {
                        Text(
                            mode.title,
                            color = if (mode == current) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        open = false
                        onSelect(mode)
                    }
                )
            }
        }
    }
}