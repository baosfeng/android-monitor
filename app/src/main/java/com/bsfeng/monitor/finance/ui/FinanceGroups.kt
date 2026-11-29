package com.bsfeng.monitor.finance.ui

// 来源：订单合并；职责：编辑页的组上下文（成员 / 合并候选 / 忙状态）与合并、取消合并的写操作。
// 从 FinanceViewModel 抽出：这三块状态与四个写方法各自完整，留在 ViewModel 里只会继续撑大那个文件。

import android.util.Log
import com.bsfeng.monitor.finance.FinanceManager
import com.bsfeng.monitor.finance.model.Transaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 订单组交互的控制器。
 *
 * 与 ViewModel 的分工：本类只管「组上下文 + 合并写操作」，月份列表的刷新与提示文案都通过
 * 构造参数回注 —— 它不需要知道当前浏览月，也不知道 toast 怎么渲染。
 *
 * @param onCommitted 写成功后的刷新钩子（ViewModel 注入 loadMonth）
 * @param onNotice 提示文案出口（ViewModel 注入 actionNotice）
 */
internal class FinanceGroups(
    private val manager: FinanceManager,
    private val scope: CoroutineScope,
    private val onCommitted: () -> Unit,
    private val onNotice: (FinanceActionNotice) -> Unit,
) {

    /** 当前编辑的那笔所在组的全部成员（按发生时间升序）；未分组为空。 */
    private val _mates = MutableStateFlow<List<Transaction>>(emptyList())
    val mates: StateFlow<List<Transaction>> = _mates.asStateFlow()

    /** 合并候选（近 180 天）；点开合并抽屉时才加载，避免每次进编辑页白读一次。 */
    private val _candidates = MutableStateFlow<List<Transaction>>(emptyList())
    val candidates: StateFlow<List<Transaction>> = _candidates.asStateFlow()

    /** 合并 / 取消合并进行中：按钮据此禁用，挡住连点写两次。 */
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /**
     * 编辑页进入 / 合并后刷新组信息：传 null（新增）直接清空，不读库。
     *
     * **按 id 重新读库**而不是用传进来的对象：合并刚发生时路由里的 `editing` 还是旧快照
     * （groupKey 为空），拿旧对象查组会得到空列表，界面看起来像「合并没生效」。
     */
    fun loadContext(transaction: Transaction?) {
        val id = transaction?.id ?: 0L
        if (id == 0L) {
            _mates.value = emptyList()
            return
        }
        scope.launch {
            _mates.value = runCatching {
                val fresh = manager.getTransactionById(id)
                val key = fresh?.groupKey.orEmpty()
                if (key.isEmpty()) emptyList() else manager.getGroupMembers(key)
            }.getOrDefault(emptyList())
        }
    }

    /** 点开「合并到同一订单」时加载候选；自身由 UI 侧按 id 排除。 */
    fun loadCandidates() {
        scope.launch {
            _candidates.value = runCatching { manager.getMergeCandidates() }.getOrDefault(emptyList())
        }
    }

    /**
     * 合并选中的若干笔；成功后刷新本月（折叠行立即生效）。
     *
     * @param onResult 真实结果：成功返回组键、不足两笔 / 写库失败返回 null 或 failure
     */
    fun merge(ids: List<Long>, onResult: (Result<String?>) -> Unit = {}) {
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            try {
                val key = manager.mergeTransactions(ids)
                if (key == null) {
                    onResult(Result.success(null))
                } else {
                    onNotice(FinanceActionNotice(MERGE_NOTICE, deleted = false))
                    onCommitted()
                    onResult(Result.success(key))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FinanceGroups", "合并交易失败", e)
                onNotice(FinanceActionNotice(MERGE_FAILED_NOTICE, deleted = false))
                onResult(Result.failure(e))
            } finally {
                _busy.value = false
            }
        }
    }

    /** 把当前这笔移出组；组内只剩一笔时后端一并解散。 */
    fun unmerge(id: Long, onResult: (Result<Boolean>) -> Unit = {}) {
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            try {
                val changed = manager.unmergeTransaction(id)
                if (changed) {
                    onNotice(FinanceActionNotice(UNMERGE_NOTICE, deleted = false))
                    onCommitted()
                }
                onResult(Result.success(changed))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FinanceGroups", "取消合并失败", e)
                onNotice(FinanceActionNotice(UNMERGE_FAILED_NOTICE, deleted = false))
                onResult(Result.failure(e))
            } finally {
                _busy.value = false
            }
        }
    }
}
