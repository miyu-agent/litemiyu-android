package io.github.miyu_agent.litemiyu.ui.theme

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 配色要用的颜色数学（不碰 Android，JVM 测试守着）：sRGB、OKLab/OKLCH、CIELAB 的明度 L*、WCAG 的对比度。
 *
 * 「色调」（tone）照 Material 3：就是 CIELAB 的 L*（0 黑、100 白）。两个颜色的对比度只由亮度定，所以色调差 40 以上的两个
 * 颜色对比度至少约 3:1、差 50 以上至少约 4.5:1，和色相、彩度无关；这是 Material 3 各个角色取固定色调的道理。
 * 色相和彩度用 OKLCH：比 CIELAB 的色相匀（蓝色降彩度时不偏紫），比 Material 的 HCT（CAM16）简单得多。
 * 颜色一律是 ARGB 的 Int（0xAARRGGBB），和 Android 的 `Color.toArgb()` 一样。
 */
object Tones {
    /** OKLCH：[l] 是 OKLab 的明度（0～1），[c] 彩度，[h] 色相（度，0～360）。 */
    data class Lch(val l: Double, val c: Double, val h: Double)

    fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    fun red(argb: Int) = (argb shr 16) and 0xFF
    fun green(argb: Int) = (argb shr 8) and 0xFF
    fun blue(argb: Int) = argb and 0xFF

    private fun linear(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun encode(v: Double): Int {
        val x = v.coerceIn(0.0, 1.0)
        val c = if (x <= 0.0031308) x * 12.92 else 1.055 * x.pow(1 / 2.4) - 0.055
        return (c * 255).roundToInt().coerceIn(0, 255)
    }

    /** WCAG 的相对亮度（0～1）。 */
    fun luminance(argb: Int): Double =
        0.2126 * linear(red(argb)) + 0.7152 * linear(green(argb)) + 0.0722 * linear(blue(argb))

    fun yToTone(y: Double): Double = if (y > 216.0 / 24389) 116 * cbrt(y) - 16 else y * 24389.0 / 27

    fun toneToY(tone: Double): Double = if (tone > 8) ((tone + 16) / 116).pow(3) else tone * 27.0 / 24389

    /** 颜色的色调（L*，0～100）。 */
    fun tone(argb: Int): Double = yToTone(luminance(argb))

    /** WCAG 的对比度（1～21）。 */
    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    fun oklch(argb: Int): Lch {
        val r = linear(red(argb))
        val g = linear(green(argb))
        val b = linear(blue(argb))
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val ll = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val aa = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        val h = Math.toDegrees(atan2(bb, aa)).let { if (it < 0) it + 360 else it }
        return Lch(ll, hypot(aa, bb), h)
    }

    /** OKLab → 线性的 sRGB（可能超出 0～1：那是 sRGB 画不出来的颜色）。 */
    private fun oklabToLinear(l: Double, a: Double, b: Double, out: DoubleArray) {
        val l1 = (l + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m1 = (l - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s1 = (l - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        out[0] = 4.0767416621 * l1 - 3.3077115913 * m1 + 0.2309699292 * s1
        out[1] = -1.2684380046 * l1 + 2.6097574011 * m1 - 0.3413193965 * s1
        out[2] = -0.0041960863 * l1 - 0.7034186147 * m1 + 1.7076147010 * s1
    }

    /** 线性 sRGB 的三个分量都在 0～1 里（留一点舍入的余地）。 */
    private fun inGamut(rgb: DoubleArray): Boolean = rgb.all { it >= -1e-4 && it <= 1 + 1e-4 }

    /**
     * 色相是 [hue]、彩度尽量是 [chroma]、色调正好是 [tone] 的颜色。sRGB 画不出来时降彩度（色相、色调不变）。
     * 做法：彩度定了，在 OKLab 的明度上二分，找亮度正好对上 [tone] 的那一点；那一点超出 sRGB 时，在彩度上二分，找画得出来的最大彩度。
     */
    fun solve(hue: Double, chroma: Double, tone: Double): Int {
        if (tone <= 0.0) return argb(0, 0, 0)
        if (tone >= 100.0) return argb(255, 255, 255)
        val y = toneToY(tone)
        val ca = cos(Math.toRadians(hue))
        val sa = sin(Math.toRadians(hue))
        val rgb = DoubleArray(3)
        fun at(c: Double) {
            var lo = 0.0
            var hi = 1.0
            repeat(32) {
                val mid = (lo + hi) / 2
                oklabToLinear(mid, c * ca, c * sa, rgb)
                if (0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2] < y) lo = mid else hi = mid
            }
            oklabToLinear((lo + hi) / 2, c * ca, c * sa, rgb)
        }
        at(chroma)
        if (!inGamut(rgb)) {
            var lo = 0.0
            var hi = chroma
            repeat(24) {
                val mid = (lo + hi) / 2
                at(mid)
                if (inGamut(rgb)) lo = mid else hi = mid
            }
            at(lo)
        }
        return argb(encode(rgb[0]), encode(rgb[1]), encode(rgb[2]))
    }

    /** 两个色相之间的角度差（0～180）。 */
    fun hueDistance(a: Double, b: Double): Double {
        val d = abs(a - b) % 360
        return if (d > 180) 360 - d else d
    }
}
