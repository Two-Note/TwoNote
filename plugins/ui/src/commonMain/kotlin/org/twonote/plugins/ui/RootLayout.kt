package org.twonote.plugins.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.twonote.plugins.ui.theme.TwoNoteTheme

@Composable
fun RootLayout(uiManager: UIManager) {
    val darkTheme = uiManager.darkTheme ?: isSystemInDarkTheme()
    TwoNoteTheme(
        theme = uiManager.appTheme,
        darkTheme = darkTheme,
        contrast = uiManager.contrast
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    // --- LEFT SIDEBAR SLOT ---
                    if (uiManager.leftSidebar != null) {
                        val component = uiManager.leftSidebar!!
                        Box(
                            modifier = Modifier.width(250.dp).fillMaxHeight().border(1.dp, Color.LightGray)
                        ) {
                            component.factory.Render(component.context)
                        }
                    }

                    // --- CENTER SLOT ---
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        // ... Draw Tabs ...

                        // Draw Active Center Content
                        Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            val activeTab = uiManager.getActiveCenterTab()
                            if (activeTab != null) {
                                activeTab.factory.Render(activeTab.context)
                            } else {
                                Text("No open files", modifier = Modifier.align(Alignment.Center))
                            }
                        }
                    }

                    // --- RIGHT SIDEBAR SLOT ---
                    if (uiManager.rightSidebar != null) {
                        val component = uiManager.rightSidebar!!
                        Box(
                            modifier = Modifier.width(250.dp).fillMaxHeight().border(1.dp, Color.LightGray)
                        ) {
                            component.factory.Render(component.context)
                        }
                    }
                }

                // --- POPUP SLOT ---
                if (uiManager.popup != null) {
                    val component = uiManager.popup!!
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))) {
                        Box(modifier = Modifier.align(Alignment.Center).background(MaterialTheme.colorScheme.surface)) {
                            component.factory.Render(component.context)
                        }
                    }
                }
            }
        }
    }
}
