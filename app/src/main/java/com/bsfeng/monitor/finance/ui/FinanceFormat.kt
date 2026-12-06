package com.bsfeng.monitor.finance.ui

// 来源：原 finance/ui/FinanceUIKit.kt 的格式化函数；职责：金额/计数/月份标签的文本格式化（五屏共用同一口径）。

import com.bsfeng.monitor.ui.components.chartCompactNumber
import java.util.Locale

/** 千分位金额，[decimals] 位小数（原型 kpi 用 0 位、列表行用 2 位）。 */
internal fun formatMoney(value: Double, decimals: Int = 0): String =
    String.format(Locale.CHINA, "%,.${decimals.coerceIn(0, 6)}f", value)

/** 千分位整数（笔数 / 记录数）。 */
internal fun formatCount(value: Int): String = String.format(Locale.CHINA, "%,d", value)

/**
 * 带 ¥ 前缀的金额。负数把符号放到币种前（`-¥39` 而不是 `¥-39`）：
 * 中文金额习惯先读符号，`¥-` 读起来像「负号属于数字」，结余为负时尤其别扭。
 */
internal fun yen(value: Double, decimals: Int = 0): String {
    // 用绝对值再补符号：直接格式化 -0.0 会得到「¥-0」（负零也是零，不该显示减号）
    val text = formatMoney(kotlin.math.abs(value), decimals)
    return if (value < 0) "-¥" + text else "¥" + text
}

/**
 * 窄空间金额：[yen] 的压缩档 —— ≥1 万写「万」、≥1 亿写「亿」，保留一位小数、整数不带 .0；
 * 不足 1 万与 [yen]（0 位小数）逐字一致。负数同样把符号放到币种前（与 [yen] 同口径）。
 *
 * 只给 Y 轴刻度 / 柱顶直标这类窄空间用：KPI、列表、明细仍走精确的 [yen] ——
 * 压缩会把 12345 读成「1.2 万」，精确读数在这些位置不能丢。
 *
 * 算法与图表刻度同源（[com.bsfeng.monitor.ui.components.chartCompactNumber]），这里只加币种前缀。
 */
internal fun yenCompact(value: Double): String {
    val text = chartCompactNumber(kotlin.math.abs(value))
    return if (value < 0) "-¥" + text else "¥" + text
}

/** 月份标签：2026-10 → 2026 年 10 月（与原型一致，保留空格）。 */
internal fun monthLabelOf(yearMonth: String): String {
    val parts = yearMonth.split("-")
    if (parts.size < 2) return yearMonth
    val month = parts[1].toIntOrNull() ?: return yearMonth
    return parts[0] + " 年 " + month + " 月"
}