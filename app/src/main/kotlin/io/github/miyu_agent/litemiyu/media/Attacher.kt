package io.github.miyu_agent.litemiyu.media

import android.net.Uri
import io.github.miyu_agent.litemiyu.acp.PictureLimits
import io.github.miyu_agent.litemiyu.engine.Attachment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * 输入框上面的附件区（docs/02 第七节第 6 条）：选了的图、文件先在这里，发出去时整批交给 Engine（[take]）。图要编、文件要拷，
 * 都在后台做，做的时候是一格「正在处理」。由 Application 持有：转屏、页面重建以后还在。
 */
class Attacher(private val store: AttachStore, private val log: (String) -> Unit = {}) {
    /** 附件区的一格。 */
    sealed interface Draft {
        val id: Long

        /** 正在编、正在拷。[picture] 为真是图。 */
        data class Working(override val id: Long, val name: String, val picture: Boolean) : Draft

        data class Ready(val attachment: Attachment) : Draft {
            override val id: Long get() = attachment.id
        }
    }

    /** 没成的一件：[name] 是哪一个，[why] 是原因的种类；超出限制的带着当时的上限（[limits]），话里要写这两个数。 */
    data class Problem(val name: String, val why: Why, val limits: PictureLimits? = null)

    /**
     * [TOO_BIG]：缩到最后一档还超过核心的上限；[FIRST_FRAME]：会动的图超了上限，附上的只有第一帧（附上了，说一句）；[TEXT_TO_FILE] 同样是附上了、说一句。
     */
    enum class Why { NOT_IMAGE, UNREADABLE, TOO_BIG, TOO_MANY, TEXT_TO_FILE, FIRST_FRAME }

