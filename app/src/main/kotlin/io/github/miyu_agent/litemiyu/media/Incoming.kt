package io.github.miyu_agent.litemiyu.media

import java.util.Locale

/**
 * 粘贴、输入法送图、拖进来、分享进来的东西怎么落（docs/02 第七节第 6 条「别的路」）：都落到附件区那一套（[Attacher.addIncoming]），
 * 不另造一套。不碰 Android：地址的类型由调的一方查好交进来，单元测试直接测。
 *
 * 照终端（lm2-ui `app/paste.rs`：剪贴板里有复制的文件、有图的收成块，「有图的不再读字」）和 miyu-web（`attachments/index.js`：
 * 粘的是文件的收进附件区、`preventDefault`，是字的照旧）：一次交来的里面有地址的，地址收进附件区、同来的字不要；只有字的照常进输入框。
 */
object Incoming {
    /** 从哪来：长按粘贴和实体键盘 Ctrl+V（[PASTE]）、输入法里选的图片和表情包（[KEYBOARD]）、分屏和小窗时拖进来（[DROP]）。 */
    enum class Source { PASTE, KEYBOARD, DROP }

    /** 交来的一项：[uri] 是地址（只有字的是 null），[mime] 是它的类型（查不到的 null），[text] 是字。 */
    data class Piece<U>(val uri: U?, val mime: String?, val text: String?)

    /**
     * 怎么落：[pictures] 进附件区当图（应用编好），[files] 拷进工作目录的「附件」当文件，[append] 接在输入框里已有的字后面，
     * [asFile] 是太长（[isLongText]）、不进输入框而转成一个文本附件的字，[leaveText] 为真时这一回不归附件区管，交还给文本框照常粘
     * （字插在光标处）。
     */
    data class Plan<U>(
        val pictures: List<U>,
        val files: List<U>,
        val append: String?,
        val leaveText: Boolean,
        val asFile: String? = null,
    )

    /**
     * 粘贴、拖进来、分享进来的字超过这么多字符（按码点算，一个表情算一个）就不进输入框，转成一个 `.txt` 附件（[pastedName]）。
     * 量法：模拟器（软件渲染）上粘 1 千、1 万、2 万、3 万、5 万、10 万字，粘贴后几帧里最长的一帧；定在粘贴那一下大约还不到 100 毫秒
     * 的量级上，数字见 docs/02 第七节第 6 条。不悄悄截断：超过的整段进附件，一个字不少。
     */
    const val LONG_TEXT_CHARS = 20_000

    /** 这段字太长、要转成附件吗（超过 [LONG_TEXT_CHARS] 个字符；带表情的按码点算）。 */
    fun isLongText(text: String): Boolean = text.length > LONG_TEXT_CHARS && text.codePointCount(0, text.length) > LONG_TEXT_CHARS

    /** 转成附件的字叫什么：`pasted-年月日-时分秒.txt`，照这台设备的时刻；不写语言，文件名到哪都认得（同 miyu-web `pastedName`）。 */
    fun pastedName(at: java.util.Calendar): String = String.format(
        Locale.ROOT, "pasted-%04d%02d%02d-%02d%02d%02d.txt",
        at.get(java.util.Calendar.YEAR), at.get(java.util.Calendar.MONTH) + 1, at.get(java.util.Calendar.DAY_OF_MONTH),
        at.get(java.util.Calendar.HOUR_OF_DAY), at.get(java.util.Calendar.MINUTE), at.get(java.util.Calendar.SECOND),
    )

    fun <U> plan(source: Source, pieces: List<Piece<U>>): Plan<U> {
        val linked = pieces.filter { it.uri != null }
        if (linked.isNotEmpty()) {
            val (pics, files) = linked.partition { isPicture(it.mime) }
            return Plan(pics.mapNotNull { it.uri }, files.mapNotNull { it.uri }, append = null, leaveText = false)
        }
        val text = pieces.mapNotNull { it.text?.takeIf(String::isNotBlank) }.joinToString("\n").ifEmpty { null }
        // 太长的字不进输入框（粘贴那一下卡、输入框一直重排），整段转成一个文本附件
        if (text != null && isLongText(text)) return Plan(emptyList(), emptyList(), append = null, leaveText = false, asFile = text)
        // 只有字：粘贴、输入法的交还给文本框（插在光标处，同平常）；拖进来的不一定落在输入框上，接在输入框的字后面
        if (source != Source.DROP) return Plan(emptyList(), emptyList(), append = null, leaveText = true)
        return Plan(emptyList(), emptyList(), append = text, leaveText = false)
    }

    /**
     * 应用自己编得了的图（[ImageCodec]：BitmapFactory 解得开的）：PNG、JPEG、GIF、WebP、BMP；HEIC、HEIF 从 Android 9（API 28）、
     * AVIF 从 Android 12（API 31）起。GIF、WebP 核心本来也收，应用照样编成 JPEG、PNG（动图只留第一帧）。别的（SVG、TIFF、
     * 查不到类型的）当文件拷进工作目录，让 AI 用自己的工具读，不说「不是图片」就丢掉。
     */
    fun isPicture(mime: String?, sdk: Int = Int.MAX_VALUE): Boolean {
        val m = mime?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim() ?: return false
        return when (m) {
            "image/png", "image/jpeg", "image/jpg", "image/pjpeg", "image/gif", "image/webp", "image/bmp", "image/x-ms-bmp" -> true
            "image/heic", "image/heif", "image/heic-sequence", "image/heif-sequence" -> sdk >= 28
            "image/avif" -> sdk >= 31
            else -> false
        }
    }

    /**
     * 地址自己查不到类型时照整份交来的说明猜：说明里只有一种不是字的类型的就是它（输入法交来的、只带一张图的剪贴板）。
     */
    fun fallbackType(types: List<String>): String? = types.filterNot { it.startsWith("text/") }.distinct().singleOrNull()

    /** 分享进来的、拖进来的字接在输入框里已有的字后面：框里空着的直接放；有字的另起一行（已经在行首的不再多空一行）。 */
    fun appendText(now: String, add: String): String = when {
        now.isBlank() -> add
        now.endsWith("\n") -> now + add
        else -> "$now\n$add"
    }
}
