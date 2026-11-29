package com.bsfeng.monitor.finance

// 来源：记账「时间单位查询」需求（原型 s04）；职责：五档周期的 SQL 聚合 —— 三值汇总、笔数、分桶序列。
// 金额一律走 SQL COALESCE(SUM(...), 0)，不捞列表回内存累加（月度金额会静默偏低，见 FinanceTransactionDao.sumByDateRange 注释）。

import com.bsfeng.monitor.finance.model.PeriodBucket

/**
 * 周期聚合查询（被 [FinanceTransactionDao] 与 [FinancePeriodService] 共用）。
 *
 * 区间一律「含两端」的 yyyy-MM-dd 文本；分桶键表达式统一来自 [FinancePeriodRange.bucketKeyExpr]，
 * 保证 SQL 分桶与 [FinancePeriodRange.labelsOf] 的标签一一对应。
 */
internal object FinancePeriodAggregator {

    /** 区间内交易笔数（支出口径的笔数 = 支出 + 退款行，与列表条数一致）。 */
    fun countByPeriod(db: android.database.sqlite.SQLiteDatabase, fromDate: String, toDate: String): Int {
        val cursor = db.rawQuery(
            "SELECT COUNT(*) FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ?",
            arrayOf(fromDate, toDate)
        )
        return cursor.use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    /**
     * 分桶序列：按 [FinancePeriodRange.bucketKeyExpr] 聚合成「键 → 桶」，再按标签铺满定长序列。
     *
     * 桶内 count 用 COUNT(*)，expense / income 用条件 SUM（CASE WHEN），一次扫描同时得出三列。
     */
    fun bucketsByPeriod(
        db: android.database.sqlite.SQLiteDatabase,
        period: FinancePeriod,
        fromDate: String,
        toDate: String,
    ): List<PeriodBucket> {
        val keyExpr = FinancePeriodRange.bucketKeyExpr(period)
        val cursor = db.rawQuery(
            "SELECT $keyExpr AS k, " +
                "COUNT(*) AS cnt, " +
                "COALESCE(SUM(CASE WHEN ${TransactionEntity.COL_TYPE} = 0 " +
                    "THEN ${TransactionEntity.COL_AMOUNT} ELSE 0 END), 0) AS exp, " +
                "COALESCE(SUM(CASE WHEN ${TransactionEntity.COL_TYPE} = 1 " +
                    "THEN ${TransactionEntity.COL_AMOUNT} ELSE 0 END), 0) AS inc " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ? " +
                "GROUP BY k",
            arrayOf(fromDate, toDate)
        )
        val rows = mutableMapOf<String, PeriodBucket>()
        cursor.use { c ->
            while (c.moveToNext()) {
                val raw = c.getString(0) ?: continue
                val label = FinancePeriodRange.labelOfKey(period, raw) ?: continue
                rows[label] = PeriodBucket(
                    label = label,
                    expense = c.getDouble(2),
                    income = c.getDouble(3),
                    count = c.getInt(1),
                )
            }
        }
        val labels = FinancePeriodRange.labelsOf(period, fromDate, toDate)
        return FinancePeriodRange.fill(labels, rows)
    }

    /**
     * 区间内（含两端）按**日期**分桶：返回「yyyy-MM-dd → 桶」，桶的 label 也写完整日期。
     *
     * 与 [bucketsByPeriod] 是同一条 SQL 口径（一次扫描同时得 count / 支出 / 收入三列），
     * 只把分桶键换成日期列：滚动区间（s04「近 7 天收支」）没有固定档位，桶边界由调用方
     * 按日期序列给出，再经 [FinancePeriodRange.fillDays] 铺满并改写成 MM-dd 标签。
     */
    fun dailyRows(
        db: android.database.sqlite.SQLiteDatabase,
        fromDate: String,
        toDate: String,
    ): Map<String, PeriodBucket> {
        val cursor = db.rawQuery(
            "SELECT ${TransactionEntity.COL_DATE} AS k, " +
                "COUNT(*) AS cnt, " +
                "COALESCE(SUM(CASE WHEN ${TransactionEntity.COL_TYPE} = 0 " +
                "THEN ${TransactionEntity.COL_AMOUNT} ELSE 0 END), 0) AS exp, " +
                "COALESCE(SUM(CASE WHEN ${TransactionEntity.COL_TYPE} = 1 " +
                "THEN ${TransactionEntity.COL_AMOUNT} ELSE 0 END), 0) AS inc " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ? " +
                "GROUP BY k",
            arrayOf(fromDate, toDate)
        )
        val rows = mutableMapOf<String, PeriodBucket>()
        cursor.use { c ->
            while (c.moveToNext()) {
                val date = c.getString(0) ?: continue
                if (date.isEmpty()) continue
                rows[date] = PeriodBucket(
                    label = date,
                    expense = c.getDouble(2),
                    income = c.getDouble(3),
                    count = c.getInt(1),
                )
            }
        }
        return rows
    }

    /**
     * 单分类逐桶：只统计落在 [categories] 里的交易，按 [granularity] 的键表达式分组。
     *
     * 三列与 [bucketsByPeriod] 同口径（一次扫描同时得 count / 支出 / 收入），只把
     * 「全部分类」收窄成「给定分类名」，并换成按 [TrendGranularity] 分桶 —— 分类逐桶趋势
     * 与主图用同一套金额口径（退款负额抵扣），折线之和才等于该分类的合计。
     *
     * 传进来的是**原始分类名**（含二级名）：二级归一级由调用方用 [CategoryTree] 换成名字集合，
     * SQL 只做等值 IN，不猜父子关系（与 [FinanceTransactionDao.getCategoryBreakdownByDateRange]
     * 同一条分工）。[categories] 为空返回空 map，不返回全库。
     *
     * @return SQL 分组键 → 桶（未铺满；键与 [FinanceTrendGrid] 的格子 key 同源）
     */
    fun categoryTrendRows(
        db: android.database.sqlite.SQLiteDatabase,
        granularity: TrendGranularity,
        fromDate: String,
        toDate: String,
        categories: List<String>,
    ): Map<String, PeriodBucket> {
        if (categories.isEmpty() || fromDate > toDate) return emptyMap()
        val keyExpr = trendKeyExpr(granularity)
        val placeholders = categories.joinToString(",") { "?" }
        val args = arrayOf(fromDate, toDate) + categories.toTypedArray()
        val cursor = db.rawQuery(
            "SELECT $keyExpr AS k, " +
                "COUNT(*) AS cnt, " +
                "COALESCE(SUM(CASE WHEN ${TransactionEntity.COL_TYPE} = 0 " +
                    "THEN ${TransactionEntity.COL_AMOUNT} ELSE 0 END), 0) AS exp, " +
                "COALESCE(SUM(CASE WHEN ${TransactionEntity.COL_TYPE} = 1 " +
                    "THEN ${TransactionEntity.COL_AMOUNT} ELSE 0 END), 0) AS inc " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ? " +
                "AND ${TransactionEntity.COL_CATEGORY_NAME} IN ($placeholders) " +
                "GROUP BY k",
            args
        )
        val rows = mutableMapOf<String, PeriodBucket>()
        cursor.use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0) ?: continue
                if (key.isEmpty()) continue
                rows[key] = PeriodBucket(
                    label = key,
                    expense = c.getDouble(2),
                    income = c.getDouble(3),
                    count = c.getInt(1),
                )
            }
        }
        return rows
    }

    /**
     * 趋势分桶的 SQL 键表达式。**必须与 [FinanceTrendGrid] 的格子 key 同源**：
     * hour = date_time 的小时两位、day = 完整日期、month = yyyy-MM、year = yyyy。
     */
    fun trendKeyExpr(granularity: TrendGranularity): String = when (granularity) {
        TrendGranularity.HOUR -> "SUBSTR(${TransactionEntity.COL_DATE_TIME}, 12, 2)"
        TrendGranularity.DAY -> TransactionEntity.COL_DATE
        TrendGranularity.MONTH -> "SUBSTR(${TransactionEntity.COL_DATE}, 1, 7)"
        TrendGranularity.YEAR -> "SUBSTR(${TransactionEntity.COL_DATE}, 1, 4)"
    }

    /** 库内最早一笔的交易日期（all 档区间起点）；空库返回 null。 */
    fun earliestDate(db: android.database.sqlite.SQLiteDatabase): String? {
        val cursor = db.rawQuery(
            "SELECT MIN(${TransactionEntity.COL_DATE}) FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} != ''",
            null
        )
        return cursor.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }
}
