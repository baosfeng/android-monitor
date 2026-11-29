package com.bsfeng.monitor.ui.components

// 从 ChartSupport.kt 的「窄空间读数」职责拆出：图表刻度 / 直标的压缩数（1.2万 / 1.3亿）。
// 为什么把算法放基元层：Y 轴刻度与柱顶直标都在这里画，只有这一个入口；
// 记账侧的 `yenCompact` 只负责前面那个 ¥（同一个算法不写两遍，见 finance/ui/FinanceFormat.kt）。

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/** 「万」档阈值。 */
private const val COMPACT_WAN = 10_000.0

/** 「亿」档阈值。 */
private const val COMPACT_YI = 100_000_000.0

/**
 * 图表窄空间读数：≥1 亿写「亿」、≥1 万写「万」（保留一位小数、整数不带 .0），
 * 不足 1 万保留千分位原样（`1,234`，与精确金额逐字一致）。负数带前导 `-`。
 *
 * 为什么刻度需要它：s07 主图一档的峰值到六位数（`128,345`），34dp 的刻度列放不下，
 * 会压到绘图区上、柱子变窄。压缩后是 `12.8万`，宽度只有原来一半。
 *
 * 四舍五入撞到上一档时进位（`9999.96 万` → `1亿`）：不产出「10000 万」这种读不出来的数。
 */
fun chartCompactNumber(value: Double): String = when {
    abs(value) >= COMPACT_YI -> compactOf(value, COMPACT_YI, "亿")
    abs(value) >= COMPACT_WAN -> compactOf(value, COMPACT_WAN, "万")
    // 不足一万：与精确金额同一条格式化（千分位、0 位小数），不做任何二次压缩
    else -> String.format(Locale.CHINA, "%,.0f", value)
}

/** 按 [unit] 缩放并格式化；万档进位到亿时改走亿档（见 [chartCompactNumber]）。 */
private fun compactOf(value: Double, unit: Double, suffix: String): String {
    val scaled = round(abs(value) / unit * 10.0) / 10.0
    if (unit == COMPACT_WAN && scaled >= 10_000.0) return compactOf(value, COMPACT_YI, "亿")
    val amount = if (scaled % 1.0 == 0.0) {
        String.format(Locale.CHINA, "%.0f", scaled)
    } else {
        String.format(Locale.CHINA, "%.1f", scaled)
    }
    return (if (value < 0.0) "-" else "") + amount + suffix
}
