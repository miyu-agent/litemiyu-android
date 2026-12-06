package io.github.miyu_agent.litemiyu.media

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * 别的应用经系统的分享菜单交来的（ACTION_SEND、ACTION_SEND_MULTIPLE）：字（EXTRA_TEXT，带标题的接在前面）、图片、别的文件。
 * 是不是图片照内容提供者说的类型（没说的照 intent 的类型），只认应用编得了的（[Incoming.isPicture]），别的类型（SVG 之类）当文件。
 */
data class Shared(val text: String?, val pictures: List<Uri>, val files: List<Uri>) {
    companion object {
        fun of(intent: Intent?, resolver: ContentResolver): Shared? {
            if (intent == null || (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE)) return null
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
            val body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
            val text = listOfNotNull(subject, body).joinToString("\n").ifEmpty { null }
            val uris = streams(intent)
            val pictures = ArrayList<Uri>()
            val files = ArrayList<Uri>()
            for (u in uris) {
                val type = try {
                    resolver.getType(u)
                } catch (_: SecurityException) {
                    null
                } ?: intent.type
                if (Incoming.isPicture(type, android.os.Build.VERSION.SDK_INT)) pictures += u else files += u
            }
            // 同一次交来的只处理一回（Activity 重建时 intent 还在）。
            intent.action = null
            return if (text == null && uris.isEmpty()) null else Shared(text, pictures, files)
        }

        private fun streams(intent: Intent): List<Uri> {
            val out = ArrayList<Uri>()
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(out::add)
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(out::addAll)
            if (out.isEmpty()) intent.clipData?.let { c -> for (i in 0 until c.itemCount) c.getItemAt(i).uri?.let(out::add) }
            return out.distinct()
        }
    }
}
