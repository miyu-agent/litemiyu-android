package io.github.miyu_agent.litemiyu.ui.chat

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.JobNote
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.jobForStep
import kotlinx.coroutines.launch

/**
 * 对话页通到后台任务的那几样（docs/02 第十六节，从 ChatScreen 拆出来的）：正在看的会话的后台任务列表、正文里的口子（[LocalJobs]）、
 * 停一个和全部停下没成时弹核心的原话。核心不报后台任务（旧的核心）的交回 null：入口、面板、口子都没有。
 * [onOpen] 打开面板，定位到那个任务（时间线上那一步先照 [jobForStep] 找它派出的任务）。
 */
@Composable
internal fun rememberJobs(engine: Engine, s: OpenSession, core: CoreStatus, onOpen: (String?) -> Unit): JobsAccess? {
    val on = (core as? CoreStatus.Ready)?.jobs == true
    val list by engine.jobs.collectAsState()
    val scope = rememberCoroutineScope()
    val open by rememberUpdatedState(onOpen)
    val context = LocalContext.current
    LaunchedEffect(engine) {
        engine.jobNotes.collect { n -> if (n is JobNote.Failed) Toast.makeText(context, n.message, Toast.LENGTH_LONG).show() }
    }
    if (!on) return null
    val lastFooter = s.items.lastOrNull { it is ChatItem.Footer }?.key
    val badge = JobsView.badge(list)
    return remember(list.running, lastFooter, badge, engine) {
        JobsAccess(list.running, lastFooter, badge) { job, step ->
            if (step != null) scope.launch { open(engine.jobForStep(step)) } else open(job)
        }
    }
}

/** 状态行的入口的字：只有命令在跑「N 个后台命令」（终端 jobs.button），有子代理在跑「N 个后台任务」（miyu-web）。 */
@Composable
internal fun jobsBadgeText(badge: JobsView.Badge?): String? = badge?.let {
    stringResource(if (it.tasks) R.string.jobs_button_tasks else R.string.jobs_button_commands, it.count)
}
