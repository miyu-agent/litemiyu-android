package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ProviderList

/**
 * 发图时当前的模型看不看得了图（docs/02 第七节第 6 条）。结论全来自核心：会话的模型（`供应商/模型`）在 `providers/list` 里的
 * `images`，和默认的看图模型（`vision`）。核心照它的规矩处理（看图模型转述，或者只给模型文件名和路径），界面只照这个说一句。
 * ACP 上核心不发这条提示（终端界面发送时显示 `unseen` 那一句），所以应用照核心给的这两个数自己写。
 */
sealed interface VisionHint {
    /** 看得了图，或者不知道（列表还没取到、模型不在列表里）：不说。 */
    data object None : VisionHint

    /** 看不了图，由看图模型 [vision]（`供应商/模型`）转述。 */
    data class Described(val vision: String) : VisionHint

    /** 看不了图，也没配看图模型：模型只收到图的文件名和路径。 */
    data object NamesOnly : VisionHint

    companion object {
        fun of(model: String?, providers: ProviderList?): VisionHint {
            if (model == null || providers == null) return None
            val slash = model.indexOf('/')
            if (slash <= 0) return None
            val p = providers.providers.firstOrNull { it.id == model.substring(0, slash) } ?: return None
            val m = p.models.firstOrNull { it.id == model.substring(slash + 1) } ?: return None
            if (m.images) return None
            val vision = providers.vision
            return if (vision.isNullOrEmpty()) NamesOnly else Described(vision)
        }
    }
}