    /** 等人点头的大文件（超过 [AttachRules.LARGE_FILE]）。 */
    data class Large(val uri: Uri, val name: String, val size: Long, val cwd: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicLong(1)

    private val _drafts = MutableStateFlow<List<Draft>>(emptyList())
    val drafts: StateFlow<List<Draft>> = _drafts.asStateFlow()

    private val _problem = MutableStateFlow<Problem?>(null)
    val problem: StateFlow<Problem?> = _problem.asStateFlow()

    private val _large = MutableStateFlow<List<Large>>(emptyList())
    val large: StateFlow<List<Large>> = _large.asStateFlow()

    private val _text = MutableStateFlow<String?>(null)

    /** 别的应用分享来的字：对话页放进输入框以后调 [takeText]。 */
    val text: StateFlow<String?> = _text.asStateFlow()

    fun offerText(s: String) {
        _text.update { old -> if (old.isNullOrEmpty()) s else old + "\n" + s }
    }

    fun takeText(): String? = _text.getAndUpdate { null }

    /** 都编好、拷好了（可以发）。 */
    val ready: Boolean get() = _drafts.value.none { it is Draft.Working }

    fun clearProblem() {
        _problem.value = null
    }

    /** 相册选的、别的应用分享来的图。超过 [AttachRules.MAX_PICTURES] 张的不收。 */
    fun addPictures(uris: List<Uri>) {
        for (uri in uris) {
            if (count(picture = true) >= AttachRules.MAX_PICTURES) {
                _problem.value = Problem("", Why.TOO_MANY)
                return
            }
            val id = ids.getAndIncrement()
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "image"
            _drafts.update { it + Draft.Working(id, name, true) }
            // 提示里写文件的名字：系统的图片选择器给的地址最后一段是编号（「1000000030」），照提供者给的显示名写
            scope.launch { picture(id, store.describe(uri).first) { store.picture(id, uri) } }
        }
    }

    /**
     * 粘贴、输入法送的图、拖进来、分享进来的（[Incoming]）：别的应用给的读权限只在这一下有效（输入法送的图，权限跟着输入法交来的那个
     * 对象，它被回收就没了；剪贴板里换了别的东西也就没了），图当场打开（在调的这个线程上）、拷进应用自己的缓存（[AttachStore.spool]）
     * 再编，编好删掉拷的那份（同相机）。文件照「文件」那一条拷进 [cwd] 下的 `附件/`。张数、大小的上限，不是图、读不了的说法都同「＋」。
     */
    fun addIncoming(pictures: List<Uri>, files: List<Uri>, cwd: String) {
        for (uri in pictures) {
            if (count(picture = true) >= AttachRules.MAX_PICTURES) {
                _problem.value = Problem("", Why.TOO_MANY)
                break
            }
            val name = store.describe(uri).first
            val input = try {
                store.open(uri)
            } catch (e: IOException) {
                fail(-1, name, Why.UNREADABLE, e)
                continue
            } catch (e: SecurityException) {
                fail(-1, name, Why.UNREADABLE, e)
                continue
            }
            val id = ids.getAndIncrement()
            _drafts.update { it + Draft.Working(id, name, true) }
            scope.launch {
                val copy = try {
                    store.spool(id, input)
                } catch (e: IOException) {
                    fail(id, name, Why.UNREADABLE, e)
                    return@launch
                }
                try {
                    picture(id, name) { store.picture(id, Uri.fromFile(copy)) }
                } finally {
                    copy.delete()
                }
            }
        }
        if (files.isNotEmpty()) addFiles(files, cwd)
    }

    /** 文件还收得下一个吗（[addText] 收不下时调的一方让字照常进输入框，不丢）。 */
    fun hasFileRoom(): Boolean = count(picture = false) + _large.value.size < AttachRules.MAX_FILES

    /**
     * 太长的字（[Incoming.isLongText]）不进输入框：整段写成 [cwd] 下 `附件/` 里的 `pasted-年月日-时分秒.txt`（[Incoming.pastedName]），
     * 加进附件区，并说一句（[Why.TEXT_TO_FILE]）。收不下（文件到上限了）时返回假，什么都没做，字由调的一方放进输入框。
     */
    fun addText(text: String, cwd: String, now: java.util.Calendar = java.util.Calendar.getInstance()): Boolean {
        if (!hasFileRoom()) return false
        val id = ids.getAndIncrement()
        val name = Incoming.pastedName(now)
        _drafts.update { it + Draft.Working(id, name, false) }
        scope.launch {
            val done = try {
                store.writeText(id, text, name, cwd)
            } catch (e: IOException) {
                fail(id, name, Why.UNREADABLE, e)
                return@launch
            }
            finish(id, done)
            _problem.value = Problem(done.name, Why.TEXT_TO_FILE)
        }
        return true
    }

    /** 相机要写的文件（[cameraDone] 时交回来）。 */
    fun cameraFile(): File = store.cameraFile(ids.getAndIncrement())

    /** 相机拍好了（[ok] 为假是人取消了）：编好以后删掉原图。 */
    fun cameraDone(file: File, ok: Boolean) {
        if (!ok || !file.isFile || file.length() == 0L) {
            file.delete()
            return
        }
        val id = ids.getAndIncrement()
        _drafts.update { it + Draft.Working(id, file.name, true) }
        scope.launch {
            try {
                picture(id, file.name) { store.picture(id, Uri.fromFile(file)) }
            } finally {
                file.delete()
            }
        }
    }

    /** 文件选择器选的、别的应用分享来的文件：拷进 [cwd] 下的 `附件/`；大文件先问（[large]）。 */
    fun addFiles(uris: List<Uri>, cwd: String) {
        scope.launch {
            for (uri in uris) {
                if (count(picture = false) + _large.value.size >= AttachRules.MAX_FILES) {
                    _problem.value = Problem("", Why.TOO_MANY)
                    return@launch
                }
                val (name, size) = store.describe(uri)
                if (size > AttachRules.LARGE_FILE) _large.update { it + Large(uri, name, size, cwd) } else copy(uri, name, cwd)
            }
        }
    }

    /** 人对一个大文件点了头（[ok]）或者没有。 */
    fun decideLarge(item: Large, ok: Boolean) {
        _large.update { it - item }
        if (ok) scope.launch { copy(item.uri, item.name, item.cwd) }
    }

    /**
     * 去掉一格（编好的图、拷过去的文件一起删掉）。撤回、编辑时放回来的文件（[putBackFiles]）是发过的话里的那一份，会话的记录还指着它：
     * 只从附件区拿掉，不删文件。
     */
    fun remove(id: Long) {
        val hit = _drafts.value.firstOrNull { it.id == id } ?: return
        _drafts.update { list -> list.filterNot { it.id == id } }
        if (hit is Draft.Ready && hit.attachment.path !in sentFiles) scope.launch { store.discard(hit.attachment) }
    }

    /** 附件区全部拿掉（取消编辑时，[remove] 的规矩）。 */
    fun clear() {
        for (d in _drafts.value) remove(d.id)
    }

    /** 放回来的、发过的话里的文件（[remove] 不删它们）。 */
    private val sentFiles = java.util.Collections.synchronizedSet(HashSet<String>())

    /** 发出去：交回都做好了的附件，附件区清空（文件不删：发出去的话里还要显示、还要读）。还有在做的交回 null。 */
    fun take(): List<Attachment>? {
        val now = _drafts.value
        if (now.any { it is Draft.Working }) return null
        _drafts.value = emptyList()
        return now.mapNotNull { (it as? Draft.Ready)?.attachment }
    }

    /** 撤回排着的话：它的附件放回附件区。 */
    fun restore(list: List<Attachment>) {
        if (list.isNotEmpty()) _drafts.update { it + list.map(Draft::Ready) }
    }

    /** 撤回以后放回来的文件（已经在会话工作目录的 `附件/` 里，不再拷）：放回附件区。 */
    fun putBackFiles(files: List<io.github.miyu_agent.litemiyu.engine.SentFile>) {
        if (files.isEmpty()) return
        sentFiles += files.map { it.path }
        _drafts.update { now -> now + files.map { Draft.Ready(Attachment.File(ids.getAndIncrement(), it.path, it.name, it.size)) } }
    }

    /** 不再显示的图（发出去的话里的，换了会话）：删掉。 */
    fun discardFiles(paths: List<String>) {
        scope.launch { for (p in paths) if (p.startsWith(store.pending.path + "/")) File(p).delete() }
    }

    /** 点了加载的网上的图（[WebImages]）。 */
    val web = WebImages(store.web)

    fun loadWeb(url: String) {
        store.web.mkdirs()
        scope.launch { web.load(url) }
    }

    private fun count(picture: Boolean): Int = _drafts.value.count {
        when (it) {
            is Draft.Working -> it.picture == picture
            is Draft.Ready -> (it.attachment is Attachment.Picture) == picture
        }
    }

    private fun copy(uri: Uri, name: String, cwd: String) {
        val id = ids.getAndIncrement()
        _drafts.update { it + Draft.Working(id, name, false) }
        val done = try {
            store.copyFile(id, uri, name, cwd)
        } catch (e: IOException) {
            fail(id, name, Why.UNREADABLE, e)
            return
        } catch (e: SecurityException) {
            fail(id, name, Why.UNREADABLE, e)
            return
        }
        finish(id, done)
    }

    /**
     * 编一张图（[prepare]）放进第 [id] 格：不是图、读不了、缩到最后一档还超的拿掉这一格并说一句（同一批别的照旧）；只留了第一帧的
     * 附上并说一句。上限照附上这一刻的（[AttachStore.limits]）。
     */
    private fun picture(id: Long, name: String, prepare: () -> AttachStore.Stored) {
        val limits = store.limits()
        val done = try {
            prepare()
        } catch (e: ImageCodec.NotImage) {
            fail(id, name, Why.NOT_IMAGE, e)
            return
        } catch (e: ImageCodec.TooBig) {
            fail(id, name, Why.TOO_BIG, e, limits)
            return
        } catch (e: IOException) {
            fail(id, name, Why.UNREADABLE, e)
            return
        } catch (e: SecurityException) {
            fail(id, name, Why.UNREADABLE, e)
            return
        }
        finish(id, done.picture)
        if (done.firstFrame) _problem.value = Problem(name, Why.FIRST_FRAME, limits)
    }

    private fun finish(id: Long, a: Attachment) {
        var kept = false
        _drafts.update { list ->
            kept = false
            list.map { d ->
                if (d.id == id) {
                    kept = true
                    Draft.Ready(a)
                } else {
                    d
                }
            }
        }
        // 做的时候人已经去掉了这一格：做好的也删掉。
        if (!kept) store.discard(a)
    }

    private fun fail(id: Long, name: String, why: Why, e: Exception, limits: PictureLimits? = null) {
        log("attach $why: ${e.javaClass.simpleName}")
        _drafts.update { list -> list.filterNot { it.id == id } }
        _problem.value = Problem(name, why, limits)
    }
}
