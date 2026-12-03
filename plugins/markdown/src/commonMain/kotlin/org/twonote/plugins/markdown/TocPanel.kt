package org.twonote.plugins.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TocPanel() {
    val headings by TocState.headings.collectAsState()
    val isMarkdownFileOpen by TocState.isMarkdownFileOpen.collectAsState()
    val translations = rememberPluginTranslations()

    Column(modifier = Modifier.fillMaxSize()) {
        // Header - title changes based on whether markdown file is open
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isMarkdownFileOpen) translations[I18nKeys.tableOfContents] else translations[I18nKeys.noContent],
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // Divider line with theme color
        androidx.compose.material3.Divider(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp),
            color = MaterialTheme.colorScheme.outline
        )

        // Content area
        if (isMarkdownFileOpen) {
            // Markdown file is/was open - show headings or "No headings"
            if (headings.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = translations[I18nKeys.noHeadings],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(headings) { heading ->
                        Text(
                            text = heading.text,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (heading.level == 1) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = (13 - heading.level).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = ((heading.level - 1) * 12).dp)
                        )
                    }
                }
            }
        } else {
            // No markdown file open - empty content area
            Box(modifier = Modifier.fillMaxSize())
        }
    }
}

