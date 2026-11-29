package com.bsfeng.monitor.finance.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinanceInsertSignal
import com.bsfeng.monitor.finance.FinanceManager
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.ListEntry
import com.bsfeng.monitor.finance.TransactionGrouping
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.importer.BillImporter
import com.bsfeng.monitor.finance.PandaImporter
import com.bsfeng.monitor.finance.importer.BillImportResult
import com.bsfeng.monitor.finance.model.Account
import com.bsfeng.monitor.finance.model.Budget
import com.bsfeng.monitor.finance.model.Category
import com.bsfeng.monitor.finance.model.FinanceStats
import com.bsfeng.monitor.finance.model.Transaction
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.Locale
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

/**
 * 记账模块 ViewModel。
 *
 * 管理记账 UI 的所有状态，提供对 FinanceManager 的协程封装。
 */
class FinanceViewModel(application: Application) : AndroidViewModel(application) {

    private val manager = FinanceManager.getInstance(application)
    private val importer = PandaImporter(manager)

    /** 支付宝 / 微信账单导入（.csv / .xlsx / .zip）；与 [importer] 各管一类文件，互不替代。 */
    private val billImporter = BillImporter(manager)

    // ========== 状态 ==========

    private val _currentMonth = MutableStateFlow(currentMonthStr())
    val currentMonth: StateFlow<String> = _currentMonth.asStateFlow()

    private val _monthlyTransactions = MutableStateFlow<List<Transaction>>(emptyList())
    val monthlyTransactions: StateFlow<List<Transaction>> = _monthlyTransactions.asStateFlow()

    /**
     * 组键 → 整组笔数（含其他月份）。
     *
     * 列表折叠成一行时要显示「共 N 笔」，N 必须是整组而不是当月那几笔；跨月组的当月成员
     * 可能只有 1 笔，按当月数会显示成「共 1 笔」的假组。
     */
    private val _groupCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val groupCounts: StateFlow<Map<String, Int>> = _groupCounts.asStateFlow()

    private val _monthlyStats = MutableStateFlow(FinanceStats())
    val monthlyStats: StateFlow<FinanceStats> = _monthlyStats.asStateFlow()

    private val _categoryBreakdown = MutableStateFlow<Map<String, Double>>(emptyMap())
    val categoryBreakdown: StateFlow<Map<String, Double>> = _categoryBreakdown.asStateFlow()

    private val _budgets = MutableStateFlow<List<Budget>>(emptyList())
    val budgets: StateFlow<List<Budget>> = _budgets.asStateFlow()

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories.asStateFlow()

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    private val _availableMonths = MutableStateFlow<List<String>>(emptyList())
    val availableMonths: StateFlow<List<String>> = _availableMonths.asStateFlow()

    /** 月份切换越界提示（一次性消费；原型 s04/s06/s07 月份条到边界时的 toast 口径）。 */
    private val _monthNotice = MutableStateFlow<String?>(null)
    val monthNotice: StateFlow<String?> = _monthNotice.asStateFlow()

    fun consumeMonthNotice() {
        _monthNotice.value = null
    }

    /**
     * 写操作成功提示（一次性；列表页消费后清空）。
     *
     * 文案口径取 s05-save「已保存 · 支出 餐饮 ¥38.00」与 s05-del-confirm「已删除这笔交易」，
     * 1.6s 停留由 `AppToast` 统一；本状态只回答「哪条文案 + 哪种触感」，不参与取数 / 排序 / 筛选。
     */
    private val _actionNotice = MutableStateFlow<FinanceActionNotice?>(null)
    val actionNotice: StateFlow<FinanceActionNotice?> = _actionNotice.asStateFlow()

    fun consumeActionNotice() {
        _actionNotice.value = null
    }

    // 导入状态
    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _importResult = MutableStateFlow<PandaImporter.ImportResult?>(null)
    val importResult: StateFlow<PandaImporter.ImportResult?> = _importResult.asStateFlow()

    /** 账单导入（支付宝 / 微信）的结果；与 [importResult] 互斥，同一时刻只有一个非空。 */
    private val _billImportResult = MutableStateFlow<BillImportResult?>(null)
    val billImportResult: StateFlow<BillImportResult?> = _billImportResult.asStateFlow()

