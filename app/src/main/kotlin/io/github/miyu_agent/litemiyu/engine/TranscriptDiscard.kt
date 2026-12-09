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
    if (left.isEmpty()) items.removeAt(at) else items[at] = item.copy(steps = left)
}
