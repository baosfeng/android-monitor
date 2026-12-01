package com.bsfeng.monitor.util

/**
 * 权限面板顶部的「还差几项」统计与文案（纯逻辑，可单测）。
 *
 * 抽出来的理由：这段逻辑决定**一键申请按钮出不出现**、按钮上写几项。
 * 放在 Composable 里就没法断言，而它正好是最容易错的一处 —— 把「安装时授予」的项
 * 算进「还差」会让按钮永远存在、点了又什么都不发生。
 */
object PermissionSummary {

    /** 面板顶部的一份统计。 */
    data class Snapshot(
        /** 已在应用内可申请（运行时）且尚未授予的项 */
        val missingRuntime: List<PermissionCatalog.PermissionEntry>,
        /** 需去系统设置的项（特殊授权）且尚未授予 */
        val missingSpecial: List<PermissionCatalog.PermissionEntry>,
        /** 已授权的项数（不含安装时授予） */
        val grantedCount: Int,
        /** 需要用户关心的总项数（不含安装时授予 —— 那些不由用户决定） */
        val total: Int,
    ) {
        val allReady: Boolean get() = missingRuntime.isEmpty() && missingSpecial.isEmpty()

        /** 一键申请按钮上要提交的权限名（空 = 不显示按钮）。 */
        val oneTapPermissions: List<String>
            get() = missingRuntime.flatMap { it.permissions }
    }

    fun of(
        applicable: List<PermissionCatalog.PermissionEntry>,
        statuses: Map<PermissionCatalog.PermissionEntry, Boolean>,
    ): Snapshot {
        // 安装时授予的项既不进分子也不进分母：用户改不了它，算进去只会让进度条永远不满。
        // ⚠️ 它也不能算「已授予」——在缺失判定里显式按「不受用户控制」跳过，否则
        // 状态表里它是 false 时会被误报成「还差一项」（本用例就是为这条加的）。
        val userControlled = applicable.filter { it.kind != PermissionCatalog.Kind.INSTALL }
        return Snapshot(
            missingRuntime = userControlled.filter {
                it.kind == PermissionCatalog.Kind.RUNTIME && statuses[it] != true
            },
            missingSpecial = userControlled.filter {
                it.kind == PermissionCatalog.Kind.SPECIAL && statuses[it] != true
            },
            grantedCount = userControlled.count { statuses[it] == true },
            total = userControlled.size,
        )
    }

    /** 概览副标题：说清「还差几项、各自怎么开」。 */
    fun summaryText(snapshot: Snapshot): String {
        if (snapshot.allReady) return "全部已就绪，无需操作"
        val parts = mutableListOf<String>()
        if (snapshot.missingRuntime.isNotEmpty()) {
            parts += snapshot.missingRuntime.size.toString() + " 项可在应用内申请"
        }
        if (snapshot.missingSpecial.isNotEmpty()) {
            parts += snapshot.missingSpecial.size.toString() + " 项需去系统设置"
        }
        return "还差 " + parts.joinToString(" · ")
    }
}
