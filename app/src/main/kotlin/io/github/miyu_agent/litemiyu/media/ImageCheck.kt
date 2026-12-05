package io.github.miyu_agent.litemiyu.media

import android.content.ContentResolver
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.IOException
import java.io.InputStream

/**
 * 交出去以前认出读不全、解不开的图（docs/02 第七节第 7 条）：原样交的 PNG、JPEG（[ImageCodec.prepare] 的 passThrough）应用不解码，
 * 重新编码的那条路上 BitmapFactory 对截短的图也照样交回一张（缺的地方是灰的），截短的、坏了的图原来一直走到核心那头才被拒，
 * 话还不准（核心对截短的 PNG 是宽容的，缩小以后报成「太大」）。认出来的照附件读不了说（[Attacher.Why.UNREADABLE]）。
 *
 * - PNG（各版本）：照块一块一块往后跳到 IEND（只读、不解码，[pngComplete]），跳不到的算截短。不用 ImageDecoder：帮手八十二量到
 *   附上 36 MB 的 PNG 时用它解一遍，应用的 PSS 峰值 97.9 → 130.1 MB、Java 堆 16.8 → 47.6 MB（降采样了也一样），跳块的不多占。
 *   中间坏了、截短得正好在块的边上又补了 IEND 的认不出，照核心回的说。
 * - 别的格式 API 28 起：[ImageDecoder] 降采样解一遍（长边不小于 [CHECK_SIDE] 的最小一档、软件位图），解码器报读不全、数据坏了
 *   （`OnPartialImageListener` 交回假，`decodeBitmap` 抛 `DecodeException`）或者读的时候出错的，算读不了。
 * - 别的格式 API 24～27 没有这个回调，这几版不认，照核心回的说。
 */
object ImageCheck {
    /** 解一遍看完整不完整时，长边解到不小于它（[AttachRules.sampleSize]）。 */
    const val CHECK_SIDE = 256

    /** [uri] 这张图读得全、解得开（认不了的格式、这一版认不了的交回真，交给后面的路照旧走）。在后台线程上调。 */
    fun complete(resolver: ContentResolver, uri: Uri, open: () -> InputStream, mime: String?): Boolean =
        if (mime == "image/png") open().use { pngComplete(it) }
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decodes(resolver, uri)
        else true

    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodes(resolver: ContentResolver, uri: Uri): Boolean = try {
        val source = ImageDecoder.createSource(resolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(AttachRules.sampleSize(info.size.width, info.size.height, CHECK_SIDE))
            // 读不全（SOURCE_INCOMPLETE）、数据坏了（SOURCE_MALFORMED_DATA）：不要那张缺了一截的图，decodeBitmap 抛 DecodeException
            decoder.setOnPartialImageListener { false }
        }.recycle()
        true
    } catch (_: IOException) {
        // DecodeException 也是 IOException：读不全、坏了、读的时候出错
        false
    }

    /**
     * PNG 是不是完整的：签名以后一块一块（长度、类型、数据、校验）往后跳，跳到 IEND 那一块就是完整的；没到 IEND 就没了的是截短的。
     * 只读、跳过，不解码、不留数据。不是 PNG 的（签名不对）交回真（这里不管）。
     */
    fun pngComplete(input: InputStream): Boolean {
        val sig = ByteArray(8)
        if (!readFully(input, sig)) return false
        if (!sig.contentEquals(PNG_SIGNATURE)) return true
        val head = ByteArray(8)
        while (true) {
            if (!readFully(input, head)) return false
            val length = ((head[0].toLong() and 0xFF) shl 24) or ((head[1].toLong() and 0xFF) shl 16) or
                ((head[2].toLong() and 0xFF) shl 8) or (head[3].toLong() and 0xFF)
            if (head[4] == 'I'.code.toByte() && head[5] == 'E'.code.toByte() && head[6] == 'N'.code.toByte() && head[7] == 'D'.code.toByte()) return true
            // 数据加 4 字节的校验
            if (!skipFully(input, length + 4)) return false
        }
    }

    private fun readFully(input: InputStream, into: ByteArray): Boolean {
        var at = 0
        while (at < into.size) {
            val n = input.read(into, at, into.size - at)
            if (n < 0) return false
            at += n
        }
        return true
    }

    /** 跳过 [count] 字节；没那么多就到头了的交回假。skip 跳 0 的（有的流不让跳）读一个字节试一下。 */
    private fun skipFully(input: InputStream, count: Long): Boolean {
        var left = count
        while (left > 0) {
            val n = input.skip(left)
            if (n > 0) {
                left -= n
                continue
            }
            if (input.read() < 0) return false
            left--
        }
        return true
    }

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)
}