    // 加载状态
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /**
     * 当前月读取是否**真实失败**（异常，不是 DEBUG 演示态）。
     *
     * 列表页据此把「读不出来」渲染成错态卡而不是空态卡（s04-error 前置「本地数据库读取失败」）；
     * 读取本身不抛给调用方 —— 抛出去会打穿 viewModelScope，用户只会看到空白的空态。
     */
    private val _loadFailed = MutableStateFlow(false)
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    // ========== 五档周期统计（s04 统计汇总 pane） ==========

    /**
     * 当前选中的时间单位（今日 / 本周 / 本月 / 本年 / 全部）。
     *
     * 只存「选中哪一档」，不存数据本身：数据由 [allPeriodStats] 一次取齐，切换档位不重新查库。
     */
    private val _selectedPeriod = MutableStateFlow(FinancePeriod.DAY)
    val selectedPeriod: StateFlow<FinancePeriod> = _selectedPeriod.asStateFlow()

    /** 五档一次取齐的结果（顺序与 unitbar 一致）；没取到时为空列表（界面显示占位而不是 0）。 */
    private val _allPeriodStats = MutableStateFlow<List<PeriodStats>>(emptyList())
    val allPeriodStats: StateFlow<List<PeriodStats>> = _allPeriodStats.asStateFlow()

    /** 周期聚合入口是否可用（设置页开关的消费点；关闭时不发查询）。 */
    private var periodEnabled: Boolean = true

    /** 周期统计加载序号：只有最新一次有权写状态（同 [loadSequence] 的口径）。 */
    private val periodSequence = AtomicInteger(0)
    private var periodJob: Job? = null

    // ========== 年度聚合（s07 年度趋势 / 年度 Top 分类 / 年累计 / 周均） ==========

    /**
     * 当前**浏览月所属自然年**的年度统计（12 个月分桶 + 支出 / 收入合计）。
     *
     * 口径跟月份条走而不是写死「今年」：统计页能翻到往年，翻到 2025 年时年度趋势与 Top 分类
     * 必须跟着变成 2025 年（见 [FinancePeriodRange.yearRangeOf]）。null = 还没取到。
     */
    private val _yearStats = MutableStateFlow<PeriodStats?>(null)
    val yearStats: StateFlow<PeriodStats?> = _yearStats.asStateFlow()

    /** 年度 Top 一级分类（金额降序，最多 [YEAR_TOP_CATEGORY_LIMIT] 个）；与 [yearStats] 同一次刷新写入。 */
    private val _yearTopCategories = MutableStateFlow<List<CategoryAmount>>(emptyList())

    /**
     * 可见性必须是 internal：[CategoryAmount] 是模块内类型，写成 public 会报
     * 「public property exposes its internal type argument」（构建期硬错误）。
     * 统计页与本 ViewModel 同模块，读它不受影响。
     */
    internal val yearTopCategories: StateFlow<List<CategoryAmount>> = _yearTopCategories.asStateFlow()

    /** 年度聚合加载序号（切月 / 切页会连着触发，只让最新一次写状态）。 */
    private val yearSequence = AtomicInteger(0)
    private var yearJob: Job? = null

    // ========== 近 7 天滚动统计（s04「近 7 天收支」卡） ==========

    /**
     * 近 7 天滚动统计（今天 + 往前 6 天，含今天）。
     *
     * 不并进 [allPeriodStats]：五档的 WEEK 是「本周一..今天」，而这张卡的原型口径是连续的
     * 7 个日期（s04:274-278 的 08..14），周二看也要有 7 根柱。也不跟月份条走 —— 翻到往年
     * 月份时它仍回答「最近 7 天」，与五档各自的区间口径互不影响。
     */
    private val _lastDaysStats = MutableStateFlow<PeriodStats?>(null)
    val lastDaysStats: StateFlow<PeriodStats?> = _lastDaysStats.asStateFlow()

    /** 近 7 天统计加载序号（同 [periodSequence] 的口径：只让最新一次写状态）。 */
    private val lastDaysSequence = AtomicInteger(0)
    private var lastDaysJob: Job? = null

    /**
     * 重新取「今天往前 7 天」的滚动统计。
     *
     * 失败不清空已有结果（与 [loadPeriods] 同一口径）：一次读库抖动不该把已画出来的柱变空。
     */
    fun loadLastDays() {
        val token = lastDaysSequence.incrementAndGet()
        lastDaysJob?.cancel()
        lastDaysJob = viewModelScope.launch {
            try {
                val stats = manager.getLastDaysStats()
                if (token == lastDaysSequence.get()) _lastDaysStats.value = stats
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FinanceViewModel", "读取近 7 天统计失败", e)
            }
        }
    }

