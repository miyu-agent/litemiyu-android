package io.github.miyu_agent.litemiyu.ui.chat

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import io.github.miyu_agent.litemiyu.engine.canViewAgent
import io.github.miyu_agent.litemiyu.engine.jobForStep
import io.github.miyu_agent.litemiyu.engine.viewAgent
import kotlinx.coroutines.launch

/**
 * 对话页通到后台任务的那几样（docs/02 第十六节，从 ChatScreen 拆出来的）：正在看的会话的后台任务列表、正文里的口子（[LocalJobs]）、
 * 停一个和全部停下没成时弹核心的原话。核心不报后台任务（旧的核心）的交回 null：入口、右侧边栏的卡、口子都没有。
 * [onOpen] 开那个任务的输出页（时间线上那一步先照 [jobForStep] 找它派出的任务；找不到的是 null，开右侧边栏）。
 */
@Composable
internal fun rememberJobs(engine: Engine, s: OpenSession, core: CoreStatus, onOpen: (String?) -> Unit): JobsAccess? {
    val on = (core as? CoreStatus.Ready)?.jobs == true
    // 列表每变一次（子代理的状态一轮里变好几次）不重组整个对话页：只读这里用的两样，变了才重组
    val listState = engine.jobs.collectAsState()
    // 连孙辈一起在跑的几个（顶栏右侧边栏开关上的转圈、/stop 有没有可停的；同右侧边栏卡片头上「N 个运行中」）
    val running by remember { derivedStateOf { listState.value.runningAll } }
    val badge by remember { derivedStateOf { JobsView.badge(listState.value) } }
    val scope = rememberCoroutineScope()
    val open by rememberUpdatedState(onOpen)
    val context = LocalContext.current
    LaunchedEffect(engine) {
        engine.jobNotes.collect { n ->
            when (n) {
                is JobNote.Failed -> Toast.makeText(context, n.message, Toast.LENGTH_LONG).show()
                is JobNote.Said -> Toast.makeText(context, n.message, Toast.LENGTH_SHORT).show()
            }
        }
    }
    if (!on) return null
    // 收尾行「已中断 · 后台仍有 N 个任务在运行」说的是这个会话的后台任务：子代理那一页（打断它这一轮）不写，列表是主会话的、还把它自己算在里面
    val lastFooter = s.items.lastOrNull { it is ChatItem.Footer }?.key?.takeIf { s.agent == null }
    return remember(running, lastFooter, badge, engine) {
        // 叫醒那一行、派子代理那一步说的是子代理的：直接切进去看它的对话（docs/02 第二十一节）；后台命令开它的输出页
        JobsAccess(running, lastFooter, badge) { job, step ->
            scope.launch {
                val j = job ?: step?.let { engine.jobForStep(it) }
                val agent = j?.let { id -> engine.jobs.value.jobs.firstOrNull { it.job == id } }?.takeIf(engine::canViewAgent)
                if (agent != null) engine.viewAgent(agent.job) else open(j)
            }
        }
    }
}

/** 状态行的入口的字：只有命令在跑「N 个后台命令」（终端 jobs.button），有子代理在跑「N 个后台任务」（miyu-web）。 */
@Composable
internal fun jobsBadgeText(badge: JobsView.Badge?): String? = badge?.let {
    stringResource(if (it.tasks) R.string.jobs_button_tasks else R.string.jobs_button_commands, it.count)
}
