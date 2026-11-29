package com.bsfeng.monitor.finance

// 来源：原 finance/FinanceDao.kt 的 Transaction 分区；职责：交易记录的增删改查、月度聚合与去重判断。

import android.content.ContentValues
import androidx.core.database.sqlite.transaction
import android.database.sqlite.SQLiteDatabase
import com.bsfeng.monitor.finance.model.Transaction

/** 合并候选上限：近 180 天、最多 300 笔 —— 再多用户也翻不动，且一次加载全部行会拖慢抽屉。 */
internal const val MERGE_CANDIDATE_LIMIT = 300

/**
 * 交易记录数据访问（由 [FinanceDao] 持有并转发）。
 *
 * 金额一律按数据库原值读出，聚合在 SQL 里用 `COALESCE(SUM(...), 0)` 完成——
 * 拆分时保持原有查询文本与参数顺序不变，避免浮点累加顺序变化。
 */
internal class FinanceTransactionDao(private val dbHelper: FinanceDatabaseHelper) {

    /** 分类树来源：趋势类查询要返回「按一级归并后」的形状，需要父子映射（只读，无状态）。 */
    private val categoryDao = FinanceCategoryDao(dbHelper)

    /** 插入一条交易记录 */
    fun insertTransaction(tx: Transaction): Long {
        val db = dbHelper.writableDatabase
        return db.insertOrThrow(TransactionEntity.TABLE_NAME, null, TransactionEntity.toContentValues(tx))
    }

    /** 批量插入交易记录（事务） */
    fun insertTransactions(txs: List<Transaction>): Int {
        if (txs.isEmpty()) return 0
        val db = dbHelper.writableDatabase
        var count = 0
        db.transaction {
            for (tx in txs) {
                val id = insertWithOnConflict(
                    TransactionEntity.TABLE_NAME, null,
                    TransactionEntity.toContentValues(tx),
                    SQLiteDatabase.CONFLICT_IGNORE
                )
                if (id > 0) count++
            }
        }
        return count
    }

    /** 更新交易记录 */
    fun updateTransaction(tx: Transaction): Int {
        val db = dbHelper.writableDatabase
        val cv = TransactionEntity.toContentValues(tx)
        return db.update(TransactionEntity.TABLE_NAME, cv, "${TransactionEntity.COL_ID} = ?", arrayOf(tx.id.toString()))
    }

    /** 删除交易记录 */
    fun deleteTransaction(id: Long): Int {
        val db = dbHelper.writableDatabase
        return db.delete(TransactionEntity.TABLE_NAME, "${TransactionEntity.COL_ID} = ?", arrayOf(id.toString()))
    }

