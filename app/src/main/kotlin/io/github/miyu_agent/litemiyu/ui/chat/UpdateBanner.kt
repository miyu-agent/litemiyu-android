package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.UpdateOffer
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 有新版（[io.github.miyu_agent.litemiyu.platform.UpdateCheck]）：一行「有新版本：2026.12.2」、一句说明，下面一排按钮靠右：
 * 「跳过此版本」「以后再说」只有字、在左，「下载」在最右（docs/02 第四节「按钮的位置」）。「下载」用浏览器打开给这台手机的安装包
 * （没有的打开发行页），应用里不下载、不装。跳过了的（设置里手动查时才看得到）写「已跳过」，按钮换成「取消跳过」。
 * 样子同 [FreezeBanner]：贴在输入框上面那一叠里（[DockBanners]），不弹盖住页面的对话框，不挡打字；设置的「关于」里也用它。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateBanner(offer: UpdateOffer, onSkip: () -> Unit, onUnskip: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp)
            .testTag("update_banner"),
    ) {
        val version = offer.release.version
        Text(
            stringResource(if (offer.skipped) R.string.update_found_skipped else R.string.update_found, version),
            color = c.text,
            style = LabelStyle,
            modifier = Modifier.padding(end = 10.dp).testTag("update_version"),
        )
        Text(
            stringResource(if (offer.release.apk != null) R.string.update_why else R.string.update_why_page),
            color = c.dim,
            style = SmallStyle,
            modifier = Modifier.padding(top = 2.dp, end = 10.dp),
        )
        // 一排放不下（字体放大、英文长）时折到下一行，仍然靠右
        FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            if (offer.skipped) {
                TextButton(onClick = onUnskip, modifier = Modifier.testTag("update_unskip")) { Text(stringResource(R.string.update_unskip)) }
            } else {
                TextButton(onClick = onSkip, modifier = Modifier.testTag("update_skip")) { Text(stringResource(R.string.update_skip)) }
                TextButton(onClick = onClose, modifier = Modifier.testTag("update_later")) { Text(stringResource(R.string.update_later)) }
            }
            TextButton(
                onClick = {
                    try {
                        uri.openUri(offer.release.download)
                    } catch (_: IllegalArgumentException) {
                        // 手机上没有能打开网页的应用（AndroidUriHandler 抛这个）
                        Flash.show(context, R.string.update_no_browser)
                    }
                },
                modifier = Modifier.testTag("update_download"),
            ) { Text(stringResource(R.string.update_download)) }
        }
    }
}
