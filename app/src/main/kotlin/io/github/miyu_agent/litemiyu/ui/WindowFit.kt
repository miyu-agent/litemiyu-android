package io.github.miyu_agent.litemiyu.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * 矮窗口（docs/02 第二十八节）：横屏的手机、分屏、小窗里窗口的高不到 [SHORT_WINDOW_DP] 时，几处照它让出地方：会话抽屉、右侧边栏的头
 * 跟着列表一起滚，输入框最多长的行数减到 [COMPOSER_LINES_SHORT]，首次引导键盘开着时步骤条让出来。窗口的高取 Activity 现在的配置
 * （转屏、分屏拖动不重建页面，第二十七节，配置变了这里跟着重算）。
 */
object WindowFit {
    const val SHORT_WINDOW_DP = 480
    const val COMPOSER_LINES = 6
    const val COMPOSER_LINES_SHORT = 3

    @Composable
    fun short(): Boolean = LocalConfiguration.current.screenHeightDp < SHORT_WINDOW_DP

    /**
     * 底部面板（换模型、这个会话的状态、循环的详情、导出）里的内容让开的系统边：M3 默认（`BottomSheetDefaults.modalWindowInsets`）只让上下，
     * 横屏时面板铺满整个宽，头一列的字、单选的圈伸到刘海底下，右端的字被侧边的三键导航条盖住。这里左右连刘海、导航条一起让，底色照旧铺到边。
     */
    @OptIn(ExperimentalMaterial3Api::class)
    val sheetInsets: WindowInsets
        @Composable get() = BottomSheetDefaults.modalWindowInsets.union(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
}
