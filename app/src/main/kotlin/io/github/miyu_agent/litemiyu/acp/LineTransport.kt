package io.github.miyu_agent.litemiyu.acp

import java.io.Closeable
import java.io.IOException

/**
 * 一行一条的双向通道：ACP 客户端最底下的那一层，不知道 JSON。
 *
 * - [readLine] 只由一条线程（JSON-RPC 层的读线程）调用，阻塞到读到一整行。
 * - [writeLine] 可以从任意线程调用，实现要保证两行不会搅在一起。
 * - [close] 可以从任意线程调用；之后阻塞着的 [readLine] 要返回 null 或者抛 [IOException]。
 *
 * 实现：核心的子进程（[io.github.miyu_agent.litemiyu.CoreProcess]），任意一对输入输出流（[StreamTransport]）。
 */
interface LineTransport : Closeable {
    /**
     * 读下一行（不带结尾的换行符）。读到头返回 null。
     *
     * 一行超过实现的上限时整行丢掉，抛 [LineTooLongException]；之后还能接着读下一行。别的读错误抛 [IOException]，
     * 之后不能再读。
     */
    @Throws(IOException::class)
    fun readLine(): String?

    /** 写一行并刷出去。[line] 里不能有换行符。对方已经关了时抛 [IOException]。 */
    @Throws(IOException::class)
    fun writeLine(line: String)

    override fun close()
}

/** 读到的一行超过了上限 [limit] 字节，整行已经丢掉（共 [length] 字节，不含换行符）；可以接着读下一行。 */
class LineTooLongException(val length: Long, val limit: Int) :
    IOException("line of $length bytes exceeds the limit of $limit bytes; dropped")
