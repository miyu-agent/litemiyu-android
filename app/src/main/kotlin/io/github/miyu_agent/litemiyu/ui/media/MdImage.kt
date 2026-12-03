package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.media.ImageRef
import io.github.miyu_agent.litemiyu.media.Pic
import io.github.miyu_agent.litemiyu.media.WebImages
import io.github.miyu_agent.litemiyu.ui.chat.LabelStyle
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 回答里的图要的几样（对话页提供）：会话的工作目录、允许显示的本机目录（工作目录、共享存储的根）、网上的图的状态和「加载」。
 * 没提供时（别的页面里的 Markdown）图照链接写。
 */
class MdImages(val cwd: String, val roots: List<String>, val web: WebImages, val loadWeb: (String) -> Unit)

val LocalMdImages = staticCompositionLocalOf<MdImages?> { null }

/** 回答里引用的一张图（docs/02 第七节第 7 条）。交回 false 表示这里不画它（照链接写）。 */
@Composable
fun MdImage(url: String, alt: String, modifier: Modifier = Modifier): Boolean {
    val ctx = LocalMdImages.current ?: return false
    val ref = remember(url, ctx.cwd) { ImageRef.classify(url, ctx.cwd, ctx.roots) }
    when (ref) {
        is ImageRef.Local -> LocalPicture(ref.path, alt, modifier)
        is ImageRef.Remote -> when (val s = ctx.web.states[ref.url]) {
            is WebImages.State.Loaded -> LocalPicture(s.path, alt, modifier)
            else -> WebPlaceholder(ref, alt, s, modifier) { ctx.loadWeb(ref.url) }
        }
        is ImageRef.Other -> return false
    }
    return true
}

/** 本机的一张：照原比例，宽铺满正文（最多屏宽），高最多 360dp；点了全屏看。文件不在、读不了的写一行说明。 */
@Composable
private fun LocalPicture(path: String, alt: String, modifier: Modifier) {
    val open = LocalPictureViewer.current
    val pic = remember(path) { Pic.Path(path) }
    val px = LocalWindowInfo.current.containerSize.width
    val state = rememberPicture(pic, px)
    if (state is PicState.Broken) {
        Row(modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(MediaIcons.Image, null, tint = LocalLm.current.faint, modifier = Modifier.size(18.dp))
            Text(
                "  " + stringResource(R.string.attach_image_unreadable, alt.ifBlank { path.substringAfterLast('/') }),
                color = LocalLm.current.dim,
                style = SmallStyle,
            )
        }
        return
    }
    val bitmap = (state as? PicState.Ready)?.bitmap
    val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: 1.6f
    val maxH = 360.dp
    // 不放大：一个像素最多画成 1dp（同网页里图片的 CSS 像素），小图标不会被撑满整行。
    val maxW = with(LocalDensity.current) { (maxH.toPx() * ratio).toDp() }.let { w -> bitmap?.let { minOf(w, it.width.dp) } ?: w }
    PictureView(
        state,
        crop = false,
        description = alt.ifBlank { null },
        onClick = { open(pic) },
        modifier = modifier
            .widthIn(max = maxW)
            .fillMaxWidth()
            .heightIn(max = maxH)
            .aspectRatio(ratio)
            .clip(PicShape)
            .testTag("md_picture"),
    )
}

/** 网上的一张：默认不加载，一格「图片 · 点击加载」加地址的主机名；正在加载、加载不成的照实写。 */
@Composable
private fun WebPlaceholder(ref: ImageRef.Remote, alt: String, state: WebImages.State?, modifier: Modifier, onLoad: () -> Unit) {
    val c = LocalLm.current
    val loading = state is WebImages.State.Loading
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(PicShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = !loading, onClickLabel = stringResource(R.string.attach_web_load), onClick = onLoad)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("web_picture"),
    ) {
        if (loading) Spinner() else Icon(MediaIcons.Image, null, tint = c.accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val title = when (state) {
                WebImages.State.Loading -> stringResource(R.string.attach_web_loading)
                is WebImages.State.Failed -> stringResource(
                    when (state.reason) {
                        WebImages.Reason.TOO_BIG -> R.string.attach_web_too_big
                        WebImages.Reason.NOT_IMAGE -> R.string.attach_web_not_image
                        WebImages.Reason.REFUSED -> R.string.attach_web_refused
                        WebImages.Reason.NETWORK -> R.string.attach_web_failed
                    },
                )
                else -> stringResource(R.string.attach_web_tap)
            }
            Text(title, color = if (state is WebImages.State.Failed) c.warn else c.text, style = LabelStyle)
            Text(
                listOf(ref.host, alt).filter { it.isNotBlank() }.joinToString(" · "),
                color = c.dim,
                style = SmallStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Spinner() = io.github.miyu_agent.litemiyu.ui.chat.TlSpinner(LocalLm.current.accent, 22.dp)
