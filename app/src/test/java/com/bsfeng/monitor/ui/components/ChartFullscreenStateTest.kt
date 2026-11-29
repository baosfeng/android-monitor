package com.bsfeng.monitor.ui.components

// 全屏浮窗状态的口径回归：open/close 幂等、代次只在真正关闭时前进（回焦靠它）。
// 纯 JVM（不渲染），因为触发按钮与面板的焦点衔接全由这两个状态位决定。

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartFullscreenStateTest {

    @Test
    fun `初始关闭且没有开过`() {
        val state = ChartFullscreenState()
        assertFalse(state.visible)
        assertEquals(0, state.dismissGeneration)
    }

    @Test
    fun `打开后可见且代次不变`() {
        val state = ChartFullscreenState()
        state.open()
        assertTrue(state.visible)
        assertEquals("打开不能算一次关闭", 0, state.dismissGeneration)
    }

    @Test
    fun `重复打开幂等`() {
        val state = ChartFullscreenState()
        state.open()
        state.open()
        assertTrue(state.visible)
    }

    @Test
    fun `关闭一次代次前进一位`() {
        val state = ChartFullscreenState()
        state.open()
        state.close()
        assertFalse(state.visible)
        assertEquals(1, state.dismissGeneration)
    }

    @Test
    fun `重复关闭不重复回焦`() {
        val state = ChartFullscreenState()
        state.open()
        state.close()
        state.close()
        assertEquals("一次关闭只回一次焦", 1, state.dismissGeneration)
    }

    @Test
    fun `再开再关按次累加`() {
        val state = ChartFullscreenState()
        repeat(3) {
            state.open()
            state.close()
        }
        assertEquals(3, state.dismissGeneration)
    }
}