    /** 选中某一档：只改选中态，数据已经一次取齐，不再发查询。 */
    fun selectPeriod(period: FinancePeriod) {
        _selectedPeriod.value = period
    }

    /**
     * 记账页子 Tab（0=交易明细 / 1=统计汇总）。
     *
     * 放在 ViewModel 而不是屏内 rememberSaveable：本屏随 Tab 切换整体离开组合，
     * rememberSaveable 依赖同一调用点复入才恢复，实测切走再回来会被重置成「交易明细」；
     * ViewModel 活在 Activity 生命周期里，切 Tab / 进出子路由都保住用户选的那一段。
     */
    private val _subTab = MutableStateFlow(FINANCE_SUBTAB_DETAIL)
    val subTab: StateFlow<Int> = _subTab.asStateFlow()

    fun selectSubTab(index: Int) {
        _subTab.value = index.coerceIn(0, FINANCE_SUBTAB_STATS)
    }

    /**
     * 重新取五档统计（进入本屏 / 写操作后调用）。
     *
     * 一次查询取齐五档：切档时界面零等待；比「切一档查一次」少 4 次库查询，
     * 也避免快速来回切档时旧档结果覆盖新档。
     */
    fun loadPeriods() {
        if (!periodEnabled) return
        val token = periodSequence.incrementAndGet()
        periodJob?.cancel()
        periodJob = viewModelScope.launch {
            try {
                val all = manager.getPeriodStatsAll()
                if (token != periodSequence.get()) return@launch
                _allPeriodStats.value = all
                // 五档取齐的同时把年度聚合（趋势 / Top 分类）与近 7 天滚动统计一起刷新：
                // 统计页进入与写入后的重取都走这里，几块内容不会一新一旧。
                loadYearSummary()
                loadLastDays()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 周期统计失败不清空已有结果：图表继续显示上一次算出的值，
                // 免得出一次抖动就把整块统计变成空白（与列表页「有缓存不清」同一口径）。
                Log.w("FinanceViewModel", "读取五档周期统计失败", e)
            }
        }
    }

    /**
     * 重新取「浏览月所属自然年」的年度聚合：12 个月趋势 + 一级分类 Top5（s07 三块年度内容的数据源）。
     *
     * 与 [loadPeriods] 分开是因为它的口径跟**月份条**走（往年 / 今年末），而五档里的 YEAR 档恒为
     * 「今天所在的年」。切月只触发 [loadMonth]，所以这里必须由 [loadMonth] 与统计页入口各自调一次，
     * 否则翻到 2025 年看到的还是今年的趋势与 Top 分类。
     *
     * 失败不清空已有结果（与 [loadPeriods] 同一口径）：一次读库抖动不该把已经算出来的图表变空。
     */
    fun loadYearSummary(yearMonth: String = _currentMonth.value) {
        val year = yearMonth.take(4).toIntOrNull() ?: return
        val token = yearSequence.incrementAndGet()
        yearJob?.cancel()
        yearJob = viewModelScope.launch {
            try {
                val stats = manager.getYearStats(year)
                val tops = manager.getYearTopCategories(stats.fromDate, stats.toDate)
                if (token != yearSequence.get()) return@launch
                _yearStats.value = stats
                _yearTopCategories.value = tops
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FinanceViewModel", "读取 " + year + " 年年度聚合失败", e)
            }
        }
    }

    /** 由设置页的「多周期查询入口」开关驱动：关闭后不再取数，直接把结果清空。 */
    fun setPeriodEnabled(enabled: Boolean) {
        periodEnabled = enabled
        if (!enabled) {
            periodJob?.cancel()
            _allPeriodStats.value = emptyList()
        } else {
            loadPeriods()
        }
    }

    /** 当前选中档的结果（未取到时返回 null，界面按空态渲染）。 */
    fun currentPeriodStats(): PeriodStats? = periodStatsOf(_allPeriodStats.value, _selectedPeriod.value)

