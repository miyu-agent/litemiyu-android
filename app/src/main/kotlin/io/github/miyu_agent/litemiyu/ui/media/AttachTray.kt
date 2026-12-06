package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Attachment
import io.github.miyu_agent.litemiyu.engine.VisionHint
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.media.Pic
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入框上面的附件区（docs/02 第七节第 6 条）：图一排缩略图（每张右上角一个叉），文件一个个小条；横着排不下的横向滚。
 * 当前的模型看不了图时说一句核心会怎么处理（[hint]）：平常在缩略图下面；矮窗口里（横屏、分屏，docs/02 第二十八节第 1 条）缩略图缩到
 * [THUMB_SHORT]、这一句挪到缩略图右边同一行，附件区只占一行小图的高。没有附件时什么都不画。
 */
@Composable
fun AttachTray(drafts: List<Attacher.Draft>, hint: VisionHint, onRemove: (Long) -> Unit, modifier: Modifier = Modifier) {
    if (drafts.isEmpty()) return
    val c = LocalLm.current
    val compact = WindowFit.short()
    Column(modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).testTag("attach_tray")) {
        val (pics, files) = drafts.partition {
            (it as? Attacher.Draft.Working)?.picture == true || (it as? Attacher.Draft.Ready)?.attachment is Attachment.Picture
        }
        val unseen: @Composable (Modifier) -> Unit = { m ->
            Text(
                // 终端发图时的那一句（file_block.unseen），看图模型转述、只给文件名两种情况是同一句
                stringResource(R.string.attach_unseen),
                color = c.warn,
                style = SmallStyle,
                modifier = m.testTag("vision_hint"),
            )
        }
        val warn = pics.isNotEmpty() && hint != VisionHint.None
        if (pics.isNotEmpty()) {
            if (compact) {
                // 小图和那一句各占一半以内：图少时图只占自己的宽，那一句拿剩下的；图多时图那一截横向滚
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Thumbs(pics, THUMB_SHORT, onRemove, Modifier.weight(1f, fill = false))
                    if (warn) unseen(Modifier.weight(1f).padding(start = 10.dp))
                }
            } else {
                Thumbs(pics, THUMB, onRemove)
            }
        }
        if (files.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = if (pics.isNotEmpty()) 8.dp else 0.dp).horizontalScroll(rememberScrollState()),
            ) {
                for (d in files) {
                    when (d) {
                        is Attacher.Draft.Working -> FileChip(d.name, -1, working = true)
                        is Attacher.Draft.Ready -> (d.attachment as? Attachment.File)?.let { f ->
                            FileChip(f.name, f.size, onRemove = { onRemove(d.id) })
                        }
                    }
                }
            }
        }
        if (warn && !compact) unseen(Modifier.padding(top = 6.dp, start = 4.dp))
    }
}

/** 一排缩略图（边长 [size] dp），排不下横向滚；还在处理的是一个转圈的方块。 */
@Composable
private fun Thumbs(pics: List<Attacher.Draft>, size: Int, onRemove: (Long) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val open = LocalPictureViewer.current
    val px = with(LocalDensity.current) { size.dp.roundToPx() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.horizontalScroll(rememberScrollState())) {
        for (d in pics) {
            if (d is Attacher.Draft.Ready) {
                Box(Modifier.size(size.dp)) {
                    val pic = Pic.Path(d.attachment.path)
                    PictureView(
                        rememberPicture(pic, px),
                        description = stringResource(R.string.attach_picture),
                        onClick = { open(pic) },
                        modifier = Modifier.size(size.dp).clip(PicShape).background(c.panel).testTag("tray_picture"),
                    )
                    RemoveDot(Modifier.align(Alignment.TopEnd)) { onRemove(d.id) }
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(size.dp).clip(PicShape).background(c.panel),
                ) { CircularProgressIndicator(strokeWidth = 2.dp, color = c.accent, modifier = Modifier.size(22.dp)) }
            }
        }
    }
}

