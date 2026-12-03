package io.github.miyu_agent.litemiyu.engine

// [Transcript] 里给提问用的两样（文件超过 400 行拆出来的）。

/** 人取消了编号是 [id] 的提问：核心把它交成「每道都没答」，记录照「取消了」写。 */
fun Transcript.askCancelled(id: String) {
    cancelledAsks += id
}

/** 编号是 [id] 的那一步（在进行的那一段、前面几段里找）；抽屉照 ask_user 那一步的参数补选项的说明。 */
fun Transcript.step(id: String): Step? {
    segment?.firstOrNull { it.id == id }?.let { return it }
    val home = stepHome[id] ?: return null
    return (items.lastOrNull { it.key == home } as? ChatItem.Steps)?.steps?.firstOrNull { it.id == id }
}