    /**
     * 从一次取齐的五档结果里挑出指定档（纯函数，界面可直接用，便于 JVM 单测）。
     *
     * 找不到该档时返回 null 而不是「随便给一档」：把别的档金额画到「今日」下面比留空更糟，
     * 界面用 null 渲染占位。
     */
    fun periodStatsOf(all: List<PeriodStats>, period: FinancePeriod): PeriodStats? =
        all.firstOrNull { it.unitKey == period.key }

    /** 当前这次加载的协程（新加载会取消它，避免过期结果覆盖新结果） */
    private var loadJob: Job? = null

    /** 加载序号：只有最新一次加载有权写状态、清 loading */
    private val loadSequence = AtomicInteger(0)

    // ========== 初始化 ==========

    init {
        // 种子数据（分类/账户）初始化在后台协程完成后再加载数据，
        // 避免主线程同步建库造成卡顿
        viewModelScope.launch {
            manager.ensureInitialized()
            loadCurrentMonth()
        }
        observeExternalChanges()
    }

    /**
     * 订阅 [FinanceManager.changeVersion]：任何写操作（含自动记账落库、导入、预算）成功后
     * 重新加载当前浏览月。
     *
     * - `drop(1)` 跳过订阅瞬间的版本值 —— 首次加载由上面的 init 协程负责，不必重复读库；
     * - 加载是只读的，不会 bump，所以不存在「加载 → 版本变化 → 再加载」的自激循环；
     * - 重入由 [loadMonth] 里的 job 取消 + token 兜住，连着触发两次也只留最后一次结果。
     */
    private fun observeExternalChanges() {
        viewModelScope.launch {
            manager.changeVersion.drop(1).collect {
                loadMonth(_currentMonth.value)
            }
        }
    }

    fun loadCurrentMonth(onResult: (Result<Unit>) -> Unit = {}) {
        loadMonth(_currentMonth.value, onResult)
    }

