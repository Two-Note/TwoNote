package org.twonote.api

import android.content.Context
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

private var androidRoot: Path? = null

fun initAndroidEnv(context: Context) {
    androidRoot = context.filesDir.absolutePath.toPath() / "twonote"
}

/**
 * Testing only — do not use outside unit tests.
 *
 * Overrides [HostEnvironment.rootDir] without requiring [initAndroidEnv].
 * When set, [rootDir] returns this value instead of [androidRoot].
 */
var __androidRootTestOnly: Path? = null

actual object FileSystemProvider {
    actual val hostEnv: HostEnvironment = object : HostEnvironment {
        override val rootDir: Path
            get() = __androidRootTestOnly ?: (androidRoot
                ?: error("HostEnv not initialized! Call initAndroidEnv(context) in your Activity/App."))
    }
    actual val fileSystem: FileSystem = FileSystem.SYSTEM
}
