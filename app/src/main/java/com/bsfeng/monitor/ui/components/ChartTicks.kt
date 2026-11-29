package com.bsfeng.monitor.ui.components

// 从 ui/components/ChartFrame.kt 拆出：图表刻度的**纯计算** —— Y 轴上限抬档与取整、刻度标签行、
// X 轴抽稀三套规则（等距 / 步长 / 热力格边界）。无 Composable、无绘制，JVM 单测直接引用。
// 为什么拆：ChartFrame 同时装「刻度口径 + 外壳布局」，两者改一个就翻到另一个的行；这里只放可测的算术。

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.roundToInt

/** Y 轴网格行数（含 0 与上限）：rows 条 → rows + 1 条网格线。 */
internal const val CHART_Y_TICKS = 4

/**
 * 面积图 / 双线图的 Y 轴标签行数：网格 5 条却只标 0 / ½ / 上限三个值。
 *
 * 原型面积图把 [0, .25, .5, .75, 1] 全画成网格线，但只有 t = 0 / .5 / 1 写刻度文本
 * （99-app.js:653-659）；s07 双线图同样是 3 条网格 + 3 个刻度（s07-统计分析.html:79-94）。
 */
internal const val CHART_Y_LABEL_ROWS = 2

/** 柱状图的 Y 轴标签行数：只标 0 与上限两个值（原型 99-app.js:753-757）。 */
internal const val CHART_BAR_LABEL_ROWS = 1

/** X 轴最多直接标出的刻度数：再多的桶只抽稀标签，不缩字号。 */
internal const val CHART_X_TICKS_MAX = 7

/** Y 轴刻度列宽（给「12,345」这类四位数留位；写死不随字号变）。 */
internal val CHART_Y_LABEL_WIDTH = 34.dp

/**
 * Y 轴上限：把最大值抬到 1 / 2 / 5 × 10^n 的整数档，刻度才整齐（全 0 返回 1，避免除零）。
 *
 * 只有双线图（[dualSeriesAxisMax]）还用它：面积 / 柱 / 折线改成按实际峰值定上限后，
 * 抬档会把「25 元的柱子」压成一半高（真机实测），见 [ChartFrame] 里的 axisMax 注释。
 */
internal fun chartYAxisMax(maxValue: Float): Float {
    if (!(maxValue > 0f)) return 1f
    var step = 1f
    while (maxValue > step * 5f) step *= 10f
    val nice = when {
        maxValue <= step -> step
        maxValue <= step * 2f -> step * 2f
        maxValue <= step * 5f -> step * 5f
        else -> step * 10f
    }
    return nice
}

/**
 * Y 轴刻度文案：一律取整（原型 99-app.js:657 的 `Math.round(t * mx)`）。
 *
 * 面积图 max = 293 时 ½ 刻度必须写 147，不是 146.5；柱顶 / 峰值直标仍走 [chartValueLabel]
 * 保留真实金额（轴上取整只影响「看得清」，不改直标的原值）。
 * rows = 0 的退化调用给单条上限文案，避免 0/0 得到 NaN 文本。
 */
internal fun chartYTickLabels(
    max: Float,
    rows: Int = CHART_Y_TICKS,
    format: ((Float) -> String)? = null,
): List<String> {
    val text: (Float) -> String = format ?: { chartAxisRound(it).toString() }
    if (rows <= 0) return listOf(text(max))
    return (rows downTo 0).map { i -> text(max * i / rows) }
}

/**
 * Y 轴刻度取整：与原型 `Math.round` 同口径（99-app.js:657）。
 *
 * 不能用 kotlin.math.round：它是「.5 取偶」（146.5 → 146），而 JS 的 Math.round 是「.5 进位」
 * （146.5 → 147）。轴刻度只处理非负值，floor(x + 0.5) 就等价于 JS 的 Math.round。
 */
internal fun chartAxisRound(value: Float): Long = floor(value + 0.5f).toLong()

/**
 * X 轴刻度抽稀：桶数 ≤ [maxTicks] 全标；再多时等距取 [maxTicks] 个，末位保留（今天的点位必须可见）。
 * 返回值是「桶序号 to 文案」。
 *
 * @param maxTicks 最多标出的刻度数；默认 [CHART_X_TICKS_MAX]。标签短（如 4 位年份）时调用方可放宽，
 *   否则 9 个年份会被砍成 7 个且间隔忽 1 忽 2（2018/2019/2021/…），读起来像缺数据点。
 */
