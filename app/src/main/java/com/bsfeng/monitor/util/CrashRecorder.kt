package com.bsfeng.monitor.util

import android.content.Context
import com.bsfeng.monitor.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 崩溃留痕：把未捕获异常写到 `filesDir/crash/`，只保留最近 [KEEP] 份。
 *
 * **为什么需要**：这是一个常驻后台的 App（无障碍服务 + 前台定位服务），崩了往往表现为
 * 「广告不跳了 / 记账不弹了」而不是一个弹窗；而排查的第一步一直是「连电脑看 logcat」——
 * 用户手上的崩溃等于零证据。第三轮审视实测全仓 0 处 `UncaughtExceptionHandler`。
 *
 * 只做本地留痕，不上传、不弹窗：崩溃信息可能含包名 / 路径，按隐私红线不出本机。
 */
object CrashRecorder {

    private const val DIR_NAME = "crash"
    private const val PREFIX = "crash-"
    private const val LATEST = "last.txt"

    /** 保留份数：够看「最近一次 + 前两次」，再多只占空间。 */
    const val KEEP = 3

    /**
     * 安装全局处理器。可重复调用（链在已有 handler 之前），不吞异常 —— 写完文件仍交给原 handler，
     * 否则系统不会判定进程崩溃。
     */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { record(app, thread.name, throwable) }
            if (previous != null) previous.uncaughtException(thread, throwable) else throw throwable
        }
    }

    /** 最近一次崩溃的原文（没有则 null）。UI / 调试命令按需读。 */
    fun latest(context: Context): String? =
        File(crashDir(context), LATEST).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }

    internal fun record(context: Context, threadName: String, throwable: Throwable) {
        val dir = crashDir(context)
        dir.mkdirs()
        val text = formatCrash(System.currentTimeMillis(), threadName, throwable, BuildConfig.VERSION_NAME)
        File(dir, PREFIX + System.currentTimeMillis() + ".txt").writeText(text)
        // 单独留一份 last.txt：环形清理只动带时间戳的，不影响「直接读最近一次」
        File(dir, LATEST).writeText(text)
        prune(
            dir.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) }
                ?.sortedByDescending { it.name }
                .orEmpty(),
            KEEP,
        )
    }

    /**
     * 一行摘要（时间 / 线程 / 异常类名），**不含 message 与调用栈**。
     *
     * 给调试命令与设置页用：崩溃文本里可能带包名 / 路径，摘要把业务文本挡在外面，
     * 原文只留在本机文件里。
     */
    fun summary(context: Context): String? = summaryOf(latest(context))

    internal fun summaryOf(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val lines = text.lineSequence().take(4).toList()
        val time = lines.getOrNull(0)?.removePrefix("时间: ")?.trim().orEmpty()
        val thread = lines.getOrNull(1)?.removePrefix("线程: ")?.trim().orEmpty()
        val exceptionClass = lines.getOrNull(3)
            ?.removePrefix("异常: ")
            ?.substringBefore(':')
            ?.trim()
            .orEmpty()
        if (time.isEmpty() && exceptionClass.isEmpty()) return null
        return listOf(time, thread, exceptionClass).filter { it.isNotEmpty() }.joinToString(" / ")
    }

    internal fun crashDir(context: Context): File = File(context.filesDir, DIR_NAME)

    /**
     * 环形清理：保留最近 [keep] 份（文件名按时间戳倒序传入），返回删除份数。
     *
     * 纯 java.io，可纯 JVM 单测；不依赖 Android。
     */
    internal fun prune(newestFirst: List<File>, keep: Int): Int {
        if (keep < 0) return 0
        var deleted = 0
        newestFirst.drop(keep).forEach { if (it.delete()) deleted++ }
        return deleted
    }

    /** 崩溃原文（纯函数，测试直接断言内容）。 */
    internal fun formatCrash(nowMs: Long, threadName: String, throwable: Throwable, version: String): String {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(nowMs))
        val stack = StringWriter().also { sw -> PrintWriter(sw).use { throwable.printStackTrace(it) } }
        return buildString {
            appendLine("时间: " + time)
            appendLine("线程: " + threadName)
            appendLine("版本: " + version)
            appendLine("异常: " + throwable.javaClass.name + ": " + (throwable.message ?: ""))
            appendLine()
            append(stack.toString())
        }
    }
}
