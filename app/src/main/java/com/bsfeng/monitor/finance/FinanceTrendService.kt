package com.bsfeng.monitor.finance

// 来源：s07 分类下钻；职责：把「一级分类 + 区间 + 粒度」组装成铺满的逐桶趋势。
// 纯组装：网格与标签来自 [FinanceTrendGrid]，SQL 来自 [FinancePeriodAggregator]，本层不做金额计算。

import com.bsfeng.monitor.finance.model.PeriodBucket

/**
 * 分类逐桶趋势（s07 点分类看该分类自己的柱 / 折线）。
 *
 * 二级归一级在**这一层**完成：先把请求名换算成「一级名 + 它的全部二级名」，再交给 SQL 做等值
 * IN —— 与环形图 / 预算的归并口径同源（[CategoryTree]），SQL 侧不猜父子关系。
 */
internal class FinanceTrendService(private val dao: FinanceDao) {

    /**
     * 某分类在区间内（含两端）的逐桶金额 / 笔数。
     *
     * 金额口径与主图一致（[FinancePeriodAggregator.categoryTrendRows]：退款负额抵扣、收入单独一列），
     * 桶序列按粒度铺满（缺桶记 0），所以图表 x 轴不会因为「这几天没花钱」而塌陷。
     *
     * @param category 分类名（一级或二级都行：二级会归到其一级，返回该一级的整体趋势）
     * @return 定长桶序列；分类名为空 / 区间反了 / 日期解析失败时返回空列表（不猜区间）
     */
    fun categoryTrend(
        category: String,
        fromDate: String,
        toDate: String,
        granularity: TrendGranularity,
    ): List<PeriodBucket> {
        if (category.isBlank() || fromDate > toDate) return emptyList()
        val names = categoryNamesOf(category)
        if (names.isEmpty()) return emptyList()
        val rows = dao.categoryTrendRows(granularity, fromDate, toDate, names)
        return FinanceTrendGrid.fill(FinanceTrendGrid.of(granularity, fromDate, toDate), rows)
    }

    /**
     * 参与匹配的原始分类名：一级名 + 它的全部二级名（去重、去空）。
     *
     * 传二级名时先归到一级（[CategoryTree.topLevelNameOf] 同一套映射），再取该一级的全部子名 ——
     * 用户点「餐饮」看到的是「餐饮 + 外卖 + 下馆子」的合计，与他点「外卖」看到的却不是同一份，
     * 那就是两套口径。分类表里没有的名字（历史脏数据 / 导入分类）原样返回，不并到「其他」丢信息。
     */
    private fun categoryNamesOf(category: String): List<String> {
        val tree = CategoryTree(dao.getAllCategories())
        val top = tree.topLevelNameOf(category.trim())
        val children = tree.childrenOf(top).map { it.name }
        return (listOf(top) + children).filter { it.isNotBlank() }.distinct()
    }
}
