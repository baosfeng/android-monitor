package com.bsfeng.monitor.finance

// 来源：订单合并（多笔归一单）；职责：列表折叠、净额计算、组键生成。纯 Kotlin，无 Android 依赖，可单测。

import com.bsfeng.monitor.finance.model.Transaction
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

/**
 * 列表里的一行：单独一笔，或同一订单的多笔折叠成的一组。
 *
 * @param representative 代表行（组内本屏第一笔）：标题 / 日期 / 分类取它
 * @param members 本屏（当前月份）的成员；跨月组这里只含当月那几笔
 * @param totalCount 整组笔数（含其他月份）；单笔为 1
 */
data class ListEntry(
    val representative: Transaction,
    val members: List<Transaction>,
    val totalCount: Int,
) {
    /** 是否显示成「合并行」（徽标「共 N 笔」） */
    val isGroup: Boolean get() = totalCount > 1

    /** 本屏净额：支出记负、收入记正、退款（负数支出）自然抵回 */
    val netAmount: Double get() = members.sumOf { it.signedAmount }

    /** 净额文本 + 方向（-1 支出色 / 0 中性 / 1 收入色） */
    val net: NetAmount get() = TransactionGrouping.netAmountOf(netAmount)
}

/** 净额展示：文本（带符号与千分位）+ 方向。 */
data class NetAmount(val text: String, val direction: Int)

object TransactionGrouping {

    /**
     * 新组键。
     *
     * **不使用成员 id**：任一笔被删都不影响组的身份，也不需要级联改键。
     * seed 与 random 可注入，便于单测断言「连续两次不重复」。
     */
    fun newGroupKey(
        seed: Long = System.currentTimeMillis(),
        random: Int = ThreadLocalRandom.current().nextInt(GROUP_KEY_RANDOM_BOUND),
    ): String = "g" + seed.toString(36) + "-" + random.toString(36).padStart(4, '0')

    /**
     * 折叠：输入按 `date_time DESC` 排好，按 `group_key` 合并，**保留组内第一笔为代表**，
     * 其余成员不单独成行。
     *
     * @param totalCounts 组键 → 整组笔数（含其他月份）；缺省时按本屏成员数算。
     *                    跨月组靠它把「共 N 笔」显示对，而不是只数当月那几笔。
     */
    fun fold(
        transactions: List<Transaction>,
        totalCounts: Map<String, Int> = emptyMap(),
    ): List<ListEntry> {
        if (transactions.isEmpty()) return emptyList()
        val byKey = transactions.filter { it.groupKey.isNotEmpty() }.groupBy { it.groupKey }
        val entries = ArrayList<ListEntry>(transactions.size)
        val seen = HashSet<String>(byKey.size)
        for (tx in transactions) {
            val key = tx.groupKey
            if (key.isEmpty()) {
                entries += ListEntry(tx, listOf(tx), 1)
                continue
            }
            if (!seen.add(key)) continue
            val members = byKey[key].orEmpty()
            val total = maxOf(totalCounts[key] ?: members.size, members.size)
            // 代表行取组内**最早**一笔（订单起点），不是列表里的第一条：
            // 输入是 date_time DESC，第一条是最新的那笔 —— 退款一定晚于原单，
            // 拿最新那条当代表会让列表把「退款」显示成主行，看起来像订单变成了退款。
            val leader = members.minByOrNull { it.dateTime } ?: tx
            entries += ListEntry(leader, members, total)
        }
        // 代表行的日期决定它落在哪个日期分组：按代表行重新倒序，组不会因为「最早一笔」
        // 在输入里靠后而错位到同一天的其他行下面。
        return entries.sortedByDescending { it.representative.dateTime }
    }

    /** 本屏涉及的组键（去重）；用于一次查询补齐「共 N 笔」。 */
    fun groupKeysOf(transactions: List<Transaction>): List<String> =
        transactions.asSequence().map { it.groupKey }.filter { it.isNotEmpty() }.distinct().toList()

    /**
     * 净额文本：四舍五入到分再定符号。
     *
     * 直接比较浮点原值会把 0.1 + 0.2 - 0.3 算成 -1e-16 而显示成支出；
     * 先按分取整，再判 `< 0 / > 0 / == 0`。
     */
    fun netAmountOf(net: Double): NetAmount {
        val cents = Math.round(net * 100.0)
        val text = String.format(Locale.CHINA, "%,.2f", kotlin.math.abs(cents) / 100.0)
        return when {
            cents < 0 -> NetAmount("-¥$text", -1)
            cents > 0 -> NetAmount("+¥$text", 1)
            else -> NetAmount("¥0.00", 0)
        }
    }

    /** 组键随机段上限（2^20）：同一毫秒内连续创建两个组也几乎不可能撞键。 */
    private const val GROUP_KEY_RANDOM_BOUND = 1 shl 20
}
