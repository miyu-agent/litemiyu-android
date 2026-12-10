package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderChange
import io.github.miyu_agent.litemiyu.acp.Secret

/**
 * 编辑一家供应商（终端设置「供应商和模型」里编辑一家的窗，lm2-ui `settings/models/forms.rs` 的 `provider`；约定
 * `_litemiyu/providers/update`）：窗里能改的显示名称、Base URL、接口、密钥，目录里的和自定义的同一个窗。终端按 `s` 只存动了的几项
 * （`apply.rs` 的 `moved`），这里同样：比一比开窗时的样子，只发改了的格子；清空的发 `null`（恢复成不写：名字回到显示编号、地址和
 * 接口回到目录、档案推的）。
 *
 * 终端窗里另有两行手机上改不了：「ID」（改编号、引用跟着搬）和「认证」选「环境变量」：`providers/update` 不收 `id`、`keyEnv`
 * （核心 `remote/wire/providers.rs`）。手机上填了密钥就是存进密钥库（核心照终端把认证换成「密钥」）。
 */
object ProviderEdit {
    /** 窗里三格字的样子（密钥另算：它不回显，空的是不动）。[driver] 空的是「继承默认设置」。 */
    data class Form(val name: String, val baseUrl: String, val driver: String)

    /**
     * 开窗时的样子：显示名称是编号的（没写显示名，约定「供应商对象的 name」）照终端空着、暗着写「留空则显示 ID」；地址、接口照核心
     * 推出来的最终结果填（终端的窗里地址也是推出来的那个；接口约定里分不出写了的还是推的，填推出来的）。
     */
    fun initial(p: Provider): Form = Form(
        name = if (p.name != p.id) p.name else "",
        baseUrl = p.baseUrl.orEmpty(),
        driver = p.driver.orEmpty(),
    )

    /** 改了什么：没改的不发；一格都没改、也没填密钥的是 null（「保存」点不了）。 */
    fun change(p: Provider, now: Form, key: Secret?): ProviderChange? {
        val was = initial(p)
        val c = ProviderChange(
            p.id,
            name = text(now.name, was.name),
            baseUrl = text(now.baseUrl, was.baseUrl),
            driver = if (now.driver == was.driver) Patch.Keep else if (now.driver.isEmpty()) Patch.Clear else Patch.Set(now.driver),
            key = key?.let { Patch.Set(it) } ?: Patch.Keep,
        )
        val touched = c.name != Patch.Keep || c.baseUrl != Patch.Keep || c.driver != Patch.Keep || c.key != Patch.Keep
        return c.takeIf { touched }
    }

    /** 一格字：前后的空白不算；清空的是恢复成不写。 */
    private fun text(now: String, was: String): Patch<String> {
        val t = now.trim()
        return when {
            t == was.trim() -> Patch.Keep
            t.isEmpty() -> Patch.Clear
            else -> Patch.Set(t)
        }
    }

    /**
     * 核心说不对的那一格（错误的 `data.field`）落在窗里哪一格下面：`name`、`baseUrl`、`driver`、`key`（`keyEnv` 是认证那一行，
     * 手机上和密钥同一格）；别的（配置读不懂、写不进、联网）写在「保存」下面，是 null。
     */
    fun fieldOf(field: String?): String? = when (field) {
        "name", "baseUrl", "driver", "key" -> field
        "keyEnv" -> "key"
        else -> null
    }
}
