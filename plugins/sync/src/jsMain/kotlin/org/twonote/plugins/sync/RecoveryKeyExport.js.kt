package org.twonote.plugins.sync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.browser.document
import org.w3c.dom.HTMLAnchorElement
import org.w3c.dom.url.URL
import org.w3c.files.Blob
import org.w3c.files.BlobPropertyBag

actual fun saveRecoveryKeyToFile(content: String): Boolean {
    return try {
        val blob = Blob(arrayOf(content), BlobPropertyBag(type = "text/plain"))
        val url  = URL.createObjectURL(blob)
        val a    = document.createElement("a") as HTMLAnchorElement
        a.href     = url
        a.download = "twonote-recovery-key.txt"
        document.body!!.appendChild(a)
        a.click()
        document.body!!.removeChild(a)
        URL.revokeObjectURL(url)
        true
    } catch (_: Throwable) {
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
                    val blob = Blob(arrayOf(content), BlobPropertyBag(type = "text/plain"))
                    val url  = URL.createObjectURL(blob)
                    val a    = document.createElement("a") as HTMLAnchorElement
                    a.href     = url
                    a.download = filename
                    document.body!!.appendChild(a)
                    a.click()
                    document.body!!.removeChild(a)
                    URL.revokeObjectURL(url)
                    true
                } catch (_: Throwable) { false }
                onResultState.value(ok)
            }
        }
    }
}
