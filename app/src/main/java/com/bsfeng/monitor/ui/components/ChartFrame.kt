package com.bsfeng.monitor.ui.components

// 来源：记账「时间单位查询」需求（原型 s04 时间单位查询卡）；职责：带坐标轴刻度与单位标注的图表外壳 ——
// Y 轴刻度值 + X 轴刻度文字 + 右上单位 + 左上标题，内部按 kind 复用手绘柱状 / 面积 / 折线 / 热力基元。
// 只做外壳与刻度布局，不改变既有图表基元的视觉约束（柱状单色、面积峰值标注）。
// 刻度算术在 ChartTicks.kt、轴与读数口径在 ChartAxes.kt、手势在 ChartGestures.kt、压缩数在 ChartCompact.kt。

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoBadge

/** 图表外壳支持的四类图形（与既有手绘基元一一对应）。 */
enum class ChartFrameKind { Bars, Area, Line, Heat }

/**
 * 对比参考虚线的画笔（原型 .s07-cmp-line 是 stroke-dasharray）：常量对象，不每帧新建。
 * 线段 5px / 间隔 4px —— 连续折线用「真·虚线」才读得出「这是参考、不是本次数据」。
 */
private val REFERENCE_DASH = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)

/** 对比参考虚线的线宽（比主图折线细一档：参考不抢主导）。 */
private val REFERENCE_STROKE = 1.5.dp

/** 没装配 [LocalChartCompactFormat] 时的窄空间口径：基元自己的压缩函数，不带币种前缀。 */
private val CHART_COMPACT_FALLBACK: (Float) -> String = { chartCompactNumber(it.toDouble()) }

/**
 * 带坐标轴的图表外壳（记账五档周期卡、以及任何需要「能看懂纵轴」的图表直接复用）。
 *
 * @param values 序列值（支出 / 收入 / 笔数，按调用方口径）
 * @param xLabels 每桶的 x 轴文案，长度与 values 对齐；超出 [xLabelMax] 自动抽稀
 * @param kind 图形类型：柱 / 面积 / 折线 / 热力
 * @param title 左上说明文案（空则不占行）
 * @param unit 右上单位标注，如「单位：元」（空则不占位）
 * @param yTicks Y 轴**网格**行数（热力条恒为 0：色阶已编码强度，再标金额会误导）
 * @param yLabelRows Y 轴**标签**行数；null 按 kind 取原型口径（面积 2、柱 1、其余 = [yTicks]）
 * @param valueLabels 数值直标口径（原型 data-chart-vlabels），默认 [ChartValueLabels.All]；
 *   全 0 数据一律按 [ChartValueLabels.None] 处理
 * @param height 绘图区高度；null 时按 kind 取默认值（热力 = t.heatH 的 44dp 细带，其余 = t.chartH）
 * @param xTickStep X 轴按步长抽稀（原型面积 / 柱两套规则，见 [chartXTicksByStep]）；null 走 [xLabelMax]
 * @param onIndexTap 点击绘图区回调（桶下标，按 x 均分算）；null = 不响应点击（既有调用点零影响）。
 *   点哪根柱 / 哪个数据点由调用方按同一条均分规则解释，读数与高亮在调用方实现。
 * @param onIndexDrag 横向拖动绘图区的连续回调（桶下标，与 [onIndexTap] 同一条 x 均分口径）：
 *   每帧回一次、跨桶连续；纵向拖动不接管，列表照常滚动。null = 只响应点击（默认，零影响）。
 *   只点不拖时仍走系统 [detectTapGestures]，与既有调用点完全一致。
 */
