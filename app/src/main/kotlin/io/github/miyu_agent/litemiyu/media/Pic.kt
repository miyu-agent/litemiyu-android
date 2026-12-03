package io.github.miyu_agent.litemiyu.media

/** 一张要显示的图从哪来：本机的文件，或者工具结果里的 base64。 */
sealed interface Pic {
    /** 缓存里认它的键（不含显示的大小）。 */
    val key: String

    data class Path(val path: String) : Pic {
        override val key: String get() = "f:$path"
    }

    /** 工具结果里的一张（[data] 是 base64）。键用长度和哈希，不把整段 base64 放进键里。 */
    data class Inline(val data: String, val mimeType: String) : Pic {
        override val key: String get() = "b:${data.length}:${data.hashCode()}"

        override fun toString(): String = "Inline($mimeType, ${data.length} chars)"
    }
}

/**
 * 一步里要显示的图（docs/02 第七节第 7 条）：工具结果里的图片内容块（[io.github.miyu_agent.litemiyu.engine.Step.pictures]）；
 * 读工具读了一张图、读成了的，照它的路径（核心 42127e6 不发图，只给路径）。时间线的界面照它画 [io.github.miyu_agent.litemiyu.ui.media.PictureThumb]。
 */
fun io.github.miyu_agent.litemiyu.engine.Step.shownPictures(): List<Pic> {
    val list = ArrayList<Pic>()
    for (p in pictures) list += Pic.Inline(p.data, p.mimeType)
    val path = path
    if (kind == io.github.miyu_agent.litemiyu.engine.StepKind.READ && status == io.github.miyu_agent.litemiyu.engine.StepStatus.DONE &&
        path != null && ImageRef.isImagePath(path)
    ) {
        list += Pic.Path(path)
    }
    return list
}
