package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/** 实际占多少（[diskBytes]）：照占的块算，符号链接不跟，硬链接只算一次。[NioFs] 把块折成 4 KB 一块。 */
class DiskBytesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun countsBlocksOnceForHardLinksAndNeverFollowsSymlinks() {
        val root = File(tmp.root, "root").apply { mkdirs() }
        val dir = File(root, "usr/share/文档 ✅").apply { mkdirs() }
        File(dir, "小.txt").writeText("x".repeat(100)) // 一块
        val big = File(root, "usr/big.bin").apply { writeBytes(ByteArray(5000)) } // 两块
        Files.createLink(File(root, "usr/big-link.bin").toPath(), big.toPath()) // 同一个文件：不再算
        Files.createSymbolicLink(File(root, "usr/to-outside").toPath(), tmp.root.toPath()) // 不跟进去
        File(tmp.root, "outside.bin").writeBytes(ByteArray(100_000))
        val fs = NioFs()
        // 目录：root、usr、usr/share、文档 ✅，各一块；文件三块
        assertEquals((4 + 3) * 4096L, fs.diskBytes(root))
        // 文件大小之和（原来的量法）：100 + 5000 + 5000（硬链接算两份），比占的块少
        assertEquals(10_100L, fs.treeBytes(root))
    }

    @Test
    fun aMissingTreeIsZero() {
        assertEquals(0L, NioFs().diskBytes(File(tmp.root, "none")))
    }
}
