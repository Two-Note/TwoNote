package org.twonote.plugins.sync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

actual fun saveRecoveryKeyToFile(content: String): Boolean {
    return try {
        val downloads = java.io.File(System.getProperty("user.home"), "Downloads")
        downloads.mkdirs()
        java.io.File(downloads, "twonote-recovery-key.txt").writeText(content)
        true
    } catch (_: Exception) {
        false
    }
}

@Composable
actual fun rememberSaveFileLauncher(onResult: (Boolean) -> Unit): SaveFileLauncher {
    val onResultState = rememberUpdatedState(onResult)
    return remember {
        object : SaveFileLauncher {
            override fun launch(content: String, filename: String) {
                val ok = try {
                    val downloads = java.io.File(System.getProperty("user.home"), "Downloads")
                    downloads.mkdirs()
                    java.io.File(downloads, filename).writeText(content)
                    true
                } catch (_: Exception) { false }
                onResultState.value(ok)
            }
        }
    }
}
