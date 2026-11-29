package com.bsfeng.monitor.finance

// 来源：原 finance/FinanceManager.kt 的统计查询；职责：月度汇总（FinanceStats）与一级分类占比聚合。

import com.bsfeng.monitor.finance.model.FinanceStats

/** 月度统计查询（拆分自 [FinanceManager]，查询顺序与原实现一致） */
internal class FinanceStatsService(private val dao: FinanceDao) {

    /**
     * 月度统计：总额 + 笔数 + 预算进度 + Top 分类。
     *
     * 预算进度按一级汇总（二级归到父级），与统计页/预算口径一致。
     */
    fun monthlyStats(yearMonth: String): FinanceStats {
        val totalExpense = dao.getMonthlyExpenseTotal(yearMonth)
        val totalIncome = dao.getMonthlyIncomeTotal(yearMonth)
        val transactions = dao.getTransactionsByMonth(yearMonth)
        val budgets = dao.getBudgetsByMonth(yearMonth)

        // 找 Top 分类：按一级汇总（二级归到父级），与统计页/预算口径一致
        val breakdown = CategoryTree(dao.getAllCategories())
            .aggregateByTopLevel(dao.getMonthlyCategoryBreakdown(yearMonth, 0))
        val topCategory = if (breakdown.isEmpty()) "" else breakdown.entries.first().key

        // 预算进度
        val overallBudget = budgets.find { it.isOverall }
        val budgetProgress = if (overallBudget != null && overallBudget.budgetAmount > 0) {
            (totalExpense / overallBudget.budgetAmount).toFloat().coerceIn(0f, 1f)
        } else 0f

        return FinanceStats(
            totalIncome = totalIncome,
            totalExpense = totalExpense,
            transactionCount = transactions.size,
            budgetProgress = budgetProgress,
            topCategory = topCategory
        )
    }

    /**
     * 区间内的一级分类金额（降序**全量**）：s07 各档环形图 / Top 分类的唯一数据源。
     *
     * 聚合路径：区间 SQL（[FinanceDao.getCategoryBreakdownByDateRange]）
     * + [CategoryTree.aggregateByTopLevel] 把二级归到一级 —— 与分类环、预算进度同一套归并口径，
     * 同一个分类在三处不会出现两个名字。排序与「滤掉净额 ≤ 0」复用 [topCategoriesOf]，
     * 只把「取前 N 个」交给调用方，所以同一份数据在两处不会排出两种顺序。
     *
     * @param type [FinanceManager.TYPE_EXPENSE] / [FinanceManager.TYPE_INCOME]
     * @return 金额降序的全部一级分类；区间反了（fromDate > toDate）返回空列表
     */
    fun periodBreakdown(
        fromDate: String,
        toDate: String,
        type: Int = FinanceManager.TYPE_EXPENSE,
    ): List<CategoryAmount> {
        if (fromDate > toDate) return emptyList()
        val rows = CategoryTree(dao.getAllCategories())
            .aggregateByTopLevel(dao.getCategoryBreakdownByDateRange(fromDate, toDate, type))
        // 全量交给调用方：先按同一套排序 / 过滤取完，再按需要截断（Top 5 / 环形图前 6 片）
        return topCategoriesOf(rows, Int.MAX_VALUE)
    }

    /** 分类占比（一律归到一级）：环形图/图例只出现一级名 */
    fun categoryBreakdown(yearMonth: String, type: Int = 0): Map<String, Double> =
        // 交易可能存二级名（电商）或一级名（购物）：统一归到一级，环形图/图例只出现一级
        CategoryTree(dao.getAllCategories())
            .aggregateByTopLevel(dao.getMonthlyCategoryBreakdown(yearMonth, type))
}
