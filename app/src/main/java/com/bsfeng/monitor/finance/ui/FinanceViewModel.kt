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
import com.bsfeng.monitor.finance.TrendCache
import com.bsfeng.monitor.finance.TrendGranularity
import com.bsfeng.monitor.finance.model.PeriodBucket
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

    // ========== 浏览月聚合（s07 本月档：逐日柱 + 环形图） ==========

    /**
     * 浏览月的整月统计（区间 1 日 .. 月末，逐日桶）：s07 本月档的 KPI 与主图。
     *
     * 与 [allPeriodStats] 里的 MONTH 档不是一回事：那档恒为「今天所在月 1 日 .. 今天」，
     * 这档跟月份条走（可翻到往年 / 未来月），翻月后本月档的三值才不会与月度 KPI 分叉。
     * null = 还没取到。
     */
    private val _monthStats = MutableStateFlow<PeriodStats?>(null)
    val monthStats: StateFlow<PeriodStats?> = _monthStats.asStateFlow()

    /** 浏览月一级分类金额（降序全量，环形图 / 图例的数据源）；与 [monthStats] 同批写入。 */
    private val _monthBreakdown = MutableStateFlow<List<CategoryAmount>>(emptyList())

    /** 可见性必须是 internal：[CategoryAmount] 是模块内类型，public 会报 exposing internal type。 */
    internal val monthBreakdown: StateFlow<List<CategoryAmount>> = _monthBreakdown.asStateFlow()

    // ========== 各档分类构成（s07 环形图：今日 / 本周 / 本年 / 全部） ==========

    /**
     * 档位 unitKey → 该档区间内的一级分类金额（降序全量）。
     *
     * 一次取齐：五档统计到手后的同一次刷新里，每档按自己的 fromDate..toDate 各查一次，切档不再查库。
     * **不含 month**：本月档的构成跟浏览月走（区间 1 日 .. 月末，读 [monthBreakdown]），而五档 MONTH
     * 的区间是「1 日 .. 今天」—— 两个口径同时挂在同一个 key 上必然被读错一个。
     *
     * 键仍用 [FinancePeriod.key]（"day" / "week" / "year" / "all"），与五档的 unitKey 同一套标识。
     */
    private val _periodBreakdown = MutableStateFlow<Map<String, List<CategoryAmount>>>(emptyMap())
    internal val periodBreakdown: StateFlow<Map<String, List<CategoryAmount>>> =
        _periodBreakdown.asStateFlow()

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
                // 每档的分类构成在同一批里取齐（不含 month，理由见 [breakdownByPeriod]）
                val breakdowns = breakdownByPeriod(all)
                if (token != periodSequence.get()) return@launch
                _allPeriodStats.value = all
                // 构成取失败时保留上一次的值：图表的分类块继续显示上次算出的结果，
                // 不因为一次读库抖动把整块变成空白（与三值同一口径）。
                if (breakdowns != null) _periodBreakdown.value = breakdowns
                // 五档取齐的同时把近 7 天滚动统计一起刷新：统计页进入与写入后的重取都走这里。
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
     * 一次取齐各档分类构成（key = unitKey）；失败返回 null，调用方保留旧值。
     *
     * **跳过 MONTH**：本月档的构成跟**浏览月**走（区间 1 日 .. 月末，[readMonthAggregates] 取），
     * 而五档 MONTH 的区间是「1 日 .. 今天」。两个口径挂在同一个 key 上，实现方必然读错一个。
     */
    private suspend fun breakdownByPeriod(all: List<PeriodStats>): Map<String, List<CategoryAmount>>? =
        try {
            all.filterNot { it.unitKey == FinancePeriod.MONTH.key }
                .associate { it.unitKey to manager.getPeriodBreakdown(it.fromDate, it.toDate) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FinanceViewModel", "读取各档分类构成失败", e)
            null
        }

    /**
     * 浏览月聚合（整月统计 + 一级分类构成）：读失败返回 null，调用方保留旧值。
     *
     * 与页面其余数据分开 catch：这两块只喂本月档的柱与环，读失败不该把整页推到错态
     * （交易列表、月度 KPI、预算都还能正常显示）。
     *
     * @return (整月统计, 该区间的一级分类构成)
     */
    private suspend fun readMonthAggregates(yearMonth: String): Pair<PeriodStats, List<CategoryAmount>>? =
        try {
            val stats = manager.getMonthStats(yearMonth)
            stats to manager.getPeriodBreakdown(stats.fromDate, stats.toDate)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FinanceViewModel", "读取 " + yearMonth + " 本月聚合失败", e)
            null
        }

    /** 由设置页的「多周期查询入口」开关驱动：关闭后不再取数，直接把结果清空。 */
    fun setPeriodEnabled(enabled: Boolean) {
        periodEnabled = enabled
        if (!enabled) {
            periodJob?.cancel()
            _allPeriodStats.value = emptyList()
            _periodBreakdown.value = emptyMap()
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
                // 本月档的整月统计与分类构成和上面这批一起取：同一次刷新里几块内容不会一新一旧。
                // 单独 catch（readMonthAggregates 内），读失败只保留旧值，不把整页推到错态。
                val aggregates = readMonthAggregates(yearMonth)
                if (token != loadSequence.get()) return@launch
                _monthlyTransactions.value = transactions
                _groupCounts.value = counts
                _monthlyStats.value = stats
                _categoryBreakdown.value = breakdown
                _budgets.value = budgets
                _categories.value = categories
                _accounts.value = accounts
                _availableMonths.value = months
                if (aggregates != null) {
                    _monthStats.value = aggregates.first
                    _monthBreakdown.value = aggregates.second
                }
                // 上月同期跟着浏览月一起刷新：参考线与本月柱必须同批到位，否则会出现
                // 「柱子已经是 9 月、参考线还是 8 月」的错位一帧。
                loadPreviousMonth()
                _loadFailed.value = false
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

    /**
     * 订单组交互（成员 / 候选 / 合并写操作）。
     *
     * 抽到 [FinanceGroups]：这三块状态与四个方法各自完整，留在本类只会让「月份加载 + 统计 +
     * 导入 + 预算」的聚合入口继续变胖；写成功后的刷新与提示文案由这里回注。
     */
    internal val groups = FinanceGroups(
        manager = manager,
        scope = viewModelScope,
        onCommitted = { loadMonth(_currentMonth.value) },
        onNotice = { _actionNotice.value = it },
    )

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

    // ========== 区间明细 / 分类趋势（s07 第四轮，按需一次性查询，不进 StateFlow）==========
    //
    // 这三块数据只在用户点柱 / 点 Top5 分类时才需要，放进 StateFlow 会让每次 loadMonth 都多查三次库，
    // 所以只暴露 suspend 转发：调用方在自己的协程里 await 结果，渲染在局部状态里。

    /**
     * 区间内（含两端）的交易明细，最多 [limit] 条（上限 200），按时间倒序。
     *
     * 点柱读数行下方展开「该桶的交易」用：桶区间是日期区间，直接传 `yyyy-MM-dd`。
     * 读写异常向上抛，调用方包 try/catch 落到自己的局部错态（本方法不持有状态可清）。
     */
    suspend fun rangeTransactions(fromDate: String, toDate: String, limit: Int = 50): List<Transaction> =
        manager.getRangeTransactions(fromDate, toDate, limit)

    /**
     * 区间内逐月的一级分类金额：分类 → 逐月金额（长度 = 区间跨的月数，缺月补 0.0）。
     *
     * 本年档 Top5 分类的 12 个月折线用：传该年 1/1..12/31 就得到 12 个点。
     */
    suspend fun categoryMonthlyTotals(
        fromDate: String,
        toDate: String,
        categories: List<String>,
    ): Map<String, List<Double>> = manager.getCategoryMonthlyTotals(fromDate, toDate, categories)

    /** 全库逐年的一级分类金额：分类 → (年份, 金额) 升序（缺年补 0.0）；全部档 Top5 分类的逐年折线用。 */
    suspend fun categoryYearlyTotals(categories: List<String>): Map<String, List<Pair<Int, Double>>> =
        manager.getCategoryYearlyTotals(categories)

    // ========== 分类逐桶趋势 / 上月同期（s07 分类下钻与本月对比） ==========

    /**
     * 分类逐桶趋势缓存：键 = `"<unitKey>|<分类名>"`，值 = 该档区间内该分类的定长桶序列。
     *
     * 为什么按档缓存而不是只存"当前分类"：用户在五档之间来回切（今日 → 本年 → 今日）时，
     * 回到同一档同一分类应当零等待、也不该重新查库；每个键只存最后一次的结果，内存上限是
     * 档数 × 分类数，远小于任何明细缓存。
     *
     * 键里带 unitKey 而不是只带分类名：同一个分类在"本周"和"本年"区间不同，混用键会把
     * 一种区间的柱画到另一种下面。
     */
    private val _categoryTrend = MutableStateFlow<Map<String, List<PeriodBucket>>>(emptyMap())
    val categoryTrend: StateFlow<Map<String, List<PeriodBucket>>> = _categoryTrend.asStateFlow()

    private val _categoryTrendLoading = MutableStateFlow(false)
    val categoryTrendLoading: StateFlow<Boolean> = _categoryTrendLoading.asStateFlow()

    /**
     * 上月同期统计缓存：键 = 浏览月（yyyy-MM）。s07 本月档主图的对比参考线读它。
     *
     * 按浏览月缓存而不是只存一份：翻回上一个月时参考线立即就位，不必再查库。
     */
    private val _previousMonthStats = MutableStateFlow<Map<String, PeriodStats>>(emptyMap())
    val previousMonthStats: StateFlow<Map<String, PeriodStats>> = _previousMonthStats.asStateFlow()

    private val _previousMonthLoading = MutableStateFlow(false)
    val previousMonthLoading: StateFlow<Boolean> = _previousMonthLoading.asStateFlow()

    /** 分类趋势 / 上月同期的加载序号（同 [periodSequence] 口径：只让最新一次写状态）。 */
    private val categoryTrendSequence = AtomicInteger(0)
    private var categoryTrendJob: Job? = null
    private val previousMonthSequence = AtomicInteger(0)
    private var previousMonthJob: Job? = null

    /** 分类趋势的缓存键（**唯一**一处拼法：读写两侧都走它，避免一处带空格一处不带）。 */
    fun trendCacheKey(unitKey: String, category: String): String = TrendCache.trendKey(unitKey, category)

    /** 已缓存的分类逐桶趋势；没取过返回 null（界面渲染占位而不是一条空折线）。 */
    fun categoryTrendOf(unitKey: String, category: String): List<PeriodBucket>? =
        _categoryTrend.value[trendCacheKey(unitKey, category)]

    /** 已缓存的上月同期；没取过返回 null。 */
    fun previousMonthStatsOf(yearMonth: String): PeriodStats? = _previousMonthStats.value[yearMonth]

    /**
     * 取**指定档** + 指定分类的逐桶趋势。
     *
     * @param period 要查的档位；null（默认）= 用 [selectedPeriod]（s04 侧口径，行为与改造前一致）。
     *   s07 的档位是**页面局部状态**（默认本月），与 [selectedPeriod]（默认今日）不是同一份值：
     *   不显式传就会把「今日该分类的小时桶」画在「本月逐日」的轴上（24 格 vs 31 格，整张图对不上）。
     *
     * 区间与粒度都从**已有状态**换算（不重新判定"今天是几号"）：本月档跟浏览月走（读 [monthStats]，
     * 区间 1 日 .. 月末），其余档读 [allPeriodStats] 的对应档；粒度映射固定在
     * [TrendGranularity.ofPeriod]，与主图分桶同构。还没取到该档统计时直接返回 —— 等统计到位后
     * 由界面重新触发，免得用空区间查一次库得到一条 0 折线。
     *
     * 失败不清旧值（与 [loadPeriods] 同一口径）：一次读库抖动不该把已经画出来的折线变成空白。
     */
    fun loadCategoryTrend(category: String, period: FinancePeriod? = null) {
        // 参数与局部值不同名：同名 val 会与形参「conflicting declarations」
        val target = period ?: _selectedPeriod.value
        val range = trendRangeOf(target) ?: return
        val key = trendCacheKey(target.key, category)
        val token = categoryTrendSequence.incrementAndGet()
        categoryTrendJob?.cancel()
        _categoryTrendLoading.value = true
        categoryTrendJob = viewModelScope.launch {
            val buckets = readOrNull("读取分类逐桶趋势失败") {
                manager.getCategoryTrend(
                    category = category,
                    fromDate = range.first,
                    toDate = range.second,
                    granularity = TrendGranularity.ofPeriod(target),
                )
            }
            if (token != categoryTrendSequence.get()) return@launch
            _categoryTrend.value = TrendCache.keep(_categoryTrend.value, key, buckets)
            _categoryTrendLoading.value = false
        }
    }

    /** 某档的可比区间：本月档读浏览月统计，其余档读五档一次取齐的结果；都还没到时返回 null。 */
    private fun trendRangeOf(period: FinancePeriod): Pair<String, String>? =
        if (period == FinancePeriod.MONTH) {
            _monthStats.value?.let { it.fromDate to it.toDate }
        } else {
            _allPeriodStats.value.firstOrNull { it.unitKey == period.key }?.let { it.fromDate to it.toDate }
        }

    /**
     * 取当前浏览月的上月同期统计（s07 本月档对比参考线）；失败保留旧值、不清空。
     *
     * 只认 [currentMonth]，不看 [selectedPeriod]：参考线只属于本月档，翻到别的档不该多查一次库。
     */
    fun loadPreviousMonth() {
        val month = _currentMonth.value
        val token = previousMonthSequence.incrementAndGet()
        previousMonthJob?.cancel()
        _previousMonthLoading.value = true
        previousMonthJob = viewModelScope.launch {
            val stats = readOrNull("读取 $month 上月同期失败") { manager.getPreviousMonthStats(month) }
            if (token != previousMonthSequence.get()) return@launch
            _previousMonthStats.value = TrendCache.keep(_previousMonthStats.value, month, stats)
            _previousMonthLoading.value = false
        }
    }

    /**
     * 读一次库：只吞 Exception、**重抛取消**，失败落 null（与 [runFinanceWrite] 同一条纪律）。
     *
     * 为什么抽出来：「失败保留旧值」是这个页面既有的口径（[loadPeriods]），落到调用方就是
     * 「try/catch + 判 null + 只在成功时覆盖」，写两遍两处迟早会分叉成两种行为。
     * 覆盖规则本身在 [TrendCache.keep] 里（纯逻辑，可 JVM 单测）。
     */
    private suspend fun <T> readOrNull(what: String, block: suspend () -> T): T? =
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FinanceViewModel", what, e)
            null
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