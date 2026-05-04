package org.twonote.plugins.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.twonote.shared.PluginUIFactory
import org.twonote.shared.UIContext

data class ActiveUIComponent(
    val id: String,
    val factory: PluginUIFactory,
    val context: UIContext
)

class UIManager {
    var leftSidebar by mutableStateOf<ActiveUIComponent?>(null)
    var rightSidebar by mutableStateOf<ActiveUIComponent?>(null)
    var popup by mutableStateOf<ActiveUIComponent?>(null)

    val centerTabs = mutableStateListOf<ActiveUIComponent>()
    var activeTabId by mutableStateOf<String?>(null)

    fun getActiveCenterTab(): ActiveUIComponent? {
        return centerTabs.find { it.id == activeTabId }
    }
}