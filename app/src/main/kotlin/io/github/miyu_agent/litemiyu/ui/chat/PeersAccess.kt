package io.github.miyu_agent.litemiyu.ui.chat

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.StepPeer
import io.github.miyu_agent.litemiyu.engine.backToMain
import io.github.miyu_agent.litemiyu.engine.switchTo
import io.github.miyu_agent.litemiyu.engine.viewAgent

/**
 * 正文里通到别的会话的口子（docs/02 第二十二节）：「从会话 … 收到消息」「会话 … 回复」那一行、发话那一步，点了切到那个会话（miyu-web
 * `said.js` 的 `speakerNode`：来处是别的会话的写成能点的一行，点了 `openSession`）。那个会话已经不在会话列表里了的（删了），说一句，
 * 不切。发给自己派的子代理的切进去看它，子代理发给派它的会话的回到主会话。
 */
@Immutable
class PeersAccess(private val known: Map<String, String?>, private val go: (String) -> Unit, private val gone: () -> Unit, private val agent: (String) -> Unit, private val main: () -> Unit) {
    /** 切到会话 [id]。 */
    fun open(id: String) = if (id in known) go(id) else gone()

    /** 会话列表上 [id] 的名字（没列着、没名字的是 null）。 */
    fun titleOf(id: String): String? = known[id]?.takeIf { it.isNotBlank() }

    /** 发话那一步说的去处。 */
    fun open(peer: StepPeer) = when {
        peer.parent -> main()
        peer.job != null -> agent(peer.job)
        peer.session != null -> open(peer.session)
        else -> Unit
    }
}

val LocalPeers = compositionLocalOf<PeersAccess?> { null }

/** 对话页给正文的那一份：会话列表变了（多了、删了会话）才换。 */
@Composable
internal fun rememberPeers(engine: Engine): PeersAccess {
    val context = LocalContext.current
    val sessions = engine.sessions.collectAsState()
    val known by remember { derivedStateOf { sessions.value.associate { it.sessionId to it.title } } }
    return remember(known, engine) {
        PeersAccess(
            known,
            go = { engine.switchTo(it) },
            gone = { Toast.makeText(context, R.string.peer_gone, Toast.LENGTH_SHORT).show() },
            agent = { engine.viewAgent(it) },
            main = { engine.backToMain() },
        )
    }
}
