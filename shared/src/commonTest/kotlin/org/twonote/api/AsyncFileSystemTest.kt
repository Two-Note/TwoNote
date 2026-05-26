package org.twonote.api

import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.*

class AsyncFileSystemTest {

    private fun FileSystem.prepareDir(path: Path) {
        var dir = path
        val parents = mutableListOf<Path>()
        while (true) {
            val parent = dir.parent
            if (parent == null || parent.toString() == "/") break
            if (exists(parent)) break
            parents.add(parent)
            dir = parent
        }
        parents.reversed().forEach { createDirectory(it) }
    }

    @Test
    fun `write then read returns same data`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val path = "/test/hello.txt".toPath()
        fs.prepareDir(path)
        val data = "Hello World".encodeToByteArray()

        fs.writeAsync(path, data)
        val result = fs.readAsync(path)

        assertContentEquals(data, result)
    }

    @Test
    fun `exists returns false before write and true after`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val path = "/test/exists.txt".toPath()
        fs.prepareDir(path)

        assertFalse(fs.existsAsync(path))
        fs.writeAsync(path, "data".encodeToByteArray())
        assertTrue(fs.existsAsync(path))
    }

    @Test
    fun `exists returns false after delete`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val path = "/test/delete_me.txt".toPath()
        fs.prepareDir(path)

        fs.writeAsync(path, "data".encodeToByteArray())
        assertTrue(fs.existsAsync(path))

        fs.deleteAsync(path)
        assertFalse(fs.existsAsync(path))
    }

    @Test
    fun `readAsync fails for missing file`() = runTest {
        val fs: FileSystem = FakeFileSystem()

        assertFails { fs.readAsync("/test/missing.txt".toPath()) }
    }

    @Test
    fun `writeAsync overwrites existing file`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val path = "/test/overwrite.txt".toPath()
        fs.prepareDir(path)

        fs.writeAsync(path, "old data".encodeToByteArray())
        fs.writeAsync(path, "new data".encodeToByteArray())

        val result = fs.readAsync(path)
        assertEquals("new data", result.decodeToString())
    }

    @Test
    fun `deleteAsync on non-existent file does not crash`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val path = "/test/ghost.txt".toPath()
        fs.prepareDir(path)

        assertFalse(fs.existsAsync(path))
        fs.deleteAsync(path)
        assertFalse(fs.existsAsync(path))
    }

    @Test
    fun `listAsync returns directory contents`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val dir = "/test/listdir".toPath()
        fs.createDirectory("/test".toPath())
        fs.createDirectory(dir)

        fs.writeAsync((dir / "a.txt"), "a".encodeToByteArray())
        fs.writeAsync((dir / "b.txt"), "b".encodeToByteArray())
        fs.createDirectory(dir / "sub")
        fs.writeAsync((dir / "sub" / "c.txt"), "c".encodeToByteArray())

        val contents = fs.listAsync(dir)

        assertTrue(contents.any { it.name == "a.txt" })
        assertTrue(contents.any { it.name == "b.txt" })
        assertTrue(contents.any { it.name == "sub" })
        assertEquals(3, contents.size)
    }

    @Test
    fun `listAsync fails for non-existent directory`() = runTest {
        val fs: FileSystem = FakeFileSystem()

        assertFails { fs.listAsync("/nonexistent".toPath()) }
    }

    @Test
    fun `write and read binary data`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val path = "/test/binary.bin".toPath()
        fs.prepareDir(path)
        val data = byteArrayOf(0x00, 0x7F, 0x01, 0x10, (-1).toByte(), (-128).toByte())

        fs.writeAsync(path, data)
        val result = fs.readAsync(path)

        assertContentEquals(data, result)
    }

    @Test
    fun `existsAsync handles root path`() = runTest {
        val fs: FileSystem = FakeFileSystem()

        assertTrue(fs.existsAsync("/".toPath()))
    }

    @Test
    fun `write empty file then read returns empty`() = runTest {
        val fs: FileSystem = FakeFileSystem()
        val path = "/test/empty.txt".toPath()
        fs.prepareDir(path)

        fs.writeAsync(path, ByteArray(0))
        val result = fs.readAsync(path)

        assertTrue(result.isEmpty())
    }
}

class HostEnvTest {

    @Test
    fun `ensureDirectoriesExist creates root and subdirectories`() {
        val fs = FakeFileSystem()
        val env = object : HostEnvironment {
            override val rootDir = "/twonote".toPath()
        }

        env.ensureDirectoriesExist(fs)

        assertTrue(fs.exists(env.rootDir))
        assertTrue(fs.exists(env.defaultWorkspaceDir))
        assertTrue(fs.exists(env.globalDir))
    }

    @Test
    fun `default workspace and global directories are correctly named`() {
        val env = object : HostEnvironment {
            override val rootDir = "/base".toPath()
        }

        assertEquals("/base/workspace", env.defaultWorkspaceDir.toString())
        assertEquals("/base/global", env.globalDir.toString())
    }

    @Test
    fun `ensureDirectoriesExist is idempotent`() {
        val fs = FakeFileSystem()
        val env = object : HostEnvironment {
            override val rootDir = "/twonote".toPath()
        }

        env.ensureDirectoriesExist(fs)
        env.ensureDirectoriesExist(fs)
        env.ensureDirectoriesExist(fs)

        assertTrue(fs.exists(env.rootDir))
    }
}
