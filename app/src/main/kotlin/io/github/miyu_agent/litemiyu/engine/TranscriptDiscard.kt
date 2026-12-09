package io.github.miyu_agent.litemiyu.engine

// [Transcript] 里收掉准备了、没成正式一步的那一行（文件超过 400 行拆出来的）。

/** 准备了、没变成正式一步的（核心报 `discarded`）：从时间线上去掉；那一段因此空了的整段去掉。 */
fun Transcript.discardStep(id: String) {
    val seg = segment
    if (seg != null && seg.removeAll { it.id == id }) {
        stepHome.remove(id)
        segmentDirty = true
        if (seg.isEmpty() && segmentIndex == items.size - 1) items.removeAt(segmentIndex).also { segment = null; thought = null }
        return
    }
    val home = stepHome.remove(id) ?: return
    val at = items.indexOfLast { it.key == home }
    val item = items.getOrNull(at) as? ChatItem.Steps ?: return
    val left = item.steps.filterNot { it.id == id }
    if (left.isEmpty()) removeRow(at) else items[at] = item.copy(steps = left)
}

/**
 * 拿掉第 [at] 行，记着位置的几样（回答的起点、正在进行的那一段、这一轮那一句）在它后面的跟着往前挪。真核心会在回答还在长时收掉前面一段里
 * 准备了的一步（假模型 SCENE-PREPCUT）：原来回答的起点没挪，取快照时抛 `fromIndex > toIndex` 或者 key 重了，应用崩。
 */
private fun Transcript.removeRow(at: Int) {
    items.removeAt(at)
    if (answer != null && at < answerStart) answerStart--
    if (segment != null && at < segmentIndex) segmentIndex--
    if (at < turnStart) turnStart-- else if (at == turnStart) turnStart = -1
}
