package io.github.miyu_agent.litemiyu.ui.flash

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.StringRes

/**
 * 应用里一闪而过的提示（「已复制」「已切换并设为默认：……」「这段文字太长，已转成附件」……）：全应用只走这一处（docs/02 第四节「提示」）。
 *
 * 项目主人 2026-12-07：「通知应该从顶部出现而不是在底部，会挡住最新的内容和输入框」。系统的 Toast 在大多数手机上出在屏幕底下，正好盖住输入框
 * 和最新的一段，Android 11 起应用改不了文字 Toast 的位置。所以页面在前台时由页面自己画（[FlashLayer]：顶栏下面浮一条，不占排版的位置，
 * 盖得住底部面板、对话框，不抢焦点、不挡别处的触摸）。
 *
 * 页面不在前台时（没有页面、页面在后台：分享、打开文件交给别的应用以后，前台服务里）没有地方画，退回系统的 Toast：全仓只有这里一处
 * 直接用系统的 Toast（`NoSystemToastTest` 守着）。
 */
object Flash {
    /** 页面登记的那一层（[FlashLayer]）；页面没了、不在前台时是空的或者说画不了。只在主线程读写。 */
    private var layer: FlashHost? = null

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** 提示一句。[long]：多停一会儿（原来的 `LENGTH_LONG`，长的、要读的话、出错的原话）。哪个线程调都行。 */
    fun show(context: Context, text: CharSequence, long: Boolean = false) {
        val said = text.toString()
        if (said.isBlank()) return
        if (Looper.myLooper() == Looper.getMainLooper()) showHere(context, said, long) else main.post { showHere(context, said, long) }
    }

    fun show(context: Context, @StringRes res: Int, long: Boolean = false) = show(context, context.getString(res), long)

    private fun showHere(context: Context, text: String, long: Boolean) {
        val host = layer
        if (host != null && host.show(text, long)) return
        // 页面不在前台：系统的 Toast（应用的上下文：页面可能已经没了）
        Toast.makeText(context.applicationContext, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    internal fun attach(host: FlashHost) {
        layer = host
    }

    internal fun detach(host: FlashHost) {
        if (layer === host) layer = null
    }
}
