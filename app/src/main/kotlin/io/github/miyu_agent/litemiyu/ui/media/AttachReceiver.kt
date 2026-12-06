package io.github.miyu_agent.litemiyu.ui.media

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.media.Incoming
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「＋」以外把图、文件送进输入框的三条路（docs/02 第七节第 6 条「别的路」），一个入口接住（Compose 的 `contentReceiver`，官方的做法）：
 * 输入框里长按「粘贴」和实体键盘 Ctrl+V（文本框只在这时读剪贴板）、输入法里选的图片和表情包（`commitContent`，有了这个入口文本框告诉
 * 输入法什么都收）、分屏和小窗时从别的应用拖进对话页（整页都是放的地方）。怎么落照 [Incoming.plan]：有地址的收进附件区
 * （[Attacher.addIncoming]：张数、大小的上限，读不了的、不是图的说法都是附件区原来那一套），只有字的照常粘。
 *
 * 挂在对话页最外面那一层上：它里面的文本框（输入框、提问的抽屉里写字的那一格）粘贴、收输入法的图都先问它。
 */
@OptIn(ExperimentalFoundationApi::class)
class AttachReceiver internal constructor(
    private val attacher: Attacher,
    private val resolver: ContentResolver,
    private val input: TextFieldState,
    private val cwd: () -> String,
) : ReceiveContentListener {
    /** 拖着东西悬在对话页上（[DropHint] 照它出来）。 */
    var hovering by mutableStateOf(false)
        private set

    val modifier: Modifier = Modifier.contentReceiver(this)

    override fun onDragEnter() {
        hovering = true
    }

    override fun onDragExit() {
        hovering = false
    }

    override fun onDragEnd() {
        hovering = false
    }

    override fun onReceive(transferableContent: TransferableContent): TransferableContent? {
        hovering = false
        val source = when (transferableContent.source) {
            TransferableContent.Source.Keyboard -> Incoming.Source.KEYBOARD
            TransferableContent.Source.DragAndDrop -> Incoming.Source.DROP
            else -> Incoming.Source.PASTE
        }
        val clip = transferableContent.clipEntry.clipData
        val description = clip.description
        val types = (0 until description.mimeTypeCount).map { description.getMimeType(it) }
        val pieces = (0 until clip.itemCount).map { i ->
            val item = clip.getItemAt(i)
            val uri: Uri? = item.uri
            Incoming.Piece(uri, uri?.let { typeOf(it) ?: Incoming.fallbackType(types) }, item.text?.toString())
        }
        val plan = Incoming.plan(source, pieces)
        // 太长的字转成附件；附件已经到上限收不下时，字照常处理（粘贴交还给文本框、拖进来的接在后面），不丢
        val asFile = plan.asFile
        if (asFile != null) {
            if (attacher.addText(asFile, cwd())) return null
            if (source != Incoming.Source.DROP) return transferableContent
            input.setTextAndPlaceCursorAtEnd(Incoming.appendText(input.text.toString(), asFile))
            return null
        }
        if (plan.leaveText) return transferableContent
        if (plan.pictures.isNotEmpty() || plan.files.isNotEmpty()) attacher.addIncoming(plan.pictures, plan.files, cwd())
        plan.append?.let { input.setTextAndPlaceCursorAtEnd(Incoming.appendText(input.text.toString(), it)) }
        return null
    }

    private fun typeOf(uri: Uri): String? = try {
        resolver.getType(uri)
    } catch (_: RuntimeException) {
        // 有的提供者不给查（没给权限、已经不在了）：照整份的说明猜
        null
    }

    companion object {
        /** 这台手机编得了的图（[Incoming.isPicture]）。 */
        fun isPicture(mime: String?): Boolean = Incoming.isPicture(mime, Build.VERSION.SDK_INT)
    }
}

/**
 * 对话页的 [AttachReceiver]：[cwd] 是现在会话的工作目录（文件拷到它下面的「附件」里，同「＋」的「文件」）。顺带接住别的应用分享来的字
 * （[Attacher.text]）：接在输入框里已有的字后面（[Incoming.appendText]），不发。页面在前台（RESUMED）时才拿走这段字：分享进来时
 * 这一页可能还停着（singleTask，先 onNewIntent 再回到前台）。
 */
@Composable
fun rememberAttachReceiver(attacher: Attacher, input: TextFieldState, cwd: String): AttachReceiver {
    val resolver = LocalContext.current.contentResolver
    val dir by rememberUpdatedState(cwd)
    val sharedText by attacher.text.collectAsState()
    val lifeState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val resumed = lifeState.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(sharedText, resumed) {
        if (!resumed) return@LaunchedEffect
        val t = attacher.takeText() ?: return@LaunchedEffect
        input.setTextAndPlaceCursorAtEnd(Incoming.appendText(input.text.toString(), t))
    }
    return remember(attacher, input, resolver) { AttachReceiver(attacher, resolver, input) { dir } }
}

/**
 * 拖着东西悬在对话页上时盖一层（照 miyu-web 附件包的 `.attach-drop`：整页淡成几乎看不清，正中一个「文件加号」和「把文件拖到这里」；
 * 拖出去、松开以后淡出）。不接触摸，放还是由下面那一层收。
 */
@Composable
fun DropHint(visible: Boolean, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(Motion.SHORT)),
        exit = fadeOut(tween(Motion.SHORT)),
        modifier = modifier,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f))
                .testTag("drop_hint"),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(MediaIcons.FilePlus, null, tint = c.text, modifier = Modifier.size(48.dp))
                Text(stringResource(R.string.attach_drop_here), color = c.text, style = BodyStyle)
            }
        }
    }
}