internal fun chartXLabelsOf(labels: List<String>, maxTicks: Int = CHART_X_TICKS_MAX): List<Pair<Int, String>> {
    if (labels.isEmpty()) return emptyList()
    val ticks = maxTicks.coerceAtLeast(2)
    if (labels.size <= ticks) return labels.mapIndexed { i, s -> i to s }
    val step = (labels.size - 1).toFloat() / (ticks - 1)
    return (0 until ticks).map { i ->
        val idx = (step * i).roundToInt().coerceIn(0, labels.size - 1)
        idx to labels[idx]
    }
}

/**
 * 数值直标口径（原型 data-chart-vlabels，99-app.js:745-747 / 867-868 的三态）：
 * [All] = 每根柱都标、[Peak] = 只标最大值那根、[None] = 不标。
 *
 * 面积图的峰值标注不受它控制：原型 area 的 peak 恒开（99-app.js:674 的 `d.peak !== false`），
 * 所以面积档即使传 [Peak] 也只会在峰值点上方出现一次「峰值 N」。
 */
enum class ChartValueLabels { All, Peak, None }

/**
 * 第 [labelIndex] 个 Y 轴刻度标签压在第几条网格线上（标签只能落在网格线上，不能另起一套均分）。
 *
 * 为什么要这张映射表：网格 rows + 1 条、标签 labelRows + 1 个，两者数量可以不同
 * （面积图 5 条网格只标 3 个值，99-app.js:653-659）。标签按 `labelIndex * rows / labelRows`
 * 落到网格线序号上，再用同一个 [chartRowFraction] 换算 y —— 刻度与网格线因此永远共线（审计 s04 #27）。
 */
internal fun chartLabelRowIndex(labelIndex: Int, rows: Int, labelRows: Int): Int {
    if (rows <= 0 || labelRows <= 0) return 0
    return (labelIndex.toFloat() * rows / labelRows).roundToInt().coerceIn(0, rows)
}

/**
 * X 轴按步长抽稀（原型两套规则，靠 [keepLast] 区分）：
 * - 面积：跳过步长以外的索引、不强制末位 —— 12 桶 step=2 得 1/3/5/7/9/11（99-app.js:661-670）；
 * - 柱：首根 + 每 step 根 + 末根 —— 30 根 step=5 得 1/6/11/16/21/26/30（99-app.js:750-751 注释口径；
 *   同文件 769 行的实现从末位倒推，两者相差一根，这里按注释 + 任务验收的数字）。
 */
internal fun chartXTicksByStep(labels: List<String>, step: Int, keepLast: Boolean): List<Pair<Int, String>> {
    if (labels.isEmpty()) return emptyList()
    val stride = step.coerceAtLeast(1)
    val last = labels.lastIndex
    return labels.indices
        .filter { i -> i == 0 || i % stride == 0 || (keepLast && i == last) }
        .map { it to labels[it] }
}

/**
 * 热力条的 X 轴刻度：标签给的是**格边界**文案（0/6/12/18/24），第 i 个落在
 * `i * count / (labels.size - 1)` 号边界上 —— 原型按总格数均分成四段、位置 i2·(cw+gap)
 * （99-app.js:822-833，24 格 → 0/6/12/18/24、12 格 → 0/3/6/9/12）。
 * 首末刻度由 [ChartXAxis] 夹到两端（原型首 start 左端、末 end 右端）。
 */
internal fun heatXTicks(labels: List<String>, count: Int): List<Pair<Int, String>> {
    if (labels.isEmpty() || count <= 0) return emptyList()
    val segments = (labels.size - 1).coerceAtLeast(1)
    return labels.mapIndexed { i, label -> (i * count / segments) to label }
}

/**
 * X 轴刻度的分派：热力按格边界、调用方给了步长就走原型两套规则、否则沿用等距抽稀。
 */
internal fun chartXTicksFor(
    kind: ChartFrameKind,
    labels: List<String>,
    count: Int,
    step: Int?,
    maxTicks: Int,
): List<Pair<Int, String>> = when {
    kind == ChartFrameKind.Heat -> heatXTicks(labels, count)
    step != null && step > 1 -> chartXTicksByStep(labels, step, keepLast = kind == ChartFrameKind.Bars)
    else -> chartXLabelsOf(labels, maxTicks)
}
