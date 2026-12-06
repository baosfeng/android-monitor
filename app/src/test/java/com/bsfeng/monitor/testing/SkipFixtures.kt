package com.bsfeng.monitor.testing

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.robolectric.Shadows.shadowOf

/**
 * 无障碍节点造数工厂：6 个 skip 用例对「默认 bounds / 可点击 / 可见 / 包名」的历史约定不同，
 * 由工厂固化本文件的默认值，调用点的参数与断言保持原样。
 *
 * 不提供一个「万能默认」的顶层 node()：SnapshotExporter 依赖「不设 bounds」、
 * ActionExecutor 依赖默认尺寸算中心点、SkipRule 引擎要求根节点带包名 —— 强行统一会改断言语义。
 */
class NodeFactory(
    private val clickableByDefault: Boolean = false,
    private val boundsByDefault: Rect? = null,
    private val visibleByDefault: Boolean = false,
    private val packageName: String? = null,
    private val widthByDefault: Int = 0,
    private val heightByDefault: Int = 0,
) {

    operator fun invoke(
        text: String? = null,
        id: String? = null,
        desc: String? = null,
        className: String = "android.widget.TextView",
        clickable: Boolean = clickableByDefault,
        longClickable: Boolean = false,
        visible: Boolean = visibleByDefault,
        width: Int = widthByDefault,
        height: Int = heightByDefault,
        bounds: Rect? = if (width > 0 && height > 0) Rect(0, 0, width, height) else boundsByDefault,
    ): AccessibilityNodeInfo = AccessibilityNodeInfo.obtain().apply {
        this.text = text
        this.viewIdResourceName = id
        this.className = className
        this.contentDescription = desc
        this.isClickable = clickable
        this.isLongClickable = longClickable
        this.isVisibleToUser = visible
        bounds?.let { setBoundsInScreen(it) }
    }

    /** 整屏根节点 + 子节点：skip 引擎匹配前要校验根节点包名，包名由工厂配置。 */
    fun tree(children: List<AccessibilityNodeInfo>): AccessibilityNodeInfo =
        invoke(
            className = "android.widget.FrameLayout",
            clickable = false,
            bounds = Rect(0, 0, 1200, 2670),
        ).apply {
            this@NodeFactory.packageName?.let { this.packageName = it }
            children.forEach { shadowOf(this).addChild(it) }
        }
}
