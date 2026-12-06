package com.bsfeng.monitor.device

import com.bsfeng.monitor.domain.model.Record

/**
 * 事件钻取窗口（纯函数）：以一条事件为中心取前后 5 分钟。
 *
 * 为什么是闭区间两端：钻取要回答「这条事件之前发生了什么」，恰好落在 ±5 分钟的事件
 * 属于上下文的一部分，边界外一秒才算无关。
 */
object EventNeighborhood {

    /** 默认前后窗口：5 分钟。 */
    const val WINDOW_MS = 5 * 60_000L

    private val ORDER = compareBy<Record>({ it.timestamp }, { it.id })

    /**
     * [target] 前后 5 分钟内的记录，含 [target] 自身，按 timestamp 升序（同刻按 id 升序），
     * 最多 [limit] 条。
     *
     * 传入的 [records] 通常来自时间窗查询；若其中找不到 [target]（列表过期 / 被截断），
     * 也会把 [target] 本身补进来——抽屉至少能显示「当前这条」。
     */
    fun around(records: List<Record>, target: Record, limit: Int = 50): List<Record> {
        if (limit <= 0) return emptyList()
        val context = inWindow(records, target.timestamp).toMutableList()
        if (context.none { it.id == target.id }) context += target
        return context.sortedWith(ORDER).take(limit)
    }

    /** [centerMs] ± [windowMs] 内的记录（闭区间），按 timestamp 升序（同刻按 id 升序）。 */
    fun inWindow(records: List<Record>, centerMs: Long, windowMs: Long = WINDOW_MS): List<Record> {
        val from = centerMs - windowMs
        val to = centerMs + windowMs
        return records.filter { it.timestamp in from..to }.sortedWith(ORDER)
    }
}
