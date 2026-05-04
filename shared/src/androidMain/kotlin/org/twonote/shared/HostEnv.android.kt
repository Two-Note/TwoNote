package org.twonote.shared

import android.content.Context
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

private var androidRoot: Path? = null

fun initAndroidEnv(context: Context) {
    androidRoot = context.filesDir.absolutePath.toPath() / "twonote"
}

actual val HostEnv: HostEnvironment = object : HostEnvironment {
    override val rootDir: Path
        get() = androidRoot ?: error("HostEnv not initialized! Call initAndroidEnv(context) in your Activity/App.")
}

actual val DefaultFileSystem: FileSystem = FileSystem.SYSTEM
