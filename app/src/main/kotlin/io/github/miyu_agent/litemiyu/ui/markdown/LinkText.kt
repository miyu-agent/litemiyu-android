package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.DpOffset
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 带链接的一段字（docs/02 第八节第 2 条）：点链接用系统打开（[LinkAnnotation.Url]，`mailto:`、`tel:` 交给系统）；长按链接出一个
 * 菜单：复制链接、打开。长按别处照常（可以选字）。没有链接的段落不装手势。[onTextLayout] 排好以后交出排版的结果（出字的淡入用）。
 */
@Composable
fun LinkText(
    text: AnnotatedString,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    // 正在长的那一块不装长按的手势：每 50 毫秒换一次字，手势、量位置都要跟着重来，流式会变卡（实测 SCENE-LONG 主线程慢的帧
    // 30 → 62）；链接照样能点，长完了再能长按
    val streaming = LocalStreaming.current
    val hasLinks = !streaming && remember(text) { text.getLinkAnnotations(0, text.length).isNotEmpty() }
    if (!hasLinks) {
        Text(text, modifier, color = color, style = style, onTextLayout = onTextLayout ?: {})
        return
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // 行内代码里能点的文件路径：下面画一条细虚线（[dashesUnder]）
    val files = remember(text) {
        text.getLinkAnnotations(0, text.length).filter { (it.item as? LinkAnnotation.Url)?.url?.startsWith(FILE_LINK) == true }.map { it.start until it.end }
    }
    val dash = LocalLm.current.faint
    var menu by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    val copy = rememberCopier()
    val uri = LocalUriHandler.current
    val density = LocalDensity.current
    Box(modifier) {
        Text(
            text,
            color = color,
            style = style,
            onTextLayout = {
                layout = it
                onTextLayout?.invoke(it)
            },
            modifier = Modifier
                .drawBehind { if (files.isNotEmpty()) layout?.let { dashesUnder(it, files, dash) } }
                .pointerInput(text) {
                    awaitEachGesture {
                        // 先看（不拦）：按在链接上、按住不放够长按的时长才算；点一下照常交给链接
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val url = layout?.let { urlAt(text, it, down.position) } ?: return@awaitEachGesture
                        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(PointerEventPass.Initial) }
                        if (up != null) return@awaitEachGesture
                        menu = url to down.position
                        // 长按了链接：这一下后面的移动、松开都拦下，不再选字、不再当成点
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            e.changes.forEach { it.consume() }
                            if (e.changes.none { it.pressed }) break
                        }
                    }
                },
        )
        val m = menu
        DropdownMenu(
            expanded = m != null,
            onDismissRequest = { menu = null },
            offset = m?.let { with(density) { DpOffset(it.second.x.toDp(), 0.toDp()) } } ?: DpOffset.Zero,
            modifier = Modifier.testTag("link_menu"),
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.copy_link)) },
                onClick = {
                    m?.let { copy(it.first.removePrefix(FILE_LINK)) }
                    menu = null
                },
                modifier = Modifier.testTag("link_copy"),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.open_link)) },
                onClick = {
                    m?.let { openOrIgnore(uri, it.first) }
                    menu = null
                },
                modifier = Modifier.testTag("link_open"),
            )
        }
    }
}

/** 正在流式长的那一块里（[io.github.miyu_agent.litemiyu.ui.chat] 的 LiveAnswer 给）：段落不装长按链接的手势。 */
val LocalStreaming = staticCompositionLocalOf { false }

/** 按在哪个链接上：那个位置的字所在的链接的地址；不在链接上是 null。 */
private fun urlAt(text: AnnotatedString, layout: TextLayoutResult, at: Offset): String? {
    if (at.y < 0 || at.y > layout.size.height) return null
    val offset = layout.getOffsetForPosition(at)
    return text.getLinkAnnotations(offset, offset + 1).firstNotNullOfOrNull { (it.item as? LinkAnnotation.Url)?.url }
}

/** 用系统打开；手机上没有能打开它的应用（AndroidUriHandler 抛 IllegalArgumentException）时什么都不做，菜单照样收起。 */
private fun openOrIgnore(uri: androidx.compose.ui.platform.UriHandler, url: String) {
    try {
        uri.openUri(url)
    } catch (_: IllegalArgumentException) {
        // 没有能打开的应用：不弹错，链接还能复制
    }
}
