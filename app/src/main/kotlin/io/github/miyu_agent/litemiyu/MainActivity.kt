package io.github.miyu_agent.litemiyu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A2 验证原型的唯一一页：上面是记录区，下面一排按钮。不求好看，以后会被替换。 */
class MainActivity : ComponentActivity() {
    private lateinit var prototype: Prototype

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prototype = Prototype(
            this,
            listSharedStorage = intent.getBooleanExtra(EXTRA_LIST_SHARED_STORAGE, false),
            forceStandIn = intent.getBooleanExtra(EXTRA_STAND_IN, false),
            fakePort = intent.getIntExtra(EXTRA_FAKE_PORT, Prototype.DEFAULT_FAKE_PORT),
        )
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PrototypeScreen(prototype)
                }
            }
        }
    }

    override fun onDestroy() {
        prototype.close()
        super.onDestroy()
    }

    companion object {
        /** 「直接执行 sh」时也列 /sdcard。只给模拟器上的测试脚本用。 */
        const val EXTRA_LIST_SHARED_STORAGE = "lma.list_shared_storage"

        /** 握手、新会话用 /system/bin/cat 当替身。 */
        const val EXTRA_STAND_IN = "lma.stand_in"

        /** 「配置假模型」端口输入框的初始值。 */
        const val EXTRA_FAKE_PORT = "lma.fake_port"
    }
}

@Composable
private fun PrototypeScreen(p: Prototype) {
    val listState = rememberLazyListState()
    LaunchedEffect(p.entries.size) {
        if (p.entries.isNotEmpty()) listState.scrollToItem(p.entries.size - 1)
    }
    // testTagsAsResourceId：让 uiautomator dump 里按钮带 resource-id，测量脚本按它找按钮，不受界面语言影响。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(8.dp)
            .semantics { testTagsAsResourceId = true },
    ) {
        Text(stringResource(R.string.prototype_title), style = MaterialTheme.typography.titleSmall)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .testTag("log"),
        ) {
            if (p.entries.isEmpty()) {
                item { LogLine(stringResource(R.string.log_empty)) }
            }
            itemsIndexed(p.entries) { _, line -> LogLine(line) }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            ActionButton(R.string.btn_env, "btn_env", p::environment)
            ActionButton(R.string.btn_sh, "btn_sh", p::runShell)
            ActionButton(R.string.btn_version, "btn_version", p::coreVersion)
            ActionButton(R.string.btn_handshake, "btn_handshake", p::handshake)
            ActionButton(R.string.btn_new_session, "btn_new_session", p::newSession)
            OutlinedTextField(
                value = p.port,
                onValueChange = { p.port = it },
                label = { Text(stringResource(R.string.fake_port), fontSize = 11.sp) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(110.dp).testTag("fake_port"),
            )
            ActionButton(R.string.btn_configure_fake, "btn_configure_fake", p::configureFake)
            ActionButton(R.string.btn_run_turn, "btn_run_turn", p::runTurn)
            ActionButton(R.string.btn_stop, "btn_stop", p::stopCore)
            ActionButton(R.string.btn_clear, "btn_clear", p::clear)
        }
    }
}

@Composable
private fun LogLine(text: String) {
    Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 13.sp)
}

@Composable
private fun ActionButton(@StringRes label: Int, tag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier.testTag(tag),
    ) {
        Text(stringResource(label), fontSize = 12.sp)
    }
}
