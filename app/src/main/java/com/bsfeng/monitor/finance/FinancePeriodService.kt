package com.bsfeng.monitor.finance

// 来源：记账「时间单位查询」需求（原型 s04）；职责：把五档周期的 DAO 查询组装成 PeriodStats（三值 + 笔数 + 分桶）。
// 纯组装：区间与标签口径来自 FinancePeriodRange，SQL 来自 FinancePeriodAggregator，本层不做金额计算。

import com.bsfeng.monitor.finance.model.PeriodStats
import java.time.LocalDate
import java.time.YearMonth

/**
 * 近 7 天滚动统计的 unitKey（不属五档，单独一个键；界面按它取 [PeriodStats] 时不会与 WEEK 撞车）。
 */
internal const val LAST_DAYS_UNIT_KEY: String = "last7"

/** 五档周期统计（与 [FinanceStatsService] 的月度口径同源，新增今日/本周/本年/全部）。 */
internal class FinancePeriodService(private val dao: FinanceDao) {

    /**
     * 某一档的完整统计。
     *
     * @param today 宿主本地日期（默认取系统时区今天）；单测注入固定日期，避免跨零点抖动
     */
    fun periodStats(unit: FinancePeriod, today: LocalDate = LocalDate.now()): PeriodStats {
        // all 档的区间起点要问库（最早一笔），否则空库时区间退化成「今天」而不是「无数据」
        val earliest = if (unit == FinancePeriod.ALL) dao.earliestTransactionDate() else null
        val (fromDate, toDate) = FinancePeriodRange.rangeOf(unit, today, earliest)

        // 三值走 SQL SUM：与月度 KPI 同口径（支出含负额退款抵扣）
        val expense = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_EXPENSE)
        val income = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_INCOME)
        val count = dao.countByPeriod(fromDate, toDate)
        val buckets = dao.bucketsByPeriod(unit, fromDate, toDate)

        return PeriodStats(
            unitKey = unit.key,
            unitLabel = unit.label,
            fromDate = fromDate,
            toDate = toDate,
            totalExpense = expense,
            totalIncome = income,
            transactionCount = count,
            buckets = buckets,
        )
    }

    /**
     * 近 7 天滚动统计（含今天往前 6 天，跨月 / 跨年都对）：s04「近 7 天收支」卡的数据源。
     *
     * 为什么不复用五档的 WEEK：WEEK 是「本周一..今天」，周二看只有 2 根柱；原型 s04:274-278
     * 的近 7 天是**滚动 7 天**（08..14 连续 7 个日期）。两者口径不同且都成立，所以并列存在。
     * 口径固定跟「今天」走，不跟月份条走 —— 翻到往年月份时这张卡仍回答「最近 7 天花了多少」。
     *
     * 金额一律 SQL SUM（与五档 / 月度 KPI 同口径），按日分桶也走 SQL（[FinanceDao.dailyBuckets]），
     * 不捞交易列表回内存累加。
     *
     * @param today 宿主本地日期（单测注入固定值，避免跨零点抖动）
     */
    fun lastDaysStats(today: LocalDate = LocalDate.now()): PeriodStats {
        val dates = FinancePeriodRange.lastDaysDates(today)
        val fromDate = dates.first()
        val toDate = dates.last()
        val expense = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_EXPENSE)
        val income = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_INCOME)
        val count = dao.countByPeriod(fromDate, toDate)
        val rows = dao.dailyBuckets(fromDate, toDate)

        return PeriodStats(
            unitKey = LAST_DAYS_UNIT_KEY,
            unitLabel = "近 7 天",
            fromDate = fromDate,
            toDate = toDate,
            totalExpense = expense,
            totalIncome = income,
            transactionCount = count,
            buckets = FinancePeriodRange.fillDays(dates, rows),
        )
    }

    /** 五档一次取齐（「多周期总花费」卡用）。 */
    fun allPeriods(today: LocalDate = LocalDate.now()): List<PeriodStats> =
        FinancePeriod.entries.map { periodStats(it, today) }

    /**
     * 浏览月的整月统计（s07 本月档：逐日柱 + 三值 + 笔数）。
     *
     * 与五档里的 [FinancePeriod.MONTH] 只差区间：五档是「1 日 .. 今天」，这里是「1 日 .. 月末」
     * （[FinancePeriodRange.monthRangeOf]）。本月档的主图要看整个月的逐日柱，三值又要与月度 KPI
     * 对得上，所以两端都取整月；未来月退化为该月首日，得到全 0 桶。
     *
     * 三值仍走 SQL SUM（与 [periodStats] 同一口径，退款负额抵扣支出），分桶按日聚合后铺成
     * 「1 .. 当月天数」的定长序列，标签是日号（见 [FinancePeriodRange.fillMonthDays]）。
     *
     * @param today 宿主本地日期（默认取系统时区今天）；只在判定「未来月」时用到，单测注入固定值
     */
    fun monthStats(yearMonth: String, today: LocalDate = LocalDate.now()): PeriodStats {
        val (fromDate, toDate) = FinancePeriodRange.monthRangeOf(yearMonth, today)
        val dates = FinancePeriodRange.monthDates(fromDate)
        val expense = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_EXPENSE)
        val income = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_INCOME)
        val count = dao.countByPeriod(fromDate, toDate)
        val rows = dao.dailyBuckets(fromDate, toDate)

        return PeriodStats(
            unitKey = FinancePeriod.MONTH.key,
            unitLabel = monthLabelOf(yearMonth),
            fromDate = fromDate,
            toDate = toDate,
            totalExpense = expense,
            totalIncome = income,
            transactionCount = count,
            buckets = FinancePeriodRange.fillMonthDays(dates, rows),
        )
    }

    /**
     * 上月同期统计（s07 本月档主图的对比参考线）。
     *
     * 区间 = 上月 1 日 .. 上月 min(上月天数, 同期长度)，同期长度见 [FinancePreviousPeriod.elapsedDays]；
     * 三值走与 [monthStats] 完全相同的 SQL（同一套含两端区间 + 退款负额抵扣），不另写一份实现。
     *
     * 桶序列铺成**浏览月的天数**、标签写日号 1..N：与 [monthStats] 的逐日桶同构，前端叠加时
     * 不必再写对齐逻辑；上月没有的日号（本月 31 日而上月 30 天）给 0 桶。
     *
     * 浏览未来月 / 脏月份没有可比区间：给全 0 桶的空区间结果，不猜一个区间去查库。
     *
     * @param today 宿主本地日期（默认系统今天）；单测注入固定值覆盖 31/30/2 月与跨年
     */
    fun previousMonthStats(yearMonth: String, today: LocalDate = LocalDate.now()): PeriodStats {
        val days = FinancePreviousPeriod.bucketDays(yearMonth)
        val range = FinancePreviousPeriod.rangeOf(yearMonth, today)
            ?: return PeriodStats(
                unitKey = PREV_MONTH_UNIT_KEY,
                unitLabel = PREV_MONTH_LABEL,
                fromDate = "",
                toDate = "",
                buckets = FinancePreviousPeriod.fill(days, emptyMap()),
            )
        val (fromDate, toDate) = range
        val expense = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_EXPENSE)
        val income = dao.sumByPeriod(fromDate, toDate, FinanceManager.TYPE_INCOME)
        val count = dao.countByPeriod(fromDate, toDate)

        return PeriodStats(
            unitKey = PREV_MONTH_UNIT_KEY,
            unitLabel = PREV_MONTH_LABEL,
            fromDate = fromDate,
            toDate = toDate,
            totalExpense = expense,
            totalIncome = income,
            transactionCount = count,
            buckets = FinancePreviousPeriod.fill(days, FinancePreviousPeriod.byDay(dao.dailyBuckets(fromDate, toDate))),
        )
    }

    /** 浏览月标题 "yyyy 年 M 月"（本月档 KPI 的档名）；解析失败原样返回，不猜年月。 */
    private fun monthLabelOf(yearMonth: String): String {
        val parsed = runCatching { YearMonth.parse(yearMonth) }.getOrNull() ?: return yearMonth
        return parsed.year.toString() + " 年 " + parsed.monthValue + " 月"
    }
}
