package io.github.miyu_agent.litemiyu.ui.background

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.Vendor
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 一家的写法：名字；设置里一级一级点哪里（null 是查不到确切的说法，只写通用的一句）；这条说法从哪里来。 */
private class VendorText(val name: Int, val steps: Int?, val source: Int)

private fun textOf(v: Vendor): VendorText? = when (v) {
    Vendor.VIVO -> VendorText(R.string.bg_v_vivo, R.string.bg_v_vivo_steps, R.string.bg_v_vivo_source)
    Vendor.HONOR -> VendorText(R.string.bg_v_honor, R.string.bg_v_honor_steps, R.string.bg_v_honor_source)
    Vendor.HUAWEI -> VendorText(R.string.bg_v_huawei, R.string.bg_v_huawei_steps, R.string.bg_v_huawei_source)
    Vendor.XIAOMI -> VendorText(R.string.bg_v_xiaomi, null, R.string.bg_v_xiaomi_source)
    Vendor.OPPO -> VendorText(R.string.bg_v_oppo, null, R.string.bg_v_oppo_source)
    Vendor.OTHER -> null
}

/**
 * 一家的那一段（圆角的卡片）：名字；放行的是什么、代价是什么；一级一级的路径（编号）；来源。路径的字里一步一行（`\n` 分开）。
 */
@Composable
fun VendorSection(v: Vendor) {
    val t = textOf(v) ?: return
    val c = LocalLm.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("vendor_${v.name.lowercase()}"),
    ) {
        Text(stringResource(t.name), color = c.text, style = BodyStyle, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.bg_vendor_what), color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
        val steps = t.steps?.let { stringResource(it) }
        if (steps == null) {
            Text(stringResource(R.string.bg_vendor_generic), color = c.text, style = BodyStyle)
        } else {
            steps.split('\n').filter { it.isNotBlank() }.forEachIndexed { k, step ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text("${k + 1}.", color = c.dim, style = BodyStyle, modifier = Modifier.width(24.dp))
                    Text(step.trim(), color = c.text, style = BodyStyle, modifier = Modifier.weight(1f))
                }
            }
        }
        Text(stringResource(t.source), color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 6.dp))
    }
}