/**
 * 「＋」点开的菜单（docs/02 第八节第 2 条）：能做的事一项一行，图标加文字，从「＋」的位置弹出来。上面是附件（图片、拍照、文件），
 * 一条细线下面是额外的功能：跳转消息、文件修改（docs/02 第十四节第 5 条，从「这个会话」面板挪过来）、能撤回时（[onUndoLast]）
 * 「撤回上一轮」、更换工作目录（[canChangeDir] 为假时是灰的，下面一行说明为什么），没有文件权限时（[showGrant]）再加「允许访问所有文件」。
 * 以后别的功能也往这里加。
 */
@Composable
fun AttachMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onPictures: () -> Unit,
    onCamera: () -> Unit,
    onFiles: () -> Unit,
    canChangeDir: Boolean,
    onChangeDir: () -> Unit,
    showGrant: Boolean,
    onGrant: () -> Unit,
    onJump: () -> Unit,
    onEdits: () -> Unit,
    onUndoLast: (() -> Unit)? = null,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        // 不抢焦点（docs/02 第十一节第 15 条）：键盘开着时点「＋」键盘不收，输入框的焦点和打了的字都不动；本来没开的也不弹出来。
        // 点别处照旧收起菜单（非焦点的弹窗收得到窗口外面的点击）；返回键由 [AttachPlus] 收。
        properties = PopupProperties(focusable = false),
        shape = RoundedCornerShape(16.dp),
        // 菜单是另一个窗口：测试脚本照 resource-id 找里面的项，这里也要打开。
        modifier = Modifier.widthIn(min = 220.dp).semantics { testTagsAsResourceId = true }.testTag("attach_menu"),
    ) {
        Item(R.string.attach_pictures, MediaIcons.Image, "attach_pictures") { onDismiss(); onPictures() }
        Item(R.string.attach_camera, MediaIcons.Camera, "attach_camera") { onDismiss(); onCamera() }
        Item(R.string.attach_files, MediaIcons.File, "attach_files") { onDismiss(); onFiles() }
        HorizontalDivider(color = LocalLm.current.faint.copy(alpha = 0.3f), modifier = Modifier.padding(vertical = 4.dp))
        Item(R.string.jump_to, MediaIcons.Jump, "menu_jump") { onDismiss(); onJump() }
        Item(R.string.changed_files, MediaIcons.Edits, "menu_edits") { onDismiss(); onEdits() }
        // 撤回上一轮（终端 /undo）：核心能撤、有能撤的一轮、没在跑时才有
        if (onUndoLast != null) Item(R.string.undo_last, io.github.miyu_agent.litemiyu.ui.LmIcons.Undo, "undo_last") { onDismiss(); onUndoLast() }
        Item(
            R.string.attach_change_dir,
            MediaIcons.Folder,
            "attach_change_dir",
            enabled = canChangeDir,
            note = if (canChangeDir) null else stringResource(R.string.attach_change_dir_locked),
        ) { onDismiss(); onChangeDir() }
        if (showGrant) Item(R.string.files_grant_all, MediaIcons.Unlock, "attach_grant") { onDismiss(); onGrant() }
    }
}

@Composable
private fun Item(
    label: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tag: String,
    enabled: Boolean = true,
    note: String? = null,
    onClick: () -> Unit,
) {
    val c = LocalLm.current
    DropdownMenuItem(
        text = {
            Column(Modifier.padding(vertical = 4.dp)) {
                Text(stringResource(label), color = if (enabled) c.text else c.faint)
                if (note != null) Text(note, color = c.faint, style = SmallStyle, modifier = Modifier.widthIn(max = 220.dp))
            }
        },
        leadingIcon = { Icon(icon, null, tint = if (enabled) c.text else c.faint, modifier = Modifier.size(22.dp)) },
        enabled = enabled,
        onClick = onClick,
        modifier = Modifier.testTag(tag),
    )
}

/** 缩略图右上角去掉它的叉：圆 20dp，触摸目标 30dp。 */
@Composable
private fun RemoveDot(modifier: Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(30.dp)
            .clickable(onClickLabel = stringResource(R.string.attach_remove), onClick = onClick)
            .testTag("attach_remove"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(20.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape),
        ) { Icon(LmIcons.Close, stringResource(R.string.attach_remove), tint = Color.White, modifier = Modifier.size(12.dp)) }
    }
}

private const val THUMB = 72

/** 矮窗口里的缩略图：一行小图，叉（触摸 30dp）还放得下。 */
private const val THUMB_SHORT = 48