@Composable
fun ChartFrame(
    values: List<Float>,
    modifier: Modifier = Modifier,
    xLabels: List<String> = emptyList(),
    kind: ChartFrameKind = ChartFrameKind.Bars,
    title: String = "",
    unit: String = "",
    yTicks: Int = CHART_Y_TICKS,
    yLabelRows: Int? = null,
    valueLabels: ChartValueLabels = ChartValueLabels.All,
    animated: Boolean = rememberMotionEnabled(),
    height: Dp? = null,
    /** X 轴最多标出的刻度数：短标签（4 位年份）可放宽，默认 [CHART_X_TICKS_MAX]。 */
    xLabelMax: Int = CHART_X_TICKS_MAX,
    xTickStep: Int? = null,
    onIndexTap: ((Int) -> Unit)? = null,
    /** 横向拖动读数（连续回调桶下标）；null = 不响应拖动，见文件内 [detectChartTapAndDrag]。 */
    onIndexDrag: ((Int) -> Unit)? = null,
    /** 选中桶（外部联动：点另一张图后同一桶高亮）；null = 无选中。 */
    selectedIndex: Int? = null,
    /**
     * 窄空间读数：Y 轴刻度与柱顶 / 峰值直标一起走压缩口径（装配了 [LocalChartCompactFormat] 时是
     * 「¥1.2万」，未装配时退回 [chartCompactNumber] 的「1.2万」）。
     *
     * 刻度与直标必须同一个开关、同一个函数：只压刻度不压直标，图上就会出现「刻度 1.2万、
     * 柱顶 12345」两种口径，读数对不上。默认 false = 现状整数刻度 + 原值直标（零影响）。
     */
    compactAxis: Boolean = false,
    /**
     * 拖动结束（抬手）一次回调，配合 [onIndexDrag] 做「按住看数、抬起收起」；null = 不通知。
     */
    onIndexDragEnd: (() -> Unit)? = null,
    /**
     * 对比参考序列（s07 本月档的「上月同期」虚线）：与 [values] 逐桶对齐、同一条 Y 轴上限。
     *
     * 长度与 [values] 不一致时**不画**而不是补 0 —— 补 0 会把「上月没有数据」画成「上月花 0 元」，
     * 是两种完全不同的结论。null（默认）= 现状，既有调用点零影响。
     */
    referenceSeries: List<Float>? = null,
) {
    val t = LocalDesignTokens.current
    // 热力是「一条细带」（原型 s04:193 cellH 44、s07 热力卡同为 heatH）：按 chartH 铺 148dp
    // 会把 24 格拉成 3.4 倍高的竖条，与原型完全不是一张图（审计 s04 #20）。
    val plotHeight = height ?: if (kind == ChartFrameKind.Heat) t.heatH else t.chartH
    // 空数据（全 0 / 空列表）不画 Y 轴刻度：画 0..1 的假刻度会让空卡看起来「有量但很小」
    val hasValues = values.any { it > 0f }
    // 网格行数与标签行数分开：原型面积图网格 5 条却只标 0/½/上限 3 个值（99-app.js:653-659），
    // 柱图 2 条网格 2 个值（99-app.js:753-757）。标签只压网格线，不另起一套均分。
    val yRows = when {
        kind == ChartFrameKind.Heat || !hasValues -> 0
        kind == ChartFrameKind.Bars -> 1
        else -> yTicks.coerceAtLeast(0)
    }
    val labelRows = (yLabelRows ?: when (kind) {
        ChartFrameKind.Bars -> CHART_BAR_LABEL_ROWS
        ChartFrameKind.Area -> CHART_Y_LABEL_ROWS
        else -> yRows
    }).coerceIn(0, yRows)
    // 上限一律取**实际峰值**：原型面积图 mx = maxOf(v)、Y(val) 让峰值顶到最上一条网格线
    // （99-app.js:641,646），柱图同理（99-app.js:741,759）。抬到 1/2/5 档会让「25 元的柱子」
    // 只占一半高、刻度还标出 12.5 这种读不出来的数（真机实测）。
    val rawMax = values.maxOrNull() ?: 0f
    val axisMax = if (rawMax > 0f) rawMax else 1f
    // 全 0 数据不直标：空图上的「0」看着像绘图故障（真机实测）
    val labelMode = if (hasValues) valueLabels else ChartValueLabels.None
    // 窄空间口径：装配方给什么就写什么，没装配时退回基元自己的压缩函数（不带币种前缀）
    val compactFormat = if (compactAxis) compactAxisFormat() ?: CHART_COMPACT_FALLBACK else null

    Column(modifier.fillMaxWidth()) {
        if (title.isNotEmpty() || unit.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = t.space1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (title.isNotEmpty()) {
                        Text(
                            title,
                            style = MaterialTheme.typography.labelSmall,
                            color = t.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (unit.isNotEmpty()) {
                    Text(unit, style = monitorMonoBadge.copy(color = t.meta))
                }
            }
        }
        // 绘图区顶部留白（柱 22dp / 面积 24dp 给柱顶数值与峰值标注）：网格线、柱高、曲线与
        // Y 轴刻度必须同用这一个区间，否则除 0 线外每个刻度都比网格线低 5~22dp（审计 s04 #27）。
        val plotTopInset = when (kind) {
            ChartFrameKind.Bars -> BAR_PAD_TOP
            ChartFrameKind.Area -> AREA_PAD_TOP
            else -> 0.dp
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            if (yRows > 0) {
                val format = if (compactAxis) compactAxisFormat() else null
                ChartYAxis(
                    axisMax, yRows, plotHeight, plotTopInset,
                    labelRows = labelRows,
                    format = format,
                )
                Spacer(Modifier.width(t.space1))
            }
            Box(
                Modifier.weight(1f).then(
                    when {
                        onIndexTap == null && onIndexDrag == null -> Modifier
                        // 只点不拖：沿用 detectTapGestures（既有调用点行为不变）
                        onIndexDrag == null -> Modifier.pointerInput(values.size) {
                            detectTapGestures { offset ->
                                if (values.isNotEmpty() && size.width > 0) {
                                    onIndexTap?.invoke(chartIndexAt(offset.x, size.width, values.size))
                                }
                            }
                        }
                        // 拖动：水平占优才消费，纵向放行给外层滚动
                        else -> Modifier.pointerInput(values.size) {
                            detectChartTapAndDrag(
                                values.size, onIndexTap, onIndexDrag,
                                onDragEnd = onIndexDragEnd,
                            )
                        }
                    },
                ),
            ) {
                ChartPlot(
                    values, kind, labelMode, animated, plotHeight, axisMax,
                    gridRows = yRows.coerceAtLeast(1),
                    selectedIndex = selectedIndex,
                    valueFormat = compactFormat,
                )
                // 对比参考（上月同期）：长度不符不画，见 [referenceSeries] 的注释
                val reference = referenceSeries?.takeIf { it.size == values.size }
                if (reference != null) {
                    ChartReferenceLine(
                        reference = reference,
                        axisMax = axisMax,
                        kind = kind,
                        height = plotHeight,
                    )
                }
            }
        }
        if (xLabels.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().padding(top = t.space1)) {
                if (yRows > 0) Spacer(Modifier.width(CHART_Y_LABEL_WIDTH + t.space1))
                ChartXAxis(chartXTicksFor(kind, xLabels, values.size, xTickStep, xLabelMax), values.size, kind)
            }
        }
    }
}

