package io.github.miyu_agent.litemiyu.ui.media

import android.content.ActivityNotFoundException
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.miyu_agent.litemiyu.acp.PictureLimits
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.ui.flash.FlashPlan
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.media.AttachRules
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.media.Shares
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 「＋」菜单里三样各自打开的系统页面。 */
class AttachActions(val pictures: () -> Unit, val camera: () -> Unit, val files: () -> Unit)

/**
 * 系统的图片选择器（PickVisualMedia，不需要存储权限，能多选）、相机（TakePicture，照片先写进应用的缓存，经 FileProvider 给相机写的
 * 权限）、文件选择器（OpenMultipleDocuments）。[cwd] 是现在会话的工作目录（文件拷到它下面的「附件」里）。
 */
@Composable
fun rememberAttachActions(attacher: Attacher, cwd: String): AttachActions {
    val context = LocalContext.current
    val dir by rememberUpdatedState(cwd)
    val pictures = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(AttachRules.MAX_PICTURES)) { uris ->
        attacher.addPictures(uris)
    }
    // 相机拍照时应用可能被系统结束、重建：要写的文件记在能存下来的状态里。
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        cameraPath?.let { attacher.cameraDone(File(it), ok) }
        cameraPath = null
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) attacher.addFiles(uris, dir)
    }
    return remember(attacher) {
        AttachActions(
            pictures = { pictures.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            camera = {
                val f = attacher.cameraFile()
                cameraPath = f.path
                try {
                    camera.launch(FileProvider.getUriForFile(context, Shares.authority(context), f))
                } catch (_: ActivityNotFoundException) {
                    cameraPath = null
                    Flash.show(context, R.string.attach_no_camera)
                }
            },
            files = { files.launch(arrayOf("*/*")) },
        )
    }
}

/**
 * 输入框左边的「＋」：点了出菜单（[AttachMenu]：图片、拍照、文件、更换工作目录、允许访问所有文件）。触摸目标 48dp。
 * 它是次要的入口（docs/02 第八节第 8 条）：图标 20dp、细线、暗一档的字色、没有底，比右边的发送键明显小、明显轻。
 * [canChangeDir]：只有空会话能换工作目录。[showGrant]：没有文件权限时菜单里多一项去授权。
 */
@Composable
fun AttachPlus(
    actions: AttachActions,
    canChangeDir: Boolean,
    onChangeDir: () -> Unit,
    showGrant: Boolean,
    onGrant: () -> Unit,
    onJump: () -> Unit,
    onEdits: () -> Unit,
    modifier: Modifier = Modifier,
    onUndoLast: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    // 菜单不抢焦点，返回键落在页面上：开着时先收菜单
    BackHandler(enabled = open) { open = false }
    val description = stringResource(R.string.attach_add)
    Box(modifier) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .clickable(role = Role.Button) { open = true }
                .semantics { contentDescription = description }
                .testTag("attach"),
        ) { Icon(LmIcons.PlusThin, null, tint = LocalLm.current.dim, modifier = Modifier.size(20.dp)) }
        AttachMenu(
            open,
            onDismiss = { open = false },
            onPictures = actions.pictures,
            onCamera = actions.camera,
            onFiles = actions.files,
            canChangeDir = canChangeDir,
            onChangeDir = onChangeDir,
            showGrant = showGrant,
            onGrant = onGrant,
            onJump = onJump,
            onEdits = onEdits,
            onUndoLast = onUndoLast,
        )
    }
}

/** 没附上的几种（[AttachNotices] 里它们的话先说完，「只附上了第一帧」排在后面）。 */
private val FAILED = setOf(Attacher.Why.NOT_IMAGE, Attacher.Why.UNREADABLE, Attacher.Why.TOO_BIG, Attacher.Why.TOO_MANY)

/** 附件区的两样提示：没成的一件（一条短提示）、大文件先问一句。 */
@Composable
fun AttachNotices(attacher: Attacher) {
    val context = LocalContext.current
    val problem by attacher.problem.collectAsState()
    val scope = rememberCoroutineScope()
    // 没成的那一句停到什么时候（uptime 毫秒）：同一批里随后来的「只附上了第一帧」等它停够了再出（提示新来的一句会替掉正在显示的）
    val failedUntil = remember { longArrayOf(0L) }
    LaunchedEffect(problem) {
        val p = problem ?: return@LaunchedEffect
        val text = when (p.why) {
            Attacher.Why.NOT_IMAGE -> context.getString(R.string.attach_not_image, p.name)
            Attacher.Why.UNREADABLE -> context.getString(R.string.attach_unreadable, p.name)
            Attacher.Why.TOO_MANY -> context.getString(R.string.attach_too_many)
            Attacher.Why.TEXT_TO_FILE -> context.getString(R.string.attach_text_to_file, p.name)
            Attacher.Why.FIRST_FRAME -> context.getString(R.string.attach_first_frame, p.name)
            Attacher.Why.TOO_BIG -> (p.limits ?: PictureLimits.OLD_CORE).let {
                context.getString(R.string.attach_over_limit, p.name, AttachRules.megabytes(it.maxBytes), it.maxSide)
            }
        }
        attacher.clearProblem()
        val now = SystemClock.uptimeMillis()
        if (p.why == Attacher.Why.FIRST_FRAME && failedUntil[0] > now) {
            val wait = failedUntil[0] - now
            scope.launch {
                delay(wait)
                Flash.show(context, text, long = true)
            }
            return@LaunchedEffect
        }
        if (p.why in FAILED) failedUntil[0] = now + FlashPlan.durationMs(long = true)
        Flash.show(context, text, long = true)
    }
    val large by attacher.large.collectAsState()
    val first = large.firstOrNull() ?: return
    AlertDialog(
        onDismissRequest = { attacher.decideLarge(first, false) },
        title = { Text(stringResource(R.string.attach_large_title)) },
        text = { Text(stringResource(R.string.attach_large_body, first.name, AttachRules.sizeLabel(first.size))) },
        confirmButton = {
            TextButton(onClick = { attacher.decideLarge(first, true) }, modifier = Modifier.testTag("large_copy")) {
                Text(stringResource(R.string.attach_large_copy))
            }
        },
        dismissButton = {
            TextButton(onClick = { attacher.decideLarge(first, false) }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