    /**
     * 读取某个月的全部页面数据。
     *
     * @param onResult 本次读取的**真实结果**（成功后 [loadFailed] 复位、失败后置位）。重试入口据此决定
     *   「停在错态」还是「回到有数据态」——失败时不得弹成功提示（s04-retry 边界「再次失败保持错态、
     *   不叠加第二个 toast」）。默认空实现，既有调用方行为不变。
     */
    fun loadMonth(yearMonth: String, onResult: (Result<Unit>) -> Unit = {}) {
        _currentMonth.value = yearMonth
        // 同一时刻只保留一次加载：切 Tab / ON_RESUME / 变更通知常在同一批帧里连着触发。
        // token 防止被取消的旧协程把过期结果写回来（跨月切换时尤其明显）。
        val token = loadSequence.incrementAndGet()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _loading.value = true
            try {
                val transactions = manager.getMonthlyTransactions(yearMonth)
                val counts = manager.countGroupMembers(TransactionGrouping.groupKeysOf(transactions))
                val stats = manager.getMonthlyStats(yearMonth)
                val breakdown = manager.getCategoryBreakdown(yearMonth)
                val budgets = manager.getMonthlyBudget(yearMonth)
                val categories = manager.getAllCategories()
                val accounts = manager.getAllAccounts()
                val months = manager.getAvailableMonths()
                if (token != loadSequence.get()) return@launch
                _monthlyTransactions.value = transactions
                _groupCounts.value = counts
                _monthlyStats.value = stats
                _categoryBreakdown.value = breakdown
                _budgets.value = budgets
                _categories.value = categories
                _accounts.value = accounts
                _availableMonths.value = months
                _loadFailed.value = false
                // 月份条翻页只走 loadMonth：年度区块（趋势 / Top 分类 / 年累计）必须跟着浏览月重取。
                loadYearSummary(yearMonth)
                // 近 7 天卡与浏览月无关，但写操作后可能有新的一笔落进这 7 天，所以一起重取。
                loadLastDays()
                onResult(Result.success(Unit))
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 被新加载取代：这不是失败，不能把错态推给用户
                throw e
            } catch (e: Exception) {
                // 读库异常此前会直接抛穿协程、屏幕只留下空态；改为落到错态并如实回执。
                Log.w("FinanceViewModel", "读取 " + yearMonth + " 记账数据失败", e)
                if (token == loadSequence.get()) {
                    _loadFailed.value = true
                    onResult(Result.failure(e))
                }
            } finally {
                // 只有仍在位的那次加载有权清掉 loading，否则会把新加载的指示器提前灭掉
                if (token == loadSequence.get()) _loading.value = false
            }
        }
    }

    /** 切换到上一个月：已在最早可浏览月时只提示、不改月份（接 [availableMonths] 边界）。 */
    fun previousMonth() {
        val ym = _currentMonth.value
        val earliest = _availableMonths.value.minOrNull()
        if (earliest != null && ym <= earliest) {
            _monthNotice.value = "已经是可浏览的最早月份（" + monthLabelOf(ym) + "）"
            return
        }
        val parts = ym.split("-")
        val year = parts[0].toInt()
        val month = parts[1].toInt()
        val newMonth = if (month == 1) "${year - 1}-12" else String.format(Locale.US, "%04d-%02d", year, month - 1)
        loadMonth(newMonth)
    }

    /** 切换到下一个月：已在最新可浏览月时只提示、不改月份（接 [availableMonths] 边界）。 */
    fun nextMonth() {
        val ym = _currentMonth.value
        val latest = _availableMonths.value.maxOrNull()
        if (latest != null && ym >= latest) {
            _monthNotice.value = "已经是可浏览的最新月份（" + monthLabelOf(ym) + "）"
            return
        }
        val parts = ym.split("-")
        val year = parts[0].toInt()
        val month = parts[1].toInt()
        val newMonth = if (month == 12) "${year + 1}-01" else String.format(Locale.US, "%04d-%02d", year, month + 1)
        loadMonth(newMonth)
    }

    /** 切换到当前月 */
    fun goToCurrentMonth() {
        loadMonth(currentMonthStr())
    }

    // ========== 交易操作 ==========
    //
    // 这里保留写后显式 loadMonth 作为兜底（即使通知订阅出问题，自己的改动也立刻可见）；
    // 通知链路同时会触发一次加载，两者被 [loadMonth] 的 job 取消 + token 合并成一次结果。

    /**
     * 新增一笔交易。
     *
     * 写库异常此前会直接抛穿 viewModelScope（协程里的未捕获异常会崩进程）：用户刚填的
     * 金额 / 分类 / 说明全丢，而且零提示。锚点 s14a-save 的失败路径在实现里根本不存在。
     * 现在失败落到 [actionNotice]（1.6s toast），表单的输入随组合卸载由路由保留，
     * 进程不崩、用户知道「没存上、可以再点一次」。
     *
     * @param onResult 本次写入的**真实结果**。默认空实现，既有调用方行为不变；
     *   需要「失败就停在表单、成功才返回」的调用方（s14a）据此分流。
     */
    fun addTransaction(tx: Transaction, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch {
            val result = runFinanceWrite { manager.addTransaction(tx) }
            result.onSuccess { id ->
                // 锚点 s14a-save / s05-save：手动保存的新行也要「就地出现并高亮 1.6s」。
                // 与自动记账共用同一条「刚落库」一次性信号（lead 裁定：口径优先于旧 KDoc），
                // 列表侧消费一次即清；编辑 / 切 Tab / 回前台重载都不点亮。
                FinanceInsertSignal.mark(id)
                _actionNotice.value = FinanceActionNotice(savedNoticeMessage(tx), deleted = false)
                loadMonth(_currentMonth.value)
            }.onFailure { e ->
                Log.w("FinanceViewModel", "新增交易写库失败", e)
                _actionNotice.value = FinanceActionNotice(SAVE_FAILED_NOTICE, deleted = false)
            }
            onResult(result.map { Unit })
        }
    }

    /**
     * 删除一笔交易。失败不再打穿协程，给用户一句「没删掉」而不是整页崩掉。
     *
     * @param onResult 本次删除的真实结果（见 [addTransaction]）。
     */
    fun deleteTransaction(id: Long, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch {
            val result = runFinanceWrite { manager.deleteTransaction(id) }
            result.onSuccess {
                _actionNotice.value = FinanceActionNotice(DELETE_NOTICE, deleted = true)
                loadMonth(_currentMonth.value)
            }.onFailure { e ->
                Log.w("FinanceViewModel", "删除交易写库失败", e)
                _actionNotice.value = FinanceActionNotice(DELETE_FAILED_NOTICE, deleted = false)
            }
            onResult(result)
        }
    }

    /**
     * 更新一笔交易。失败同样是可见提示 + 回执，不打穿 viewModelScope。
     *
     * @param onResult 本次更新的真实结果（见 [addTransaction]）。
     */
    fun updateTransaction(tx: Transaction, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch {
            val result = runFinanceWrite { manager.updateTransaction(tx) }
            result.onSuccess {
                _actionNotice.value = FinanceActionNotice(savedNoticeMessage(tx), deleted = false)
                loadMonth(_currentMonth.value)
            }.onFailure { e ->
                Log.w("FinanceViewModel", "更新交易写库失败", e)
                _actionNotice.value = FinanceActionNotice(UPDATE_FAILED_NOTICE, deleted = false)
            }
            onResult(result)
        }
    }

    // ========== 订单组（合并 / 取消合并） ==========

    /** 当前编辑的那笔所在组的全部成员（按发生时间升序）；未分组为空。 */
    private val _groupMates = MutableStateFlow<List<Transaction>>(emptyList())
    val groupMates: StateFlow<List<Transaction>> = _groupMates.asStateFlow()

    /** 合并候选（近 180 天）；点开合并抽屉时才加载，避免每次进编辑页白读一次。 */
    private val _mergeCandidates = MutableStateFlow<List<Transaction>>(emptyList())
    val mergeCandidates: StateFlow<List<Transaction>> = _mergeCandidates.asStateFlow()

    /** 合并 / 取消合并进行中：按钮据此禁用，挡住连点写两次。 */
    private val _groupBusy = MutableStateFlow(false)
    val groupBusy: StateFlow<Boolean> = _groupBusy.asStateFlow()

    /**
     * 编辑页进入 / 合并后刷新组信息：传 null（新增）直接清空，不读库。
     *
     * **按 id 重新读库**而不是用传进来的对象：合并刚发生时路由里的 `editing` 还是旧快照
     * （groupKey 为空），拿旧对象查组会得到空列表，界面看起来像「合并没生效」。
     */
    fun loadGroupContext(transaction: Transaction?) {
        val id = transaction?.id ?: 0L
        if (id == 0L) {
            _groupMates.value = emptyList()
            return
        }
        viewModelScope.launch {
            _groupMates.value = runCatching {
                val fresh = manager.getTransactionById(id)
                val key = fresh?.groupKey.orEmpty()
                if (key.isEmpty()) emptyList() else manager.getGroupMembers(key)
            }.getOrDefault(emptyList())
        }
    }

    /** 点开「合并到同一订单」时加载候选；自身由 UI 侧按 id 排除。 */
    fun loadMergeCandidates() {
        viewModelScope.launch {
            _mergeCandidates.value = runCatching { manager.getMergeCandidates() }.getOrDefault(emptyList())
        }
    }

    /**
     * 合并选中的若干笔；成功后刷新本月（折叠行立即生效）。
     *
     * @param onResult 真实结果：成功返回组键、不足两笔 / 写库失败返回 failure 或 null
     */
    fun mergeTransactions(ids: List<Long>, onResult: (Result<String?>) -> Unit = {}) {
        if (_groupBusy.value) return
        _groupBusy.value = true
        viewModelScope.launch {
            try {
                val key = manager.mergeTransactions(ids)
                if (key == null) {
                    onResult(Result.success(null))
                } else {
                    _actionNotice.value = FinanceActionNotice(MERGE_NOTICE, deleted = false)
                    loadMonth(_currentMonth.value)
                    onResult(Result.success(key))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FinanceViewModel", "合并交易失败", e)
                _actionNotice.value = FinanceActionNotice(MERGE_FAILED_NOTICE, deleted = false)
                onResult(Result.failure(e))
            } finally {
                _groupBusy.value = false
            }
        }
    }

    /** 把当前这笔移出组；组内只剩一笔时后端一并解散。 */
    fun unmergeTransaction(id: Long, onResult: (Result<Boolean>) -> Unit = {}) {
        if (_groupBusy.value) return
        _groupBusy.value = true
        viewModelScope.launch {
            try {
                val changed = manager.unmergeTransaction(id)
                if (changed) {
                    _actionNotice.value = FinanceActionNotice(UNMERGE_NOTICE, deleted = false)
                    loadMonth(_currentMonth.value)
                }
                onResult(Result.success(changed))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FinanceViewModel", "取消合并失败", e)
                _actionNotice.value = FinanceActionNotice(UNMERGE_FAILED_NOTICE, deleted = false)
                onResult(Result.failure(e))
            } finally {
                _groupBusy.value = false
            }
        }
    }

    // ========== 预算操作 ==========

    /**
     * 写总预算（class [setCategoryBudget] 同一口径的回执）。
     *
     * @param onResult 写入结果回执：成功 / 失败原因。UI（[BudgetScreen]）据此决定关不关弹窗 ——
     *   s06-dlg-save 边界要求「写入失败时弹窗不关、输入保留」。默认空实现，既有调用方行为不变。
     */
    fun setBudget(categoryName: String, amount: Double, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch {
            try {
                manager.setBudget(_currentMonth.value, categoryName, amount)
                loadMonth(_currentMonth.value)
                onResult(Result.success(Unit))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FinanceViewModel", "写入总预算失败", e)
                onResult(Result.failure(e))
            }
        }
    }

    /**
     * 修改某条分类预算，并把总预算行同步为「分类预算之和」（对齐原型 s06 的口径：
     * 分类预算合计等于总预算）。写入后重新加载本月数据，总额 / 百分比 / 圆环随之重算。
     *
     * 业务读写仍全部经由 [FinanceManager.setBudget]，未改动任何统计口径。
     */
    fun setCategoryBudget(categoryName: String, amount: Double, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch {
            val month = _currentMonth.value
            try {
                manager.setBudget(month, categoryName, amount)
                val sum = manager.getMonthlyBudget(month)
                    .filterNot { it.isOverall }
                    .sumOf { it.budgetAmount }
                manager.setBudget(month, "", sum)
                loadMonth(month)
                onResult(Result.success(Unit))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 两段写入不在同一事务里：第二段失败时分类预算可能已落库。这里不吞错、
                // 也不回滚（回滚同样可能失败），交给 UI 提示重试，用户重试覆盖为期望值。
                Log.w("FinanceViewModel", "写入分类预算失败", e)
                onResult(Result.failure(e))
            }
        }
    }

    // ========== 导入操作 ==========

    fun importFromPanda(dbPath: String): Deferred<PandaImporter.ImportResult> {
        val deferred = viewModelScope.async {
            _importing.value = true
            _importResult.value = null
            // 反向互斥：走熊猫导入时把账单结果清掉，结果卡不会新旧并存
            _billImportResult.value = null
            try {
                val result = importer.import(dbPath)
                _importResult.value = result
                // 导入后刷新
                if (result.importedTransactions > 0) {
                    loadMonth(_currentMonth.value)
                }
                result
            } finally {
                _importing.value = false
            }
        }
        return deferred
    }

    fun clearImportResult() {
        _importResult.value = null
        _billImportResult.value = null
    }

    /**
     * 导入支付宝 / 微信账单文件。
     *
     * 与 [importFromPanda] 同一套生命周期：置 [importing] → 清旧结果 → 跑导入 → 回填结果 →
     * 有写入才刷新当前月 → finally 复位 importing。区别只在结果类型与「有写入」的判据
     * （账单的已存在记录是**更新**而非跳过，所以看 [BillImportResult.hasWrites]）。
     *
     * @param fileName 原始文件名 —— 解析侧靠它识别渠道（alipay / wechat）与容器格式
     * @param bytes 文件原始字节（重试时调用方会再传一次同一份内容）
     */
    fun importBillFile(fileName: String, bytes: ByteArray): Deferred<BillImportResult> {
        val deferred = viewModelScope.async {
            _importing.value = true
            // 两个结果互斥：切到账单导入时，上一次熊猫导入的旧卡片必须先消失
            _importResult.value = null
            _billImportResult.value = null
            try {
                val result = billImporter.import(fileName, bytes)
                _billImportResult.value = result
                // 导入后刷新（失败 / 全跳过时不写库，也就不必重读）
                if (result.hasWrites) {
                    loadMonth(_currentMonth.value)
                }
                result
            } finally {
                _importing.value = false
            }
        }
        return deferred
    }

    fun clearBillImportResult() {
        _billImportResult.value = null
    }

    /**
     * 按请求类型分流到两个 importer 之一。
     *
     * 分流放在这里而不是 MainTabContent：调用点只需要把 UI 组装好的请求原样转交，
     * 不必同时 import 两个 importer 的结果类型，两处调用点（叠层 / 独立路由）也就不用各写一遍 when。
     */
    internal fun dispatchImport(request: ImportRequest) {
        when (request) {
            is ImportRequest.Database -> importFromPanda(request.path)
            is ImportRequest.Bill -> importBillFile(request.fileName, request.bytes)
        }
    }

    // ========== 工具方法 ==========

    /**
     * 按日期分组的**折叠后**列表：同组多笔合成一行（代表行 = 组内第一笔）。
     *
     * 分组键仍取代表行的 `date`，所以日期头的顺序与数量跟折叠前一致；
     * 组内其余成员不单独成行，但净额已按整组合并（见 [ListEntry.netAmount]）。
     */
    fun getEntriesGroupedByDate(
        transactions: List<Transaction>,
        counts: Map<String, Int>,
    ): Map<String, List<ListEntry>> =
        TransactionGrouping.fold(transactions, counts).groupBy { it.representative.date }

    /** 获取当月中文标题 "2024年5月" */
    fun getMonthDisplayName(yearMonth: String): String {
        val parts = yearMonth.split("-")
        return "${parts[0]}年${parts[1].toInt()}月"
    }

    companion object {
        fun currentMonthStr(): String {
            val now = LocalDate.now()
            return now.format(DateTimeFormatter.ofPattern("yyyy-MM"))
        }
    }
}

