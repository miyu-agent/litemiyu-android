package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalDark
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Schemes
import kotlin.math.roundToInt

/**
 * 自选强调色：一排预设的颜色（[Schemes.PRESET_HUES]），下面一条色相的滑条（不做完整的取色器）。色块、滑条上画的都是这个颜色在
 * 现在的明暗下当主色的样子。[onPick] 的第二个参数：拖滑条时为假（只换内存里的，松手再存）。
 */
@Composable
fun AccentPicker(accent: Int, onPick: (seed: Int, done: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val dark = LocalDark.current
    val names = stringArrayResource(R.array.accent_presets)
    val haptics = Haptics.current()
    val presets = remember(dark) { Schemes.PRESET_HUES.map { h -> Schemes.accentSeed(h).let { it to Color(Schemes.primaryOf(it, dark)) } } }
    Column(modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp, bottom = 8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((k, p) in presets.withIndex()) {
                val (seed, color) = p
                val picked = seed == accent
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(role = Role.RadioButton) { haptics.tick(); onPick(seed, true) }
                        .semantics {
                            contentDescription = names.getOrElse(k) { "" }
                            selected = picked
                        }
                        .testTag("accent_$k"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(if (picked) 40.dp else 34.dp)
                            .background(color, CircleShape)
                            .then(if (picked) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                    ) {
                        if (picked) {
                            Icon(LmIcons.Check, null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        Text(stringResource(R.string.look_hue), color = LocalLm.current.dim, style = SmallStyle, modifier = Modifier.padding(top = 8.dp))
        HueSlider(accent, dark, onPick)
    }
}

/** 色相的滑条：底下画一条彩虹（每 30° 一个颜色，都是当主色的样子），拖的时候整个应用跟着换。 */
@Composable
private fun HueSlider(accent: Int, dark: Boolean, onPick: (Int, Boolean) -> Unit) {
    val rainbow = remember(dark) {
        Brush.horizontalGradient((0..12).map { Color(Schemes.primaryOf(Schemes.accentSeed(it * 30.0), dark)) })
    }
    // 拖到的色相。强调色是从它来的就照它画（从种子倒推的色相有一点舍入），别处换了强调色（点了预设）就照强调色的色相画。
    var dragged by remember { mutableFloatStateOf(-1f) }
    val hue = if (dragged >= 0 && Schemes.accentSeed(dragged.toDouble()) == accent) dragged else Schemes.hueOf(accent).toFloat()
    val haptics = Haptics.current()
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(48.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .height(12.dp)
                .background(rainbow, RoundedCornerShape(6.dp)),
        )
        val state = remember { SliderState(hue, 0, 0f..360f) }
        // 点了预设：滑块跳到它的色相（拖着的时候不跳）。
        LaunchedEffect(hue) { if (!state.isDragging) state.value = hue }
        Slider(
            state = state,
            onValueChange = {
                // 每 10° 轻轻震一下，拖的时候知道在动。
                if ((it / 10).roundToInt() != (state.value / 10).roundToInt()) haptics.tick()
                state.value = it
                dragged = it
                onPick(Schemes.accentSeed(it.toDouble()), false)
            },
            onValueChangeFinished = { onPick(Schemes.accentSeed(state.value.toDouble()), true) },
            colors = SliderDefaults.colors(
                thumbColor = Color(Schemes.primaryOf(Schemes.accentSeed(hue.toDouble()), dark)),
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().testTag("accent_hue"),
        )
    }
}
