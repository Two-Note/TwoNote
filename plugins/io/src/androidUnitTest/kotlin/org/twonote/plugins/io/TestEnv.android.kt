package org.twonote.plugins.io

import okio.Path.Companion.toPath
import org.twonote.api.__androidRootTestOnly

actual fun initTestHostEnv() {
    __androidRootTestOnly = "/tmp/twonote-test".toPath()
}
