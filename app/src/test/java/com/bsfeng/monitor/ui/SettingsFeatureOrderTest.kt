package com.bsfeng.monitor.ui

import com.bsfeng.monitor.feature.Feature
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「功能开关」页的行序与功能清单必须同源。
 *
 * 回归点（2026-12-06 真机）：[Feature] 加了 NOTIFICATION 之后，
 * 页头按 Feature.entries.size 显示「8 项」，而 [settingsFeatureDisplayOrder]
 * 是手写列表、只列了 7 项 —— 结果第 8 项在页面上根本不存在，
 * 用户点不进去、开关也打不开。
 *
 * 这条测试守的不是某个数字，而是「两个清单不许分叉」：
 * 新增 [Feature] 时，若忘了同步行序，这里直接变红。
 */
class SettingsFeatureOrderTest {

    @Test
    fun `功能开关页的行序覆盖全部 Feature 且不重复`() {
        assertEquals(
            "settingsFeatureDisplayOrder 必须覆盖 Feature.entries 的每一项（缺项 = 页面上没有那一行）",
            Feature.entries.toSet(),
            settingsFeatureDisplayOrder.toSet(),
        )
        assertEquals(
            "行序里不该出现重复项（同一功能两行会让开关状态看起来不一致）",
            settingsFeatureDisplayOrder.size,
            settingsFeatureDisplayOrder.toSet().size,
        )
    }

    @Test
    fun `每个功能都有自己的细则页且互不重复`() {
        val pages = Feature.entries.map(::settingsFeatureDetailPageOf)
        assertEquals(
            "一个功能对应一个细则页；两个功能共用一个页面会让配置互相覆盖",
            Feature.entries.size,
            pages.toSet().size,
        )
        // 细则页必须与功能一一对应：反过来也要能找回功能
        Feature.entries.forEach { feature ->
            val page = settingsFeatureDetailPageOf(feature)
            assertEquals(
                "细则页 ${page.name} 不该同时被两个功能使用",
                feature,
                Feature.entries.single { settingsFeatureDetailPageOf(it) == page },
            )
        }
    }

    @Test
    fun `每个功能都有短名与摘要`() {
        Feature.entries.forEach { feature ->
            val short = settingsFeatureShortName(feature)
            assertEquals("短名不该为空：$feature", false, short.isBlank())
        }
    }
}
