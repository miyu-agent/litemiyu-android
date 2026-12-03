package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.media.Pic

/**
 * 一张图的缩略图，点开全屏看（[LocalPictureViewer]）：照原比例放进 [maxWidth]×[maxHeight] 以内，圆角。解码在后台、按显示的大小
 * 降采样（[rememberPicture]）。时间线里工具结果的图（[io.github.miyu_agent.litemiyu.media.shownPictures]）用它画。
 */
@Composable
fun PictureThumb(pic: Pic, modifier: Modifier = Modifier, maxWidth: Dp = 280.dp, maxHeight: Dp = 240.dp, description: String? = null) {
    val open = LocalPictureViewer.current
    val px = with(LocalDensity.current) { maxOf(maxWidth, maxHeight).roundToPx() }
    val state = rememberPicture(pic, px)
    val ratio = (state as? PicState.Ready)?.bitmap?.let { it.width.toFloat() / it.height } ?: 1.6f
    PictureView(
        state,
        crop = false,
        description = description ?: stringResource(R.string.attach_picture),
        onClick = { open(pic) },
        modifier = modifier
            .widthIn(max = maxWidth)
            .heightIn(max = maxHeight)
            .aspectRatio(ratio)
            .clip(PicShape)
            .testTag("picture_thumb"),
    )
}
