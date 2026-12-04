package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

/**
 * 装一个发行版的根文件系统（不依赖界面；在后台线程上调，回调也在那条线程上）：
 *
 * 1. 查表：压缩格式不支持的、没有这台设备的 ABI 的包的，直接失败，不下载。
 * 2. 查空间：还要下的字节数加上「解开大约多大」，可用空间不够就失败。
 * 3. 下载到 `.part`（断了能续），核对大小和 SHA-256（[Downloader]）。
 * 4. 删掉上次解到一半的 `<编号>.staging`，解进去（[TarExtractor]，上限照表里「解开大约多大」定）。
 * 5. 写初始化文件（[InitFiles]），改名成 `<编号>`，写装好了的标记，删掉下好的包。
 *
 * 已经装好的再装什么都不做，直接交回原来的记录。
 *
 * [abis] 是设备支持的 ABI（`Build.SUPPORTED_ABIS`，靠前的优先）；[freeSpace] 量可用空间（单元测试里换掉）；[now] 是现在的毫秒数。
 */
class LinuxInstaller(
    private val layout: LinuxLayout,
    private val table: DistroTable,
    private val fs: LinuxFs,
    private val abis: List<String>,
    private val downloader: Downloader = Downloader(),
    private val freeSpace: (File) -> Long = { it.usableSpace },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /**
     * 装 [id]。[mirror] 是换过的镜像基础地址（null 用表里默认的）；[dns] 是写进 `/etc/resolv.conf` 的 DNS 服务器（空的用兜底的）。
     * 编号不在表里抛 [IllegalArgumentException]（是调用的一方的错）；别的失败都交回 [InstallResult.Failed]。
     */
    fun install(
        id: String,
        mirror: String?,
        progress: (InstallProgress) -> Unit,
        cancel: Cancel,
        dns: List<String> = emptyList(),
    ): InstallResult {
        val distro = requireNotNull(table[id]) { "unknown distro $id" }
        return try {
            InstallResult.Done(run(distro, mirror, progress, cancel, dns))
        } catch (e: InstallFailure) {
            InstallResult.Failed(e.kind, e.message ?: e.kind.name)
        } catch (e: CancelledException) {
            InstallResult.Failed(FailureKind.CANCELLED, "cancelled")
        } catch (e: IOException) {
            val kind = if (Downloader.isNoSpace(e)) FailureKind.NO_SPACE else FailureKind.UNPACK
            InstallResult.Failed(kind, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun run(distro: Distro, mirror: String?, progress: (InstallProgress) -> Unit, cancel: Cancel, dns: List<String>): Installed {
        layout.readMarker(distro.id)?.let { if (layout.root(distro.id).isDirectory) return it }
        if (distro.format != FORMAT) {
            throw InstallFailure(FailureKind.UNSUPPORTED_FORMAT, "archive format ${distro.format} is not supported yet")
        }
        val abi = distro.abiFor(abis) ?: throw InstallFailure(
            FailureKind.UNAVAILABLE,
            "${distro.id} has no download for ${abis.joinToString("/")}" +
                if (distro.pendingAbis.any { it in abis }) " yet" else "",
        )
        val download = distro.downloads.getValue(abi)
        if (!layout.dir.isDirectory && !layout.dir.mkdirs()) throw IOException("cannot create ${layout.dir.path}")
        val part = layout.part(distro.id, download.sha256)
        for (old in layout.parts(distro.id)) if (old != part) old.delete()

        val have = if (part.isFile) part.length().coerceAtMost(download.size) else 0L
        // 和界面的空间检查同一个算法（[LinuxSpace.need]，含余量），两处说法一致
        val needed = LinuxSpace.need(distro, abis, have, withTools = false)
        val free = freeSpace(layout.dir)
        if (free < needed) throw InstallFailure(FailureKind.NO_SPACE, "needs about $needed bytes, $free available")

        downloader.download(distro.url(abi, mirror), part, download.size, download.sha256, cancel) { done, total ->
            progress(InstallProgress.Download(done, total))
        }

        val staging = layout.staging(distro.id)
        if (fs.present(staging)) fs.deleteTree(staging)
        if (!staging.mkdir()) throw IOException("cannot create ${staging.path}")
        unpack(part, staging, distro, progress, cancel)

        progress(InstallProgress.Finish)
        if (cancel.requested) throw CancelledException()
        InitFiles.write(RootedTree(staging, fs), distro, dns)
        val root = layout.root(distro.id)
        layout.marker(distro.id).delete()
        if (fs.present(root)) fs.deleteTree(root) // 有目录、没标记的：上次改了名没写完标记，不算装好
        if (!staging.renameTo(root)) throw IOException("cannot rename ${staging.name} to ${root.name}")
        val installed = Installed(distro.version, download.sha256, now())
        layout.writeMarker(distro.id, installed)
        part.delete()
        return installed
    }

    private fun unpack(archive: File, staging: File, distro: Distro, progress: (InstallProgress) -> Unit, cancel: Cancel) {
        val extractor = TarExtractor(
            RootedTree(staging, fs),
            fs,
            TarLimits.forUnpacked(distro.unpackedBytes),
            cancelled = { cancel.requested },
            progress = { entries, bytes -> progress(InstallProgress.Unpack(entries, bytes, distro.unpackedBytes)) },
        )
        try {
            GZIPInputStream(archive.inputStream().buffered(), 64 * 1024).use { extractor.extract(it) }
        } catch (e: CancelledException) {
            throw e
        } catch (e: ZipException) {
            throw InstallFailure(FailureKind.UNPACK, "archive is not valid gzip: ${e.message}", e)
        } catch (e: IOException) {
            if (Downloader.isNoSpace(e)) throw InstallFailure(FailureKind.NO_SPACE, "no space left while unpacking", e)
            throw InstallFailure(FailureKind.UNPACK, "unpacking failed: ${e.message}", e)
        }
    }

    companion object {
        /** 这一版支持的压缩格式。 */
        const val FORMAT = "tar.gz"
    }
}
