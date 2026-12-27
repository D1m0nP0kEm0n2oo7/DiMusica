package com.example.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Значки приложения. filled: закрашенная фигура, иначе рисуются только линии
private fun icon(path: String, filled: Boolean = false): ImageVector =
    ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(path).toNodes(),
        fill = if (filled) SolidColor(Color.Black) else null,
        stroke = if (filled) null else SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ).build()

private const val REPEAT =
    "M4 12V9a2 2 0 0 1 2-2h13 M16 4l3 3-3 3 M20 12v3a2 2 0 0 1-2 2H5 M8 14l-3 3 3 3"

object AppIcons {
    val More = icon(
        "M10 5a2 2 0 1 0 4 0a2 2 0 1 0-4 0Z M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0Z " +
                "M10 19a2 2 0 1 0 4 0a2 2 0 1 0-4 0Z",
        filled = true
    )
    val Sort = icon("M8 5v14 M4 15l4 4 4-4 M16 19V5 M12 9l4-4 4 4")
    val Play = icon("M8 5L19 12L8 19Z", filled = true)
    val Pause = icon("M6 5h4v14H6Z M14 5h4v14h-4Z", filled = true)
    val Previous = icon("M6 5h2v14H6Z M19 5L9 12L19 19Z", filled = true)
    val Next = icon("M16 5h2v14h-2Z M5 5L15 12L5 19Z", filled = true)
    val Shuffle = icon("M3 7h4l10 10h4 M3 17h4l10-10h4 M18 4l3 3-3 3 M18 14l3 3-3 3")
    val InOrder = icon("M3 12h17 M15 7l5 5-5 5")
    val RepeatAll = icon(REPEAT)
    val RepeatOne = icon("$REPEAT M11 10.5l1.5-1v5")
    val Back = icon("M19 12H5 M11 6l-6 6 6 6")
    val Profile = icon("M8 8a4 4 0 1 0 8 0a4 4 0 1 0-8 0 M4 21c0-4 4-6 8-6s8 2 8 6")
    val Queue = icon("M3 6h18 M3 12h11 M3 18h11 M17 12l5 3-5 3Z")
    val Collapse = icon("M6 9l6 6 6-6")
    val Edit = icon("M4 20l1-4L16 5l3 3L8 19Z M14 7l3 3")
    val Close = icon("M6 6l12 12 M18 6L6 18")
    val SelectAll = icon("M3 12l4 4 8-9 M12 16l1 1 8-9")
    val Delete = icon("M4 7h16 M9 7V4h6v3 M6 7l1 13h10l1-13")
    val Album = icon("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0 M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0")
    val PlaylistAdd = icon("M3 6h13 M3 11h13 M3 16h8 M17 13v8 M13 17h8")
    val PlaylistRemove = icon("M3 6h13 M3 11h13 M3 16h8 M14 17h7")
}