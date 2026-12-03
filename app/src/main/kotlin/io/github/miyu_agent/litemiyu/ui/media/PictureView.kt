package io.github.miyu_agent.litemiyu.ui.media

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.media.AttachRules
import io.github.miyu_agent.litemiyu.media.ImageMemory
import io.github.miyu_agent.litemiyu.media.Pic
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 点了一张图：全屏看（[ImageViewer]）。对话页提供；别处（没提供时）点了什么都不做。 */
val LocalPictureViewer = staticCompositionLocalOf<(Pic) -> Unit> { {} }

/** 一张图解到哪一步了。 */
sealed interface PicState {
    data object Loading : PicState
    data class Ready(val bitmap: Bitmap) : PicState
    data object Broken : PicState
}

/**
 * 读一张图：缓存里有的马上有，没有的在 IO 线程上解（长边解到 [sidePx] 所在的那一档，[AttachRules.bucket]）。
 * 不持有图：滚出屏幕、这一行被丢掉以后，缓存挤掉它时就能被回收。
 */
@Composable
fun rememberPicture(pic: Pic, sidePx: Int): PicState {
    val side = AttachRules.bucket(sidePx)
    val state by produceState(ImageMemory.peek(pic, side)?.let { PicState.Ready(it) } ?: PicState.Loading, pic.key, side) {
        if (value is PicState.Ready) return@produceState
        val b = withContext(Dispatchers.IO) { ImageMemory.load(pic, side) }
        value = if (b != null) PicState.Ready(b) else PicState.Broken
    }
    return state
}

/**
 * 画一张图：[crop] 为真时铺满给的框（缩略图、格子），否则照原比例放进框里。解的时候是一块底色，解不开的画一个图片的图标。
 * [onClick] 不是 null 时可以点。
 */
@Composable
fun PictureView(
    state: PicState,
    modifier: Modifier = Modifier,
    crop: Boolean = true,
    description: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val clickable = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    when (state) {
        is PicState.Ready -> {
            val image = remember(state.bitmap) { state.bitmap.asImageBitmap() }
            Image(
                image,
                description,
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
                modifier = modifier.then(clickable),
            )
        }
        PicState.Loading -> Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).then(clickable))
        PicState.Broken -> Box(
            modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).then(clickable),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MediaIcons.Image, description, tint = LocalLm.current.faint, modifier = Modifier.size(24.dp))
        }
    }
}
