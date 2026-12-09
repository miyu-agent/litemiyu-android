package io.github.miyu_agent.litemiyu.ui.about

import android.content.res.Resources
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.settings.Chevron
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.MenuRow
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage
import io.github.miyu_agent.litemiyu.ui.settings.Working
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一份许可证：名字、一行说明（从哪儿来的）、原文在哪个 raw 资源（tools/fetch-licenses.sh、tools/list-app-deps.py 拷的）。 */
private class LicenseDoc(val title: Int, val note: @Composable () -> String, val raw: Int)

private val docs = listOf(
    LicenseDoc(R.string.license_app, { stringResource(R.string.license_app_note) }, R.raw.license_app),
    // 核心自己（主线 LC-1 起 AGPL-3.0-or-later）：原文和应用的 LICENSE 逐字一样（tools/fetch-licenses.sh 核对过），共用一份
    LicenseDoc(
        R.string.license_core_self,
        { stringResource(R.string.license_core_self_note, stringResource(R.string.licenses_core_commit).take(12)) },
        R.raw.license_app,
    ),
    LicenseDoc(
        R.string.license_core,
        { stringResource(R.string.license_core_note, stringResource(R.string.licenses_core_commit).take(12)) },
        R.raw.licenses_core,
    ),
    LicenseDoc(
        R.string.license_webpki,
        { stringResource(R.string.license_webpki_note, stringResource(R.string.licenses_webpki_version)) },
        R.raw.license_cdla_permissive_2,
    ),
    LicenseDoc(R.string.license_lucide, { stringResource(R.string.license_lucide_note) }, R.raw.license_lucide),
    LicenseDoc(R.string.license_deps, { stringResource(R.string.license_deps_note) }, R.raw.licenses_app_deps),
    LicenseDoc(R.string.license_apache, { stringResource(R.string.license_apache_note) }, R.raw.license_apache_2),
    // Linux 环境（docs/03 第三节）：PRoot 和静态链接进去的 talloc，原文和源码的地址由 tools/fetch-proot.sh 拷进 res/raw
    LicenseDoc(R.string.license_proot, { stringResource(R.string.license_proot_note) }, R.raw.license_proot),
    LicenseDoc(R.string.license_talloc, { stringResource(R.string.license_talloc_note) }, R.raw.license_talloc),
    LicenseDoc(R.string.license_proot_source, { stringResource(R.string.license_proot_source_note) }, R.raw.licenses_proot_source),
    LicenseDoc(R.string.license_gpl3, { stringResource(R.string.license_gpl3_note) }, R.raw.license_gpl_3),
)

/** 「开源许可」：应用自己的、核心的第三方清单、webpki-roots 的、应用用的依赖的清单和 Apache-2.0 原文。 */
@Composable
fun LicensesPage(nav: Navigator) {
    SettingsPage(stringResource(R.string.licenses), onBack = { nav.pop() }) {
        docs.forEachIndexed { k, d ->
            MenuRow(stringResource(d.title), d.note(), "license_$k", onClick = { nav.push(Page.LicenseText(k)) }) { Chevron() }
        }
        // 发行版不随应用分发，没有原文可列：写一句从哪来
        Hint(stringResource(R.string.license_distros_note), modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
    }
}

/** 一份许可证的原文：等宽、一行一行（核心的清单有 20 万字，用 LazyColumn 只排看得见的那几行）。 */
@Composable
fun LicenseTextPage(which: Int, nav: Navigator) {
    val doc = docs.getOrNull(which) ?: docs.first()
    val res = LocalContext.current.resources
    var lines by remember(which) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(which) { lines = withContext(Dispatchers.IO) { read(res, doc.raw) } }
    SettingsPage(stringResource(doc.title), onBack = { nav.pop() }, scroll = false) {
        Hint(doc.note())
        val text = lines
        if (text == null) {
            Working(stringResource(R.string.loading))
        } else {
            val c = LocalLm.current
            LazyColumn(Modifier.fillMaxSize().testTag("license_text")) {
                itemsIndexed(text) { _, line ->
                    Text(line, color = c.text, style = MonoStyle, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

private fun read(res: Resources, raw: Int): List<String> =
    res.openRawResource(raw).bufferedReader(Charsets.UTF_8).use { it.readLines() }
