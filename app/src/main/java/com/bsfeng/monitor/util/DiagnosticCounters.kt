package com.bsfeng.monitor.util

/**
 * 进程内诊断计数器：回答「事件为什么没落库」「上报为什么没发出去」。
 *
 * 只保留**真的有写入方**的字段（2026-12 清理：11 个全仓无写入方的字段连同无人调用的
 * snapshot()/reset() 一并删除 —— 死计数器最坏的地方是让人以为读到了信号）。
 *
 * 全部 @Volatile：写方在无障碍服务线程 / 上传协程，读方在任意线程。
 */
object DiagnosticCounters {
    // ========== 环节 1: 无障碍服务（写：service/MonitorAccessibilityService）==========
    @Volatile
    var accessibilityEventCount: Int = 0          // onAccessibilityEvent 被调用次数
    @Volatile
    var lastAccessibilityEventType: String = ""   // 最后一次事件类型
    @Volatile
    var lastAccessibilityPackage: String = ""     // 最后一次事件包名
    @Volatile
    var accessibilityFilteredCount: Int = 0       // 被 isSystemUi 过滤的次数

    // ========== 环节 2: 采集入口丢弃（写：record/RecordCollector）==========
    /** 暂停闸拦下的事件数（用户暂停监控后「实时流不再增长」的分子）。 */
    @Volatile
    var emitDroppedPaused: Int = 0
    /** handlerRegistry.validate 拒收的事件数（采集源传了非法 action / 缺字段）。 */
    @Volatile
    var emitDroppedInvalid: Int = 0

    // ========== 环节 3: 上报（写：network/EventReporter）==========
    @Volatile
    var uploadAttemptCount: Int = 0                // uploadBatch 被执行次数
    @Volatile
    var uploadSuccessCount: Int = 0                // 上传成功次数
    @Volatile
    var uploadFailCount: Int = 0                   // 上传失败次数
    @Volatile
    var lastUploadResult: String = ""              // 上次上传结果描述
    @Volatile
    var lastUploadError: String = ""               // 上次上传异常信息
    @Volatile
    var isTokenAvailable: Boolean = false          // 是否有 Token
    @Volatile
    var uploadEventCount: Int = 0                  // 上次上传的事件数量
}
