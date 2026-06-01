package org.twonote.api

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

actual object FileSystemProvider {
    actual val hostEnv: HostEnvironment = object : HostEnvironment {
        override val rootDir: Path by lazy {
            val os = System.getProperty("os.name").lowercase()
            val userHome = System.getProperty("user.home").toPath()

            when {
                os.contains("win") -> {
                    val appData = System.getenv("APPDATA")?.toPath()
                    appData?.div("twonote") ?: userHome.div(".twonote")
                }

                os.contains("mac") -> {
                    userHome / "Library" / "Application Support" / "twonote"
                }

                else -> { // Linux/Unix
                    val xdgData = System.getenv("XDG_DATA_HOME")?.toPath()
                    xdgData?.div("twonote") ?: userHome.div(".local/share/twonote")
                }
            }
        }
    }

    actual val fileSystem: FileSystem = FileSystem.SYSTEM
}
