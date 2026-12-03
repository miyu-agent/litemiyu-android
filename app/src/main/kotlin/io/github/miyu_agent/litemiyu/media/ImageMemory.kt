package io.github.miyu_agent.litemiyu.media

import android.graphics.Bitmap
import android.util.LruCache
import kotlin.io.encoding.Base64

/**
 * 解好的图的内存缓存：按字节数封顶（进程可用内存的 1/8，最多 32 MB），挤出去的就放手（没人显示时由垃圾回收收走，不手动
 * recycle：可能还画在屏幕上）。键是 [Pic.key] 加降采样后的长边。解码在调用的那条线程上（界面里在 IO 线程）。
 */
object ImageMemory {
    private val cache = object : LruCache<String, Bitmap>(budget()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private fun budget(): Int = minOf(Runtime.getRuntime().maxMemory() / 8, 32L * 1024 * 1024).toInt()

    /** 缓存里有的（不解码）。 */
    fun peek(pic: Pic, side: Int): Bitmap? = cache.get(key(pic, side))

    /** 取一张，没有就解（长边不小于 [side]）。解不开的交回 null。 */
    fun load(pic: Pic, side: Int): Bitmap? {
        val k = key(pic, side)
        cache.get(k)?.let { return it }
        val b = when (pic) {
            is Pic.Path -> ImageCodec.decode(java.io.File(pic.path), side)
            is Pic.Inline -> try {
                ImageCodec.decode(Base64.Default.decode(pic.data), side)
            } catch (_: IllegalArgumentException) {
                null
            }
        } ?: return null
        // 比整个缓存的一半还大的不放进来（全屏看大图时），免得把别的全挤掉。
        if (b.allocationByteCount <= cache.maxSize() / 2) cache.put(k, b)
        return b
    }

    /** 这个文件变了（同一个路径换了内容）：它的几种大小都扔掉。 */
    fun forget(path: String) {
        val prefix = "f:$path@"
        for (k in cache.snapshot().keys) if (k.startsWith(prefix)) cache.remove(k)
    }

    /** 现在占了多少字节（量内存时看）。 */
    fun size(): Int = cache.size()

    private fun key(pic: Pic, side: Int) = "${pic.key}@$side"
}