/**
 * 把一次写库动作收成 [Result]，并**只吞 Exception、绝不吞取消**。
 *
 * 为什么不用裸 runCatching：协程取消是 CancellationException（Exception 的子类），
 * runCatching 会把它一起捕获 —— 于是一次「切换月份导致的取消」会被当成写失败，
 * 弹一句「保存失败」给用户。这里显式重抛取消（与 [FinanceViewModel.loadMonth] /
 * [FinanceViewModel.setBudget] 的既有口径一致），其余异常落成 failure。
 *
 * 抽成独立函数是为了可单测：写库抛异常时返回失败、不向上抛（此前会打穿 viewModelScope 崩进程）。
 */
internal suspend fun <T> runFinanceWrite(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

/**
 * 一次写操作的成功提示：文案 + 触感类别（删除 = REJECT，保存 = SUCCESS）。
 *
 * 为什么由 ViewModel 出文案：它手里有交易本身的类型 / 分类 / 金额；列表页只负责把它渲染成
 * toast（`AppToast`，1.6s 停留）与触感，不再自己拼口径。
 */
data class FinanceActionNotice(
    val message: String,
    val deleted: Boolean,
)

/** 删除成功文案（s05-del-confirm 逐字）。 */
private const val DELETE_NOTICE: String = "已删除这笔交易"

/**
 * 写库失败的三句文案：告诉用户「没成功」+「重试不会写重 / 不会删错」。
 *
 * 不说「请重试」之外的细节（异常类型对用户无意义），也不说「已保存」——失败的路径
 * 绝不能复用成功文案，否则用户以为存上了。
 */
internal const val SAVE_FAILED_NOTICE: String = "保存失败 · 未写入，请重试"
internal const val DELETE_FAILED_NOTICE: String = "删除失败 · 记录还在，请重试"
internal const val UPDATE_FAILED_NOTICE: String = "保存失败 · 修改未写入，请重试"

/** 合并 / 取消合并的提示文案（成功与失败分开，失败绝不复用「已合并」）。 */
internal const val MERGE_NOTICE: String = "已合并为同一订单"
internal const val MERGE_FAILED_NOTICE: String = "合并失败 · 未改动任何记录，请重试"
internal const val UNMERGE_NOTICE: String = "已取消合并"
internal const val UNMERGE_FAILED_NOTICE: String = "取消合并失败 · 记录未改动，请重试"

/**
 * 保存成功文案（s05-save 逐字）：「已保存 · 支出 餐饮 ¥38.00」= 已保存 · 类型 分类 ¥金额。
 *
 * 分类为空（转账不写分类，见 [AddTransactionDraft.build]）时省略该段：「已保存 · 转账 ¥38.00」；
 * 金额取绝对值两位小数，退款（负金额）不显示负号 —— 用户点的是「保存成功」，不是收支方向。
 */
internal fun savedNoticeMessage(tx: Transaction): String {
    val kind = when {
        tx.isTransfer -> "转账"
        tx.isIncome -> "收入"
        tx.isRefund -> "退款"
        else -> "支出"
    }
    val category = tx.categoryName.trim()
    val categoryPart = if (category.isEmpty()) "" else " $category"
    return "已保存 · $kind$categoryPart " + yen(kotlin.math.abs(tx.amount), 2)
}