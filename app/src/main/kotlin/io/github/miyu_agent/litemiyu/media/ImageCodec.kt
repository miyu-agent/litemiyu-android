package io.github.miyu_agent.litemiyu.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import io.github.miyu_agent.litemiyu.acp.PictureLimits
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * 图片的解码、编码，自己做（不加图片加载库，docs/02 第七节第 7 条）。都在后台线程上调。
 * - [prepare]：要发出去的图，缩到核心的上限（握手的 `picture`，[PictureLimits]）以内：核心认的格式、不超过上限、方向是正的原样交
 *   （[AttachRules.passThrough]），只去掉照片里的说明（[ImageMeta]，拍摄地点之类不交给模型）；别的（超过上限的、HEIC 这些核心不认的、
 *   转过方向的）降采样解码、照 EXIF 转正、一档一档缩（[AttachRules.rungs]），重新编码（JPEG；真有透明的还是 PNG），编到上限以内。
 * - [decode]：显示用：按显示的大小降采样，照 EXIF 转正。
 */
object ImageCodec {
    /**
     * 编好的一张：落在 [file]，[mimeType] 是交给核心的类型。[firstFrame]：原来是会动的图（GIF、WebP），超了上限、重新编成了只有第一帧的一张。
     */
    data class Prepared(val file: File, val mimeType: String, val width: Int, val height: Int, val firstFrame: Boolean = false)

    /** 不是能解的图片（格式不认、头就坏了）。 */
    class NotImage(what: String) : IOException("not an image: $what")

    /** 认得出是图，但读不全、解不开（截短了、中间坏了，[ImageCheck]）。 */
    class Unreadable(what: String) : IOException("unreadable image: $what")

    /** 缩到最后一档（[AttachRules.MIN_SIDE]）还超过上限的大小。 */
    class TooBig(what: String) : IOException("over the limit: $what")

    /**
     * 把 [open] 打开的图编好写进 [out]（扩展名由这里定：out 加 .jpg、.png、.gif 或 .webp）。认得出是图以后先问 [complete]（[ImageCheck.complete]，
     * 交回假的抛 [Unreadable]）：原样交的应用不解码，截短的图原来要走到核心那头才被拒。[bytes] 是原文件的大小，不知道的是 -1。
     */
    fun prepare(
        open: () -> InputStream,
        out: File,
        what: String,
        limits: PictureLimits,
        bytes: Long = -1,
        complete: (mime: String?) -> Boolean = { true },
    ): Prepared {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw NotImage(what)
        if (!complete(bounds.outMimeType)) throw Unreadable(what)
        val orientation = orientation(open)
        if (AttachRules.passThrough(bounds.outMimeType, bytes, bounds.outWidth, bounds.outHeight, orientation, limits)) {
            passThrough(open, out, bounds, limits)?.let { return it }
        }
        val animated = open().use { ImageMeta.animated(it, bounds.outMimeType) }
        val first = AttachRules.rungs(png = false, maxSide = limits.maxSide).first()
        var bitmap = decodeOriented(open, bounds.outWidth, bounds.outHeight, first.side, orientation) ?: throw NotImage(what)
        val png = bounds.outMimeType in ALPHA_TYPES && bitmap.hasAlpha() && hasTransparency(bitmap)
        val file = File(out.path + if (png) ".png" else ".jpg")
        try {
            for (rung in AttachRules.rungs(png, limits.maxSide)) {
                if (maxOf(bitmap.width, bitmap.height) > rung.side) {
                    val (w, h) = AttachRules.fitWithin(bitmap.width, bitmap.height, rung.side)
                    val smaller = Bitmap.createScaledBitmap(bitmap, w, h, true)
                    if (smaller !== bitmap) bitmap.recycle()
                    bitmap = smaller
                }
                write(bitmap, file, png, rung.quality)
                if (file.length() <= limits.maxBytes) {
                    return Prepared(file, if (png) "image/png" else "image/jpeg", bitmap.width, bitmap.height, firstFrame = animated)
                }
            }
        } finally {
            bitmap.recycle()
        }
        file.delete()
        throw TooBig(what)
    }

