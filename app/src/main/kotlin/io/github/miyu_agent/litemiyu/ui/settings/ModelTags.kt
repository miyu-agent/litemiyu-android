package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ProviderModel

/**
 * 一个模型后面标的几个字（终端设置「供应商和模型」的 `tags`）：能看图「图」、手动加的「自定义」、选不了的「不可选」。
 * 供应商页的模型列表、设置里选默认模型、首次引导和添加供应商以后选默认模型都用这一个，同一份 `providers/list` 的数据
 * （改了模型的资料以后核心重报，几处一起变）。
 */
@Composable
fun modelTags(m: ProviderModel): List<String> = listOfNotNull(
    stringResource(R.string.tag_images).takeIf { m.images },
    stringResource(R.string.tag_custom).takeIf { m.custom },
    stringResource(R.string.tag_not_selectable).takeIf { !m.selectable },
)
