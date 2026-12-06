package io.github.miyu_agent.litemiyu.engine

/**
 * 页面上交出过的每一份都不是「正在载入」、都是开着的、都有内容（不出声地重起、原地重放的要害）。不成时说出是第几份、违反了哪一条、
 * 前后各两份是什么样（帮手一百零八：原来只说「不成」，分不清是哪一种空子）。[opens] 是收集的那一份，在锁里拷出来再看（收集还在别的线程上加）。
 */
fun assertNeverBlank(opens: List<OpenSession>) {
    val seen = synchronized(opens) { opens.toList() }
    val bad = seen.indexOfFirst { it.replaying || it.status != SessionStatus.Open || it.items.isEmpty() }
    if (bad < 0) return
    val why = seen[bad].let { s ->
        listOfNotNull("replaying".takeIf { s.replaying }, "status=${s.status}".takeIf { s.status != SessionStatus.Open }, "items empty".takeIf { s.items.isEmpty() })
    }
    val around = (maxOf(0, bad - 2)..minOf(seen.lastIndex, bad + 2)).joinToString("\n") { i ->
        val s = seen[i]
        "  #$i${if (i == bad) " <==" else ""} status=${s.status} replaying=${s.replaying} reverting=${s.reverting} running=${s.running} items=${s.items.size}"
    }
    throw AssertionError("open #$bad of ${seen.size} was blank: ${why.joinToString()}\n$around")
}
