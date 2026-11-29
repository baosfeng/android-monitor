package com.bsfeng.monitor.finance

// 来源：s07 分类下钻 / 本月对比的按档缓存；职责：缓存键拼法 + 「失败保留旧值」的纯逻辑。
// 抽成独立对象的原因：这两条口径读写两侧都要用（拼法一处不一致就会读写不同的键），且它们不碰数据库、
// 不碰 Android，可以在纯 JVM 用例里直接断言。

/**
 * 分类逐桶趋势 / 上月同期的缓存规则。
 *
 * 键一律由这里拼：分类趋势按「档位 + 分类名」、上月同期按「浏览月」。读写两侧共用同一个拼法，
 * 避免一处带空格一处不带，导致界面永远读到空缓存。
 */
internal object TrendCache {

    /** 分类趋势键：`<unitKey>|<分类名>`（分类名去首尾空白，两个键不会因为多打一个空格而分叉）。 */
    fun trendKey(unitKey: String, category: String): String = unitKey + "|" + category.trim()

    /**
     * 读成功才覆盖缓存：`fresh == null` 表示这次读失败，原样返回旧 map。
     *
     * 与 [com.bsfeng.monitor.finance.ui.FinanceViewModel.loadPeriods] 同一口径 —— 一次读库抖动
     * 不该把已经画出来的折线 / 参考线变成空白；也正因为这条口径是共享的，才写成一处。
     */
    fun <K, V : Any> keep(cache: Map<K, V>, key: K, fresh: V?): Map<K, V> =
        if (fresh == null) cache else cache + (key to fresh)
}
