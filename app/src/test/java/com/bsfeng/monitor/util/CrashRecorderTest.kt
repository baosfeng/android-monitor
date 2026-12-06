package com.bsfeng.monitor.util

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 崩溃留痕的纯逻辑：格式与环形保留（不碰 Android，纯 JVM）。 */
class CrashRecorderTest {

    @Test
    fun `崩溃原文含时间线程版本与调用栈`() {
        val t = IllegalStateException("boom").apply {
            stackTrace = arrayOf(StackTraceElement("com.example.A", "run", "A.kt", 42))
        }
        val text = CrashRecorder.formatCrash(1_700_000_000_000L, "main", t, "1.3.0")

        assertTrue(text, text.contains("时间: "))
        assertTrue(text, text.contains("线程: main"))
        assertTrue(text, text.contains("版本: 1.3.0"))
        assertTrue(text, text.contains("IllegalStateException: boom"))
        assertTrue("堆栈要落盘，否则只有一行异常类名", text.contains("A.kt:42"))
    }

    @Test
    fun `环形保留只留最近 N 份`() {
        val dir = Files.createTempDirectory("crash-recorder").toFile()
        val files = (1..5).map { i ->
            File(dir, "crash-$i.txt").apply { writeText("x") }
        }.sortedByDescending { it.name }

        assertEquals("5 份留 3 份应删 2 份", 2, CrashRecorder.prune(files, 3))
        assertEquals(3, dir.listFiles()!!.size)
        assertTrue("最新的要保留", File(dir, "crash-5.txt").exists())
        assertFalse("最旧的应被删", File(dir, "crash-1.txt").exists())

        dir.deleteRecursively()
    }

    @Test
    fun `摘要是时间线程异常类名，不含 message 与栈`() {
        val text = CrashRecorder.formatCrash(
            1_700_000_000_000L,
            "main",
            IllegalStateException("商户=星巴克 金额=38"),
            "1.3.0",
        )
        val summary = CrashRecorder.summaryOf(text)

        assertTrue(summary != null)
        assertTrue(summary!!, summary.contains("main"))
        assertTrue(summary, summary.contains("java.lang.IllegalStateException"))
        assertFalse("摘要不能带业务文本", summary.contains("星巴克"))
        assertFalse("摘要不能带调用栈", summary.contains("at "))
    }

    @Test
    fun `没有崩溃时摘要为 null`() {
        assertEquals(null, CrashRecorder.summaryOf(null))
        assertEquals(null, CrashRecorder.summaryOf("  "))
    }

    @Test
    fun `keep 为 0 时全部清空且不越界`() {
        val dir = Files.createTempDirectory("crash-recorder-zero").toFile()
        val files = (1..2).map { File(dir, "crash-$it.txt").apply { writeText("x") } }
        assertEquals(2, CrashRecorder.prune(files, 0))
        assertEquals(0, dir.listFiles()!!.size)
        dir.deleteRecursively()
    }
}