/** 绘图区：按 kind 分派到既有基元，保持「柱状单色 / 面积峰值标注」口径。 */
@Composable
internal fun ChartPlot(
    values: List<Float>,
    kind: ChartFrameKind,
    valueLabels: ChartValueLabels,
    animated: Boolean,
    height: Dp,
    axisMax: Float,
    /** 网格行数：与 Y 轴网格行数同源（柱 1 → 0 与 max 两条线，面积 4 → 5 条，原型口径）。 */
    gridRows: Int = CHART_Y_TICKS,
    /** 选中桶：柱图铺淡底、折线画参考线与圆心点（默认 null 不改既有图形）。 */
    selectedIndex: Int? = null,
    /** 直标口径（窄空间压缩）；null = 现状原值直标。 */
    valueFormat: ((Float) -> String)? = null,
    /** 对比参考序列（虚线）；长度与 [values] 不一致时由调用方过滤成 null。 */
    reference: List<Float>? = null,
) {
    // 柱高 / 曲线高度与 Y 轴刻度同源（axisMax）：否则柱顶标 468、刻度却把 468 画在 93% 处
    when (kind) {
        ChartFrameKind.Bars -> BarChart(
            values,
            Modifier.fillMaxWidth().height(height),
            animated = animated,
            showValues = valueLabels != ChartValueLabels.None,
            peakOnly = valueLabels == ChartValueLabels.Peak,
            maxValue = axisMax,
            gridRows = gridRows,
            selectedIndex = selectedIndex,
            valueFormat = valueFormat,
        )
        ChartFrameKind.Area -> AreaChart(
            values,
            Modifier.fillMaxWidth().height(height),
            animated = animated,
            // 原型 area 的 peak 恒开（99-app.js:674 的 d.peak !== false）：口径只管柱图，
            // 但全 0 / 显式 None 时仍不标 —— 空图上的「峰值 0」会被读成绘图故障（真机实测）
            markPeak = valueLabels != ChartValueLabels.None,
            maxValue = axisMax,
            gridRows = gridRows,
            valueFormat = valueFormat,
        )
        ChartFrameKind.Line -> LineChart(
            values,
            Modifier.fillMaxWidth().height(height),
            animated = animated,
            maxValue = axisMax,
            gridRows = gridRows,
            selectedIndex = selectedIndex,
        )
        ChartFrameKind.Heat -> HeatBar(values, Modifier.fillMaxWidth().height(height), animated = animated)
    }
}

