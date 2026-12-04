package io.github.miyu_agent.litemiyu.linux

import java.net.HttpURLConnection

/** 装到哪一步了。界面照这个画进度条。 */
sealed class InstallProgress {
    /** 下载：已经有 [done] 字节（含上次续下来的），一共 [total]。 */
    class Download(val done: Long, val total: Long) : InstallProgress()

    /** 解包：解了 [entries] 个条目、[bytes] 字节；[expectedBytes] 是表里「解开大约多大」，只能当大概的分母。 */
    class Unpack(val entries: Long, val bytes: Long, val expectedBytes: Long) : InstallProgress()

    /** 收尾：写初始化文件、改名、写标记。 */
    object Finish : InstallProgress()
}

/** 装失败的原因，只有这几种。 */
enum class FailureKind {
    /** 连不上、HTTP 出错、地址不是 https。 */
    NETWORK,
    /** 下下来的包大小或者 SHA-256 不对（已经删掉，下次从头下）。 */
    CHECKSUM,
    /** 空间不够。 */
    NO_SPACE,
    /** 表里写的压缩格式这一版还不支持。 */
    UNSUPPORTED_FORMAT,
    /** 解包、写文件出错（包坏了、路径不安全、超过上限）。 */
    UNPACK,
    /** 用户取消了（下了的部分留着，下次接着下）。 */
    CANCELLED,
    /** 表里这一家没有这台设备的 ABI 的包（或者还没填好）。 */
    UNAVAILABLE,
}

/** 装好了的记录：版本、根文件系统包的 SHA-256、装好的时刻（毫秒）。 */
class Installed(val version: String, val sha256: String, val installedAt: Long)

sealed class InstallResult {
    class Done(val installed: Installed) : InstallResult()

    /** [detail] 是一句英文细节（给日志和「详细信息」看）。 */
    class Failed(val kind: FailureKind, val detail: String) : InstallResult()
}

/** 安装中出的错，带着归哪一种。 */
class InstallFailure(val kind: FailureKind, detail: String, cause: Throwable? = null) : Exception(detail, cause)

/**
 * 取消：[cancel] 可以从任何线程调。正在等网络时把连接断掉，让阻塞的读马上返回。
 * 一个对象只管一次安装；再装时换一个新的。
 */
class Cancel {
    @Volatile
    var requested = false
        private set

    @Volatile
    private var connection: HttpURLConnection? = null

    @Volatile
    private var hook: (() -> Unit)? = null

    fun cancel() {
        requested = true
        connection?.disconnect()
        hook?.invoke()
    }

    /** 取消时还要做的（例如结束正在跑的包管理器）；已经取消了的马上做。一个对象只记一个。 */
    fun onCancel(action: (() -> Unit)?) {
        hook = action
        if (action != null && requested) action()
    }

    internal fun attach(c: HttpURLConnection?) {
        connection = c
        if (c != null && requested) c.disconnect()
    }
}
