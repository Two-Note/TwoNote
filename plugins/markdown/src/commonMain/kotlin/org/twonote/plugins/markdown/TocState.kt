package org.twonote.plugins.markdown

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

data class TocHeading(val level: Int, val text: String)

object TocState {
    val headings = MutableStateFlow(emptyList<TocHeading>())
    val refreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val isMarkdownFileOpen = MutableStateFlow(false)
}

fun extractHeadings(text: String): List<TocHeading> {
    return text.lines()
        .map { it.trim() }
        .filter { Regex("""^#{1,3}\s""").containsMatchIn(it) }
        .mapNotNull { line ->
            val level = line.takeWhile { it == '#' }.length
            val headingText = line.drop(level).trim()
            if (headingText.isNotEmpty()) TocHeading(level, headingText) else null
        }
}