/**
 * 对比参考线（s07 本月档的「上月同期」虚线）：与主图共用同一条 Y 轴上限与同一套 x 位置口径。
 *
 * 为什么叠在 [ChartPlot] 之上而不是给每个基元加一条序列：柱 / 面积 / 折线的内部几何各不相同，
 * 各自加一遍就是三份实现；这里只依赖「顶部留白 + axisMax + [chartXFraction]」三件事，
 * 与刻度线、柱顶、峰值标注天然对齐（改留白时不用再来找这条线）。
 *
 * 虚线用 [REFERENCE_DASH]（常量），颜色取 t.meta：参考是背景信息，不该比本次数据更醒目。
 * 用 drawLine 分段而不是 Path：绘制 lambda 内不允许新建 Path（check-ui-rules 第 2 项）。
 */
@Composable
private fun ChartReferenceLine(
    reference: List<Float>,
    axisMax: Float,
    kind: ChartFrameKind,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val color = LocalDesignTokens.current.meta
    // 顶部留白与 [ChartPlot] 同源：柱 22dp / 面积 24dp，其余从画布顶起
    val topInset = when (kind) {
        ChartFrameKind.Bars -> BAR_PAD_TOP
        ChartFrameKind.Area -> AREA_PAD_TOP
        else -> 0.dp
    }
    Spacer(
        modifier.fillMaxWidth().height(height).drawWithCache {
            val padTop = topInset.toPx()
            val plot = (size.height - padTop).coerceAtLeast(1f)
            val ceiling = axisMax.takeIf { it > 0f } ?: 1f
            val stroke = REFERENCE_STROKE.toPx()
            // 落点在 build 块算好，绘制期只 drawLine（不逐帧算坐标）
            val points = reference.mapIndexed { index, value ->
                Offset(
                    x = size.width * chartXFraction(index, reference.size, kind),
                    y = padTop + plot * (1f - (value / ceiling).coerceIn(0f, 1f)),
                )
            }
            onDrawBehind {
                if (points.size < 2) return@onDrawBehind
                for (i in 0 until points.size - 1) {
                    drawLine(
                        color = color,
                        start = points[i],
                        end = points[i + 1],
                        strokeWidth = stroke,
                        pathEffect = REFERENCE_DASH,
                    )
                }
            }
        },
    )
}
