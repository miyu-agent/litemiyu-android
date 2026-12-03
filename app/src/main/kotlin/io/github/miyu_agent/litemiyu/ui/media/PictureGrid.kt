package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.media.Pic
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 用户的话里的图（docs/02 第七节第 7 条；本机的文件，或者载入旧会话时核心带着数据重放的）：一张时大一点、照原比例（宽最多 [ONE_WIDTH]，高在 [ONE_MIN]～[ONE_MAX] 之间）；
 * 多张时排成格子（两张、四张一行两个，别的一行三个），每格是正方形、铺满。点了全屏看。
 */
@Composable
fun PictureGrid(pics: List<Pic>, modifier: Modifier = Modifier) {
    val open = LocalPictureViewer.current
    val description = stringResource(R.string.attach_picture)
    if (pics.size == 1) {
        val pic = pics[0]
        val px = with(LocalDensity.current) { ONE_WIDTH.roundToPx() }
        val state = rememberPicture(pic, px)
        val ratio = (state as? PicState.Ready)?.bitmap?.let { it.width.toFloat() / it.height }
        PictureView(
            state,
            description = description,
            onClick = { open(pic) },
            modifier = modifier
                .width(ONE_WIDTH)
                .heightIn(min = ONE_MIN, max = ONE_MAX)
                .aspectRatio(ratio?.coerceIn(ONE_WIDTH / ONE_MAX, ONE_WIDTH / ONE_MIN) ?: 1f)
                .clip(PicShape)
                .testTag("bubble_picture"),
        )
        return
    }
    val perRow = if (pics.size == 2 || pics.size == 4) 2 else 3
    val cell = if (perRow == 2) 116.dp else 84.dp
    val px = with(LocalDensity.current) { cell.roundToPx() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in pics.chunked(perRow)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (pic in row) {
                    PictureView(
                        rememberPicture(pic, px),
                        description = description,
                        onClick = { open(pic) },
                        modifier = Modifier.size(cell).clip(PicShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).testTag("bubble_picture"),
                    )
                }
            }
        }
    }
}

/**
 * 画不出来的图的占位：[gone] 为真是载入旧会话时核心说文件已经不在了（「N 张图片已经不在了」），否则是旧的核心不重放图、只说带过
 * 几张（「N 张图片（历史记录里不保留）」）。
 */
@Composable
fun PicturePlaceholder(count: Int, modifier: Modifier = Modifier, gone: Boolean = false) {
    val c = LocalLm.current
    Box(
        modifier
            .clip(PicShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(MediaIcons.Image, null, tint = c.dim, modifier = Modifier.size(18.dp))
            Text(
                "  " + pluralStringResource(if (gone) R.plurals.attach_pictures_gone else R.plurals.attach_pictures_not_kept, count, count),
                color = c.dim,
                style = SmallStyle,
            )
        }
    }
}

private val ONE_WIDTH: Dp = 220.dp
private val ONE_MIN: Dp = 110.dp
private val ONE_MAX: Dp = 300.dp
val PicShape = RoundedCornerShape(14.dp)