    /** 按 ID 查询 */
    fun getTransactionById(id: Long): Transaction? {
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_ID} = ?", arrayOf(id.toString()),
            null, null, null
        )
        return cursor.use { c ->
            if (c.moveToFirst()) TransactionEntity.fromCursor(c) else null
        }
    }

    /** 按月份查询（按日期降序） */
    fun getTransactionsByMonth(yearMonth: String): List<Transaction> {
        val db = dbHelper.readableDatabase
        val startDate = "$yearMonth-01"
        val endDate = FinanceDateRange.nextMonthStart(yearMonth)
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} < ?",
            arrayOf(startDate, endDate),
            null, null,
            "${TransactionEntity.COL_DATE} DESC, ${TransactionEntity.COL_DATE_TIME} DESC"
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /** 按日期范围查询 */
    fun getTransactionsByDateRange(startDate: String, endDate: String): List<Transaction> {
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ?",
            arrayOf(startDate, endDate),
            null, null,
            "${TransactionEntity.COL_DATE} DESC, ${TransactionEntity.COL_DATE_TIME} DESC"
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /** 获取最近的交易记录 */
    fun getRecentTransactions(limit: Int = 50): List<Transaction> {
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            null, null, null, null,
            "${TransactionEntity.COL_DATE} DESC, ${TransactionEntity.COL_DATE_TIME} DESC",
            limit.toString()
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /**
     * 自动记账记录里按「来源 + 金额」找候选（交易详情页补全用）。
     *
     * 详情页发生在记账之后，无法用 sourceId 精确定位（结果页往往没有订单号/时间），
     * 因此先按来源（`auto_alipay` / `auto_wechat`）+ 金额捞一小批，再由纯逻辑按时间挑最近的一笔。
     */
    fun findAutoTransactionsByAmount(source: String, amount: Double, limit: Int = 20): List<Transaction> {
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_SOURCE} = ? AND ABS(${TransactionEntity.COL_AMOUNT} - ?) < 0.005",
            arrayOf(source, amount.toString()),
            null, null,
            "${TransactionEntity.COL_DATE_TIME} DESC",
            limit.toString()
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /**
     * 自动记账记录里「说明」非空的全部行（旧版拼接残留清理用，见 [LegacyRemarkCleaner]）。
     *
     * `LIKE 'auto_%'` 覆盖 auto_alipay / auto_wechat；手动记账（manual）与熊猫导入不参与。
     */
    fun getAutoTransactionsWithRemark(): List<Transaction> {
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_SOURCE} LIKE 'auto\\_%' ESCAPE '\\' AND ${TransactionEntity.COL_REMARK} != ''",
            null, null, null, null
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /** 只清说明列（旧拼接迁移用）：不动类型 / 分类 / 金额 / 余额。 */
    fun clearTransactionRemark(id: Long): Int {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply { put(TransactionEntity.COL_REMARK, "") }
        return db.update(
            TransactionEntity.TABLE_NAME, values,
            "${TransactionEntity.COL_ID} = ?", arrayOf(id.toString())
        )
    }

    /**
     * 同一商户最近一笔交易（自动记账「上次选过的类型 / 分类」默认值用）。
     *
     * 精确匹配商户名：自动记账落库的商户来自同一页面，跨次稳定；手工录入的商户名与页面
     * 不一致时自然不命中 —— 宁可回落到解析器默认分类，也不能把别家店的分类套过来。
     */
    fun findLastByMerchant(merchant: String): Transaction? {
        if (merchant.isBlank()) return null
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_MERCHANT} = ?",
            arrayOf(merchant),
            null, null,
            "${TransactionEntity.COL_DATE_TIME} DESC, ${TransactionEntity.COL_ID} DESC",
            "1"
        )
        return TransactionEntity.listFromCursor(cursor).firstOrNull()
    }

    /** 搜索交易（按说明或分类名模糊匹配） */
    fun searchTransactions(query: String, limit: Int = 50): List<Transaction> {
        val db = dbHelper.readableDatabase
        val pattern = "%$query%"
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_REMARK} LIKE ? OR ${TransactionEntity.COL_CATEGORY_NAME} LIKE ?",
            arrayOf(pattern, pattern),
            null, null,
            "${TransactionEntity.COL_DATE} DESC",
            limit.toString()
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /**
     * 按日期区间（含两端）汇总某类交易的金额。
     *
     * 为什么要走 SQL 而不是把交易捞出来在内存里 sum：调用方原来用「最近 500 笔」再按日期过滤，
     * 30 天内超过 500 笔时被截掉的恰好是最旧那批 —— 月度金额会**静默偏低**，界面上看不出异常。
     *
     * @param fromDate 起始日（含），`yyyy-MM-dd`；字符串比较即时间序
     * @param toDate 截止日（含），`yyyy-MM-dd`
     * @param type [FinanceManager.TYPE_EXPENSE] / [FinanceManager.TYPE_INCOME]
     */
    fun sumByDateRange(fromDate: String, toDate: String, type: Int): Double {
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT COALESCE(SUM(${TransactionEntity.COL_AMOUNT}), 0) FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ? " +
                "AND ${TransactionEntity.COL_TYPE} = ?",
            arrayOf(fromDate, toDate, type.toString())
        )
        return cursor.use { c -> if (c.moveToFirst()) c.getDouble(0) else 0.0 }
    }

    /** 获取某月的总支出 */
    fun getMonthlyExpenseTotal(yearMonth: String): Double {
        val db = dbHelper.readableDatabase
        val startDate = "$yearMonth-01"
        val endDate = FinanceDateRange.nextMonthStart(yearMonth)
        val cursor = db.rawQuery(
            "SELECT COALESCE(SUM(${TransactionEntity.COL_AMOUNT}), 0) FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} < ? " +
                "AND ${TransactionEntity.COL_TYPE} = 0",
            arrayOf(startDate, endDate)
        )
        return cursor.use { c -> if (c.moveToFirst()) c.getDouble(0) else 0.0 }
    }

    /** 获取某月的总收入 */
    fun getMonthlyIncomeTotal(yearMonth: String): Double {
        val db = dbHelper.readableDatabase
        val startDate = "$yearMonth-01"
        val endDate = FinanceDateRange.nextMonthStart(yearMonth)
        val cursor = db.rawQuery(
            "SELECT COALESCE(SUM(${TransactionEntity.COL_AMOUNT}), 0) FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} < ? " +
                "AND ${TransactionEntity.COL_TYPE} = 1",
            arrayOf(startDate, endDate)
        )
        return cursor.use { c -> if (c.moveToFirst()) c.getDouble(0) else 0.0 }
    }

    /** 获取某月的分类支出统计 */
    fun getMonthlyCategoryBreakdown(yearMonth: String, type: Int = 0): Map<String, Double> {
        val db = dbHelper.readableDatabase
        val startDate = "$yearMonth-01"
        val endDate = FinanceDateRange.nextMonthStart(yearMonth)
        val cursor = db.rawQuery(
            "SELECT ${TransactionEntity.COL_CATEGORY_NAME}, COALESCE(SUM(${TransactionEntity.COL_AMOUNT}), 0) " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} < ? " +
                "AND ${TransactionEntity.COL_TYPE} = ? " +
                "GROUP BY ${TransactionEntity.COL_CATEGORY_NAME} " +
                "ORDER BY SUM(${TransactionEntity.COL_AMOUNT}) DESC",
            arrayOf(startDate, endDate, type.toString())
        )
        val map = mutableMapOf<String, Double>()
        cursor.use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getDouble(1)
            }
        }
        return map
    }

    /**
     * 区间内（含两端）按分类名汇总的支出 / 收入分布。
     *
     * 与 [getMonthlyCategoryBreakdown] 同一条 SQL 口径（GROUP BY 分类名 + SUM 降序），只把
     * 「整月」换成「任意区间」：s07 的「年度 Top 分类」要按年累计，月度接口给不了。
     * 二级归一级由调用方（[FinanceStatsService.yearTopCategories] 走 [CategoryTree]）负责，
     * 这里保持「数据库里存什么就返回什么」，不在 SQL 里猜父子关系。
     *
     * @param fromDate 起始日（含），yyyy-MM-dd；字符串比较即时间序
     * @param toDate 截止日（含），yyyy-MM-dd
     * @param type [FinanceManager.TYPE_EXPENSE] / [FinanceManager.TYPE_INCOME]
     */
    fun getCategoryBreakdownByDateRange(
        fromDate: String,
        toDate: String,
        type: Int = 0,
    ): Map<String, Double> {
        if (fromDate > toDate) return emptyMap()
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT ${TransactionEntity.COL_CATEGORY_NAME}, COALESCE(SUM(${TransactionEntity.COL_AMOUNT}), 0) " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ? " +
                "AND ${TransactionEntity.COL_TYPE} = ? " +
                "GROUP BY ${TransactionEntity.COL_CATEGORY_NAME} " +
                "ORDER BY SUM(${TransactionEntity.COL_AMOUNT}) DESC",
            arrayOf(fromDate, toDate, type.toString())
        )
        val map = mutableMapOf<String, Double>()
        cursor.use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getDouble(1)
            }
        }
        return map
    }

    // ========== 区间明细 / 分类趋势（s07 第四轮） ==========

    /**
     * 区间内（含两端）的交易明细，按日期 / 交易时间倒序，最多 [limit] 条。
     *
     * 点柱展开当日明细用它：条数上限 [FinanceCategoryTrend.MAX_RANGE_TRANSACTIONS]（200），
     * 调用方传 0 / 负数按 1 处理，传 999 也只会取 200 —— 明细块不是列表页，不该把整年账捞进内存。
     * 区间反了（fromDate > toDate）返回空列表，不返回「整个库」。
     *
     * @param fromDate 起始日（含），yyyy-MM-dd
     * @param toDate 截止日（含），yyyy-MM-dd
     */
    fun transactionsBetween(fromDate: String, toDate: String, limit: Int = 50): List<Transaction> {
        if (fromDate > toDate) return emptyList()
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ?",
            arrayOf(fromDate, toDate),
            null, null,
            "${TransactionEntity.COL_DATE} DESC, ${TransactionEntity.COL_DATE_TIME} DESC",
            FinanceCategoryTrend.clampLimit(limit).toString()
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /**
     * 区间内（含两端）逐月的一级分类金额：键 = 请求的分类，值 = 逐月金额（长度见下）。
     *
     * 口径三条（与月度 KPI / 环形图同源）：
     * 1. 金额一律 SQL `SUM(type = 0)` —— 退款是「支出 + 负额」，在这里抵扣而不是虚增；
     * 2. 分类按一级归并（[CategoryTree.aggregateByTopLevel] 同一套父子映射），传二级名也会落到父级；
     * 3. 值的长度 = [fromDate] 所在月 .. [toDate] 所在月（含两端），没数据的月记 0.0。
     *    这样 Top5 分类折线的 x 轴与「本年 12 个月」可直接对齐；要 12 个月就传 1/1..12/31。
     *
     * 首末月只统计落在区间内的部分（不扩到整月）；请求的分类在区间内没有交易时给全 0 列表，
     * 键始终存在 —— 调用方不必再判空；[categories] 为空返回空 map。
     */
    fun categoryTotalsByMonth(
        fromDate: String,
        toDate: String,
        categories: List<String>,
    ): Map<String, List<Double>> {
        if (categories.isEmpty()) return emptyMap()
        val months = FinanceCategoryTrend.monthsOf(fromDate, toDate)
        val sums = if (months.isEmpty()) emptyMap() else monthCategorySums(fromDate, toDate)
        return FinanceCategoryTrend.monthlyTotals(months, categories, categoryTree(), sums)
    }

    /**
     * 全库逐年的**一级分类**金额：键 = 请求的分类，值 = (年份, 金额) 升序（缺年补 0.0）。
     *
     * 「全部」档 Top5 分类的逐年折线用它；年份轴取库内 type=0 数据出现过的年份（升序），
     * 因此某个分类早年没花钱也会有 0 点。空库时每个分类得到空列表。
     */
    fun categoryTotalsByYear(categories: List<String>): Map<String, List<Pair<Int, Double>>> {
        if (categories.isEmpty()) return emptyMap()
        return FinanceCategoryTrend.yearlyTotals(categories, categoryTree(), yearCategorySums())
    }

    /** 区间内 type=0 的「月 + 库内原始分类名 → SUM」（二级名未归并，退款负额已抵扣）。 */
    private fun monthCategorySums(fromDate: String, toDate: String): Map<String, Map<String, Double>> {
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT substr(${TransactionEntity.COL_DATE}, 1, 7) AS ym, " +
                "${TransactionEntity.COL_CATEGORY_NAME}, COALESCE(SUM(${TransactionEntity.COL_AMOUNT}), 0) " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_DATE} >= ? AND ${TransactionEntity.COL_DATE} <= ? " +
                "AND ${TransactionEntity.COL_TYPE} = 0 " +
                "GROUP BY substr(${TransactionEntity.COL_DATE}, 1, 7), ${TransactionEntity.COL_CATEGORY_NAME}",
            arrayOf(fromDate, toDate)
        )
        return cursor.use { c ->
            val rows = mutableMapOf<String, MutableMap<String, Double>>()
            while (c.moveToNext()) {
                rows.getOrPut(c.getString(0)) { mutableMapOf() }[c.getString(1)] = c.getDouble(2)
            }
            rows
        }
    }

    /** 全库 type=0 的「年 + 库内原始分类名 → SUM」。 */
    private fun yearCategorySums(): Map<Int, Map<String, Double>> {
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT substr(${TransactionEntity.COL_DATE}, 1, 4) AS y, " +
                "${TransactionEntity.COL_CATEGORY_NAME}, COALESCE(SUM(${TransactionEntity.COL_AMOUNT}), 0) " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_TYPE} = 0 " +
                "GROUP BY substr(${TransactionEntity.COL_DATE}, 1, 4), ${TransactionEntity.COL_CATEGORY_NAME}",
            null
        )
        return cursor.use { c ->
            val rows = mutableMapOf<Int, MutableMap<String, Double>>()
            while (c.moveToNext()) {
                val year = c.getString(0).toIntOrNull() ?: continue
                rows.getOrPut(year) { mutableMapOf() }[c.getString(1)] = c.getDouble(2)
            }
            rows
        }
    }

    private fun categoryTree(): CategoryTree = CategoryTree(categoryDao.getAllCategories())

    /** 获取所有数据的月份列表（去重降序） */
    fun getAvailableMonths(): List<String> {
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT DISTINCT substr(${TransactionEntity.COL_DATE}, 1, 7) AS ym " +
                "FROM ${TransactionEntity.TABLE_NAME} ORDER BY ym DESC",
            null
        )
        val months = mutableListOf<String>()
        cursor.use { c ->
            while (c.moveToNext()) {
                months.add(c.getString(0))
            }
        }
        return months
    }

    /** 检查某笔交易是否已导入（按 source + sourceId 去重） */
    fun transactionExists(source: String, sourceId: String): Boolean {
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT COUNT(*) FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_SOURCE} = ? AND ${TransactionEntity.COL_SOURCE_ID} = ?",
            arrayOf(source, sourceId)
        )
        return cursor.use { c -> c.moveToFirst() && c.getInt(0) > 0 }
    }

    /**
     * 按「来源 + 身份键」精确查一条（账单导入去重用）。
     *
     * 与 [transactionExists] 的区别：这条要拿整行去做「只补空」的更新，所以返回 Transaction 而非布尔。
     */
    fun findBySourceId(source: String, sourceId: String): Transaction? {
        if (source.isBlank() || sourceId.isBlank()) return null
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_SOURCE} = ? AND ${TransactionEntity.COL_SOURCE_ID} = ?",
            arrayOf(source, sourceId),
            null, null,
            "${TransactionEntity.COL_ID} ASC",
            "1"
        )
        return TransactionEntity.listFromCursor(cursor).firstOrNull()
    }

    /**
     * 按订单号查一条（**跨源**去重用）。
     *
     * 自动记账写 `auto_alipay`、导入写 `alipay_import`，同一笔会有两个来源；
     * 不限 source 地按订单号找，命中就说明「这笔已经在账本里了」。
     */
    fun findByOrderId(orderId: String): Transaction? {
        val id = orderId.trim()
        if (id.isEmpty()) return null
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_ORDER_ID} = ?",
            arrayOf(id),
            null, null,
            "${TransactionEntity.COL_ID} ASC",
            "1"
        )
        return TransactionEntity.listFromCursor(cursor).firstOrNull()
    }


    // ========== 订单组（同一订单的多笔折叠成一行） ==========

    /**
     * 把若干笔交易写进同一订单组：**只改 group_key**，不动金额 / 账户 / 日期 / 类型。
     *
     * 合并因此不需要余额副作用，也不会让统计口径变化 —— 每笔仍按自己的类型计入当月。
     */
    fun updateGroupKey(ids: List<Long>, groupKey: String): Int {
        if (ids.isEmpty()) return 0
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply { put(TransactionEntity.COL_GROUP_KEY, groupKey) }
        val placeholders = ids.joinToString(",") { "?" }
        return db.update(
            TransactionEntity.TABLE_NAME, cv,
            "${TransactionEntity.COL_ID} IN ($placeholders)",
            ids.map { it.toString() }.toTypedArray()
        )
    }

    /** 组内全部成员，按交易时间**升序**（先发生的在前，编辑页按发生顺序展示）。 */
    fun findByGroupKey(groupKey: String): List<Transaction> {
        if (groupKey.isEmpty()) return emptyList()
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_GROUP_KEY} = ?", arrayOf(groupKey),
            null, null,
            "${TransactionEntity.COL_DATE_TIME} ASC, ${TransactionEntity.COL_ID} ASC"
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /**
     * 组键 → 成员数。列表要显示「共 N 笔」（含其他月份），逐组查库会把一屏 8 组变成 8 次 IO，
     * 这里一次 GROUP BY 取完。
     */
    fun countByGroupKeys(keys: List<String>): Map<String, Int> {
        if (keys.isEmpty()) return emptyMap()
        val db = dbHelper.readableDatabase
        val placeholders = keys.joinToString(",") { "?" }
        val cursor = db.rawQuery(
            "SELECT ${TransactionEntity.COL_GROUP_KEY}, COUNT(*) FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_GROUP_KEY} IN ($placeholders) " +
                "GROUP BY ${TransactionEntity.COL_GROUP_KEY}",
            keys.toTypedArray()
        )
        return cursor.use { c ->
            val counts = mutableMapOf<String, Int>()
            while (c.moveToNext()) counts[c.getString(0)] = c.getInt(1)
            counts
        }
    }

    /**
     * 合并候选：某日期（含）之后的交易，按时间倒序。
     *
     * 候选不排除任何类型 —— 支出 + 退款本来就要能合到一组；排除自身与已选由 UI 侧做。
     */
    fun getTransactionsSince(sinceDate: String, limit: Int = MERGE_CANDIDATE_LIMIT): List<Transaction> {
        val db = dbHelper.readableDatabase
        val cursor = db.query(
            TransactionEntity.TABLE_NAME, null,
            "${TransactionEntity.COL_DATE} >= ?", arrayOf(sinceDate),
            null, null,
            "${TransactionEntity.COL_DATE} DESC, ${TransactionEntity.COL_DATE_TIME} DESC",
            limit.toString()
        )
        return TransactionEntity.listFromCursor(cursor)
    }

    /** 把交易里旧的分类名批量改到新分类（迁移用；不动金额/余额/时间） */
    fun updateTransactionCategory(oldName: String, newName: String): Int {
        if (oldName == newName) return 0
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply { put(TransactionEntity.COL_CATEGORY_NAME, newName) }
        return db.update(
            TransactionEntity.TABLE_NAME, values,
            "${TransactionEntity.COL_CATEGORY_NAME} = ?", arrayOf(oldName)
        )
    }

    /** 交易里出现过的分类名 + 类型（迁移映射用；跳过空分类） */
    fun getDistinctTransactionCategoryTypes(): List<Pair<String, Int>> {
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT DISTINCT ${TransactionEntity.COL_CATEGORY_NAME}, ${TransactionEntity.COL_TYPE} " +
                "FROM ${TransactionEntity.TABLE_NAME} " +
                "WHERE ${TransactionEntity.COL_CATEGORY_NAME} != ''",
            null
        )
        val rows = mutableListOf<Pair<String, Int>>()
        cursor.use { c ->
            while (c.moveToNext()) rows += c.getString(0) to c.getInt(1)
        }
        return rows
    }
}