    /**
     * 原样交的一张：去掉说明写进 `out.<扩展名>`。写出来超过上限的大小（大小没查到、实际比报的大）、JPEG 的帧头不在核心读的那一截里、
     * 或者读不懂的，删掉交回 null，照重新编码的路子走。
     */
    private fun passThrough(open: () -> InputStream, out: File, bounds: BitmapFactory.Options, limits: PictureLimits): Prepared? {
        val mime = bounds.outMimeType
        val file = File(out.path + EXTENSIONS.getValue(mime))
        try {
            FileOutputStream(file).use { o ->
                when (mime) {
                    "image/png" -> open().use { ImageMeta.stripPng(it, o) }
                    "image/webp" -> ImageMeta.stripWebp(open, o)
                    "image/gif" -> open().use { it.copyTo(o, 64 * 1024) }
                    else -> {
                        val sofEnd = open().use { ImageMeta.stripJpeg(it, o) }
                        if (sofEnd !in 1..AttachRules.CORE_HEAD_BYTES) throw IOException("JPEG frame header out of reach")
                    }
                }
            }
        } catch (_: IOException) {
            file.delete()
            return null
        }
        if (file.length() > limits.maxBytes) {
            file.delete()
            return null
        }
        return Prepared(file, mime, bounds.outWidth, bounds.outHeight)
    }

    /** 显示用：长边解到不小于 [side]（2 的幂的降采样，不再精确缩放），照 EXIF 转正。解不开的交回 null。 */
    fun decode(file: File, side: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = AttachRules.sampleSize(bounds.outWidth, bounds.outHeight, side) }
        val raw = BitmapFactory.decodeFile(file.path, opts) ?: return null
        val o = if (bounds.outMimeType == "image/jpeg") orientation { file.inputStream() } else ExifInterface.ORIENTATION_NORMAL
        return rotate(raw, o, raw.width, raw.height)
    }

    /** 显示用：内存里的一张（工具结果里的 base64 图）。 */
    fun decode(bytes: ByteArray, side: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = AttachRules.sampleSize(bounds.outWidth, bounds.outHeight, side) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /** 内容地址（相册、相机、别的应用分享来的）的打开方式。 */
    fun opener(resolver: ContentResolver, uri: Uri): () -> InputStream = {
        resolver.openInputStream(uri) ?: throw IOException("cannot open $uri")
    }

    private fun decodeOriented(open: () -> InputStream, w: Int, h: Int, side: Int, orientation: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = AttachRules.sampleSize(w, h, side)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = open().use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val (tw, th) = AttachRules.fitWithin(raw.width, raw.height, side)
        return rotate(raw, orientation, tw, th)
    }

    /** 缩到 [tw]×[th]（转之前的宽高）并照 EXIF 的方向转正、翻转；一步做完，只多一张图的内存。 */
    private fun rotate(raw: Bitmap, orientation: Int, tw: Int, th: Int): Bitmap {
        val m = Matrix()
        if (tw != raw.width || th != raw.height) m.postScale(tw.toFloat() / raw.width, th.toFloat() / raw.height)
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(-90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(-90f)
        }
        if (m.isIdentity) return raw
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (out !== raw) raw.recycle()
        return out
    }

    /** EXIF 里的方向；读不了（不是 JPEG、没有 EXIF）的算正的。 */
    private fun orientation(open: () -> InputStream): Int = try {
        open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    } catch (_: RuntimeException) {
        ExifInterface.ORIENTATION_NORMAL
    }

    /** 真有透明的像素（PNG 解出来都带 alpha 通道，不透明的照 JPEG 编更小）。一行一行看，不整张拷出来。 */
    private fun hasTransparency(b: Bitmap): Boolean {
        val row = IntArray(b.width)
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            for (p in row) if (p ushr 24 != 0xFF) return true
        }
        return false
    }

    private fun write(b: Bitmap, file: File, png: Boolean, quality: Int) {
        FileOutputStream(file).use { out ->
            if (!b.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality, out)) {
                throw IOException("encode failed")
            }
        }
    }

    private val ALPHA_TYPES = setOf("image/png", "image/webp", "image/gif")
    private val EXTENSIONS = mapOf("image/png" to ".png", "image/jpeg" to ".jpg", "image/gif" to ".gif", "image/webp" to ".webp")
}
