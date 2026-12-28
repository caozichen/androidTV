package dev.libretv.android

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal abstract class SourceManagerState(private val application: Application) : AndroidViewModel(application) {
    private val store = SourceStore(application)
    var managerRows by mutableStateOf(emptyList<StoredSource>())
        private set
    var managerNotice by mutableStateOf("")
        private set
    var migrationWarning by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var preview by mutableStateOf<ImportPreview?>(null)
        private set
    val testing = mutableStateListOf<String>()
    val checkResults = mutableStateMapOf<String, String>()
    var editing by mutableStateOf(false)
        private set
    var editingId by mutableStateOf<String?>(null)
        private set
    var draftName by mutableStateOf("")
    var draftUrl by mutableStateOf("")
    var draftDetail by mutableStateOf("")
    private val checks = mutableMapOf<String, Job>()
    val failed = mutableStateListOf<String>()
    val delays = mutableStateMapOf<String, Long>()
    var sortFast by mutableStateOf(false)

    fun exportDocument(uri: Uri) = operation {
        val data = encodeSources(managerRows)
        withContext(Dispatchers.IO) {
            val stream = application.contentResolver.openOutputStream(uri, "wt")
                ?: throw IllegalArgumentException("无法写入文件")
            stream.use { it.write(data.toByteArray()) }
        }
        managerNotice = "已导出 ${managerRows.size} 个片源"
    }

    private fun forgetCheck(id: String) {
        checks.remove(id)?.cancel()
        testing.remove(id)
        failed.remove(id)
        delays.remove(id)
        checkResults.remove(id)
    }

    fun disableFailed() = operation {
        val ids = failed.toList()
        for (id in ids) if (id in failed) store.setEnabled(id, false)
        load()
        managerNotice = "已停用检测失败的片源，可随时重新开启"
    }

    private var reading: Job? = null

    protected abstract fun onSourcesChanged()

    private suspend fun load() {
        val updated = store.sources.first()
        if (managerRows != updated) {
            managerRows = updated
            onSourcesChanged()
        }
    }

    private fun operation(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        managerNotice = ""
        viewModelScope.launch {
            try {
                load()
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                managerNotice = e.message ?: "请检查输入后重试"
            } catch (_: Exception) {
                managerNotice = "无法访问本地片源数据，请重试"
            } finally {
                busy = false
            }
        }
    }

    fun refreshSources() = operation { migrationWarning = store.legacyWarning() }

    fun editSource(source: StoredSource? = null) {
        managerNotice = ""
        editingId = source?.id
        draftName = source?.name.orEmpty()
        draftUrl = source?.url.orEmpty()
        draftDetail = source?.detail.orEmpty()
        editing = true
    }

    fun closeEditor() {
        editing = false
        editingId = null
        draftName = ""
        draftUrl = ""
        draftDetail = ""
    }

    fun saveSource() = operation {
        val id = editingId
        val item = manualSource(draftName, draftUrl).copy(
            detail = draftDetail.takeIf { it.isNotBlank() }?.let { manualSource("",it).url })
        if (id == null) {
            val count = store.add(listOf(item))
            require(count > 0) { "此点播源已存在" }
        } else {
            val old = requireNotNull(managerRows.find { it.id == id }) { "片源已删除" }
            if (old.url == item.url && old.detail == item.detail) store.rename(id, draftName)
            else {
                store.replace(old, item)
                forgetCheck(id)
            }
        }
        load()
        closeEditor()
        managerNotice = if (id == null) "已添加点播源" else "已更新片源"
    }

    fun setEnabled(id: String, enabled: Boolean) = operation {
        store.setEnabled(id, enabled)
        load()
    }

    fun deleteSource(id: String) = operation {
        store.delete(id)
        forgetCheck(id)
        load()
        managerNotice = "已删除点播源"
    }

    fun testSource(id: String) {
        val source = managerRows.find { it.id == id } ?: return
        if (id in testing) return
        testing.add(id)
        failed.remove(id)
        delays.remove(id)
        checks[id] = viewModelScope.launch {
            val start = android.os.SystemClock.elapsedRealtime()
            try {
                val result = try {
                    checkCatalog(CmsSource(source.name, source.url))
                    val ms = android.os.SystemClock.elapsedRealtime() - start
                    delays[id] = ms
                    "目录可访问 · $ms ms"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed.add(id)
                    catalogErrorText(e)
                }
                if (managerRows.any { it.id == id }) {
                    val time = DateFormat.getTimeInstance().format(Date())
                    checkResults[id] = "$time · $result"
                }
            } finally {
                if (checks[id] === coroutineContext[Job]) { testing.remove(id); checks.remove(id) }
            }
        }
    }

    fun importDocument(uri: Uri) {
        if (busy) return
        busy = true
        managerNotice = ""
        preview = null
        reading = viewModelScope.launch {
            try {
                load()
                val known = managerRows.map { it.url }.toSet()
                preview = withContext(Dispatchers.IO) {
                    val stream = application.contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("无法打开文件，请重新选择")
                    parseSourceList(stream.use(::readSourceText), known)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                managerNotice = e.message ?: "请检查文件格式"
            } catch (_: Exception) {
                managerNotice = "读取失败，请检查文件权限后重试"
            } finally {
                busy = false
                reading = null
            }
        }
    }

    fun confirmImport(items: List<SourceCandidate>) {
        val current = preview ?: return
        if (items.isEmpty() || !current.additions.toHashSet().containsAll(items)) return
        operation {
            val count = store.add(items)
            load()
            preview = null
            managerNotice = "已导入 $count 个点播源"
        }
    }

    fun cancelImport() {
        if (busy) return
        preview = null
        managerNotice = ""
    }

    fun closeManager() {
        reading?.cancel()
        preview = null
        managerNotice = ""
    }
}
