package org.twonote.plugins.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

// saveRecoveryKeyToFile is not used on Android — the file picker (SAF) handles saving.
actual fun saveRecoveryKeyToFile(content: String): Boolean = false

@Composable
actual fun rememberSaveFileLauncher(onResult: (Boolean) -> Unit): SaveFileLauncher {
    val context       = LocalContext.current
    val onResultState = rememberUpdatedState(onResult)
    // Stores the content between the launch() call and the SAF result callback.
    val pendingContent = remember { mutableStateOf("") }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val ok = try {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(pendingContent.value.toByteArray(Charsets.UTF_8))
                }
                true
            } catch (_: Exception) { false }
            onResultState.value(ok)
        } else {
            // User dismissed the picker without choosing a location.
            onResultState.value(false)
        }
    }

    return remember {
        object : SaveFileLauncher {
            override fun launch(content: String, filename: String) {
                pendingContent.value = content
                launcher.launch(filename)
            }
        }
    }
}
