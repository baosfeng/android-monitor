package com.bsfeng.monitor.finance.ui

// 来源：s07 第四轮 §2.2「Top5 点分类 → 内联趋势小图」；
// 职责：Top5 卡内选中行下方那张 80dp 折线（本年 12 个月 / 全部逐年），含读取中 / 失败 / 空态三行兜底。
// 锚点 s07-trend-{year|all} 写成字面量；取数闭包 [S07TrendSource] 可注入（测试 / 将来显式装配），
// 缺省时就地解析 FinanceViewModel（与明细块同一手法），本文件不碰数据层实现。

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.ui.components.CHART_X_TICKS_MAX
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

/** 折线绘图区高：80dp（内联小图，不抢 Top5 列表的主导地位）。 */
private val S07_TREND_PLOT_H = 80.dp

/** 本年档 X 轴抽稀步长：2 → 1 / 3 / 5 / 7 / 9 / 11（面积 / 折线 12 桶的既有口径）。 */
private const val S07_TREND_MONTH_TICK_STEP = 2

/** 全部档的年份标签最多直标 10 个：4 位年标签够短，超过 10 年才抽稀。 */
private const val S07_TREND_YEAR_LABEL_MAX = 10

/** 趋势小图锚点：本年 / 全部各一个字面量（账本由 leader 统一登记，本文件不写账本）。 */
internal fun s07TrendAnchorOf(unit: FinancePeriod): Modifier = when (unit) {
    FinancePeriod.YEAR -> Modifier.testTag("s07-trend-year")
    FinancePeriod.ALL -> Modifier.testTag("s07-trend-all")
    else -> Modifier
}

/**
 * 兜底取数来源：装配方没注入 [S07TrendSource] 时（PaneContent 现状不改签名）就地解析 FinanceViewModel。
 *
 * ViewModel 在**第一次展开小图**时才解析，与 FinanceStatsScreen 的 rememberFinanceViewModel（同一
 * ViewModelStoreOwner）拿到同一份实例，组合期不解析、不查库；手法与明细块的 LocalContext 一致。
 * 本年档区间取「今年」整年：第四轮口径里本年档已不随月份条变年份，本年就是今年。
 */
private fun s07TrendViewModelSource(owner: ViewModelStoreOwner): S07TrendSource = { unit, category ->
    val viewModel = ViewModelProvider(owner)[FinanceViewModel::class.java]
    if (unit == FinancePeriod.ALL) {
        s07TrendPointsOfYearly(viewModel.categoryYearlyTotals(listOf(category)), category)
    } else {
        val year = LocalDate.now().year
        s07TrendPointsOfMonthly(
            viewModel.categoryMonthlyTotals("$year-01-01", "$year-12-31", listOf(category)),
            category,
        )
    }
}

/** 内联趋势的三态：读取中 / 读取失败 / 就绪（就绪里再判「全 0 → 空态」）。 */
private sealed interface S07TrendState {
    data object Loading : S07TrendState
    data object Failed : S07TrendState
    data class Ready(val points: List<S07TrendPoint>) : S07TrendState
}

/**
 * Top5 卡内的内联趋势小图（锚点 s07-trend-year / s07-trend-all）。
 *
 * 展开由 Top5 行的选中态驱动（选中即展开、再点收起、点另一行切换）；这里只在展开期查一次，
 * 分类或档位一变就重取（旧分类的结果不会漂到新分类上）。失败只落一行文案，不阻塞卡片。
 *
 * key 不含取数闭包：调用点的 suspend 闭包每次重组都是新实例，带上会让每次重组都重查一遍库。
 *
 * @param source 装配方注入的取数闭包；null = 用 [s07TrendViewModelSource] 就地解析 ViewModel
 *   （PaneContent 现状不改签名也能用，测试则注入假数据）
 */
@Composable
internal fun FinanceStatsCategoryTrend(
    category: String,
    unit: FinancePeriod,
    source: S07TrendSource? = null,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val owner = LocalContext.current as? ViewModelStoreOwner
    val fallback = remember(owner) { owner?.let { s07TrendViewModelSource(it) } }
    val state by produceState<S07TrendState>(S07TrendState.Loading, category, unit) {
        val loader = source ?: fallback
        value = if (loader == null) {
            S07TrendState.Failed
        } else {
            try {
                S07TrendState.Ready(loader(unit, category))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 数据层契约是异常向上抛：这里落成一行「趋势读取失败」，卡片其余部分照常显示
                S07TrendState.Failed
            }
        }
    }
    Column(modifier.fillMaxWidth().padding(top = t.space2)) {
        when (val current = state) {
            S07TrendState.Loading -> S07TrendLine(S07_TREND_LOADING, muted = true)
            S07TrendState.Failed -> S07TrendLine(S07_TREND_ERROR, muted = false)
            is S07TrendState.Ready -> S07TrendBody(unit = unit, category = category, points = current.points)
        }
    }
}

/** 三行兜底文案（读取中 / 失败 / 空态）共用一行 14sp 文字，不占图表高度。 */
@Composable
private fun S07TrendLine(text: String, muted: Boolean) {
    val t = LocalDesignTokens.current
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (muted) t.meta else t.danger,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 就绪态：标题（分类 + 口径）与峰值一行、下方 80dp 折线；逐点不标数值，只标峰值。 */
@Composable
private fun S07TrendBody(unit: FinancePeriod, category: String, points: List<S07TrendPoint>) {
    val t = LocalDesignTokens.current
    val peak = s07TrendPeakText(unit, points)
    if (peak == null) {
        S07TrendLine(s07TrendEmptyText(unit), muted = true)
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = s07TrendA11y(unit, category, points) },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = t.space1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                s07TrendTitle(unit, category),
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(t.space2))
            Text(peak, style = MaterialTheme.typography.labelSmall, color = t.meta, maxLines = 1)
        }
        ChartFrame(
            values = points.map { it.value.toFloat() },
            xLabels = points.map { it.label },
            kind = ChartFrameKind.Line,
            title = "",
            unit = "",
            // 内联小图只给 0 与峰值两条刻度（网格 1 行 / 标签 1 行），不给逐点直标
            yTicks = 1,
            yLabelRows = 1,
            valueLabels = ChartValueLabels.None,
            height = S07_TREND_PLOT_H,
            xTickStep = if (unit == FinancePeriod.ALL) null else S07_TREND_MONTH_TICK_STEP,
            xLabelMax = if (unit == FinancePeriod.ALL) S07_TREND_YEAR_LABEL_MAX else CHART_X_TICKS_MAX,
        )
    }
}
