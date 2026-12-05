package io.github.miyu_agent.litemiyu.ui.files

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.platform.FileAccess
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.platform.StorageGrant
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.onboarding.StepTitle
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.Outcome
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage

/**
 * 申请文件权限。Android 11 起去系统的「所有文件访问权限」页（回到应用时 MainActivity.onResume 重查）；Android 7～10
 * 弹运行时权限的对话框。[problem] 是没成的原因（字符串资源），[denied] 为真时运行时权限被拒了，可以去「应用信息」里开。
 */
class FileRequest(val launch: () -> Unit, val openDetails: () -> Unit, val problem: Int?, val denied: Boolean)

@Composable
fun rememberFileRequest(files: FileAccess): FileRequest {
    val context = LocalContext.current
    var problem by remember { mutableStateOf<Int?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!files.refresh()) problem = R.string.files_denied
    }
    return FileRequest(
        launch = {
            problem = null
            when (files.mode) {
                StorageGrant.ALL_FILES -> if (!files.openAllFilesPage(context)) problem = R.string.files_no_page
                StorageGrant.RUNTIME -> launcher.launch(StorageGrant.RUNTIME_PERMISSIONS)
            }
        },
        openDetails = { if (!files.openAppDetails(context)) problem = R.string.files_no_page },
        problem = problem,
        denied = problem == R.string.files_denied,
    )
}

/**
 * 文件权限的说明、现在有没有、去授权的按钮（首次引导的第三步、设置里的「文件访问」都用它）。
 * 有了以后按钮变成「在系统设置里查看」（收回权限也在那里）。[title] 为假时不写大标题（设置里那一页顶栏已经写了「文件访问」）。
 * [grantInContent] 为假时没给权限的那个「允许访问」不画在这里：首次引导把它放在页底右端（用同一个 [request]）。
 */
@Composable
fun FileAccessPanel(
    platform: Platform,
    title: Boolean = true,
    request: FileRequest = rememberFileRequest(platform.files),
    grantInContent: Boolean = true,
) {
    val files = platform.files
    val granted by files.granted.collectAsState()
    if (title) {
        StepTitle(stringResource(R.string.files_title), stringResource(R.string.files_why))
    } else {
        Text(
            stringResource(R.string.files_why),
            color = LocalLm.current.dim,
            style = BodyStyle,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
    if (granted) {
        val dir = remember(granted) { platform.workDirs.sharedDir()?.path }
        Outcome(
            if (dir != null) stringResource(R.string.files_granted_dir, dir) else stringResource(R.string.files_granted),
            ok = true,
        )
    } else {
        Hint(stringResource(R.string.files_not_granted))
    }
    if (granted || grantInContent) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (granted) {
            OutlinedButton(
                onClick = { if (files.mode == StorageGrant.ALL_FILES) request.launch() else request.openDetails() },
                modifier = Modifier.heightIn(min = 48.dp).testTag("files_system"),
            ) { Text(stringResource(R.string.files_view_in_settings)) }
        } else {
            Button(onClick = request.launch, modifier = Modifier.heightIn(min = 48.dp).testTag("grant_files")) {
                Text(
                    stringResource(
                        if (files.mode == StorageGrant.ALL_FILES) R.string.files_grant_all else R.string.files_grant_storage,
                    ),
                )
            }
        }
    }
    // 没成的原因只在还没有权限时显示（给了以后就不提了）。
    if (!granted) request.problem?.let { Outcome(stringResource(it), ok = false) }
    if (!granted && request.denied) {
        TextButton(onClick = request.openDetails, modifier = Modifier.padding(horizontal = 4.dp).testTag("app_details")) {
            Text(stringResource(R.string.open_app_details))
        }
    }
}

/** 设置里的「文件访问」一页。 */
@Composable
fun FileAccessPage(platform: Platform, nav: Navigator) {
    SettingsPage(stringResource(R.string.files_title), onBack = { nav.pop() }) {
        FileAccessPanel(platform, title = false)
    }
}
