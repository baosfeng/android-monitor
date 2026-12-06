package com.bsfeng.monitor.network

import android.content.Context
import androidx.core.content.edit
import com.bsfeng.monitor.AppConfig
import com.bsfeng.monitor.BuildConfig
import com.bsfeng.monitor.data.DatabaseHelper
import com.bsfeng.monitor.record.RecordStore
import com.bsfeng.monitor.util.AppUtils
import com.bsfeng.monitor.util.DiagnosticCounters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 事件上报器。
 */
class EventReporter(private val context: Context) {
    private val db = DatabaseHelper.getInstance(context)
    private val recordStore = RecordStore(db)

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 空间回收节流：节流戳落 SharedPreferences，进程重启后仍生效。 */
    private val spaceReclaim = ReclaimThrottle(
        lastRunAt = { prefs.getLong(KEY_LAST_RECLAIM_AT, 0L) },
        // 走 KTX 的 edit 扩展：与仓库其它 prefs 写法一致，也满足 lint 的 UseKtx
        markRun = { at -> prefs.edit { putLong(KEY_LAST_RECLAIM_AT, at) } },
        reclaim = { db.reclaimFreePages() },
    )

    private companion object {
        const val PREFS_NAME = "record_maintenance"
        const val KEY_LAST_RECLAIM_AT = "last_space_reclaim_at"
    }

    /**
     * 未上传记录条数（只读 COUNT，不读行）。
     *
     * 心跳用它判「这拍要不要建连接」：库里没有待传记录时，一次 HTTP 请求是纯空转 ——
     * 真机上这条链每分钟跑一次，是后台唤醒的固定成本。
     */
    suspend fun pendingCount(): Int = withContext(Dispatchers.IO) {
        runCatching { recordStore.unuploadedCount() }.getOrDefault(0)
    }

    suspend fun uploadBatch(): Result<Int> = withContext(Dispatchers.IO) {
        DiagnosticCounters.uploadAttemptCount++
        try {
            val token = AppUtils.getToken()
            DiagnosticCounters.isTokenAvailable = !token.isNullOrBlank()
            if (token.isNullOrBlank()) {
                val message = "无 Auth Token，跳过上传"
                DiagnosticCounters.lastUploadResult = message
                DiagnosticCounters.lastUploadError = message
                return@withContext Result.failure(Exception(message))
            }
            val unsent = recordStore.getUnuploaded(AppConfig.batchMaxSize)
            DiagnosticCounters.uploadEventCount = unsent.size
            if (unsent.isEmpty()) {
                val message = "无待上传事件"
                DiagnosticCounters.lastUploadResult = message
                DiagnosticCounters.lastUploadError = ""
                return@withContext Result.success(0)
            }
            val batch = EventsBatch(
                events = unsent,
                batchId = java.util.UUID.randomUUID().toString(),
                deviceId = AppUtils.getDeviceId(),
                batchCreatedAtMs = System.currentTimeMillis(),
                batchSize = unsent.size
            )
            val httpResult = ApiService.uploadEvents(batch)
            httpResult.fold(
                onSuccess = { httpResp ->
                    val response = ApiService.parseUploadResponse(httpResp)
                    if (httpResp.code in 200..299 && response.code == 0) {
                        // 批量 ack：后端返回 code==0 视为整批接受；若后端只提供 acceptedCount，
                        // 也按整批成功标记，因为无法按单条 id 匹配。
                        recordStore.markUploaded(unsent.map { it.id })
                        val cutoff = System.currentTimeMillis() - AppConfig.cacheMaxDays.toLong() * 86_400_000L
                        // 只删「已上传 + 超期」的行：未上传的记录绝不自动清理 —— 没有 token 时
                        // uploaded 恒为 0，宁可库一直长，也不能替用户丢掉还没送出去的数据
                        val deleted = recordStore.deleteUploadedBefore(cutoff)
                        reclaimSpace(deleted)
                        DiagnosticCounters.uploadSuccessCount++
                        DiagnosticCounters.lastUploadResult = "上传成功 ${unsent.size} 条"
                        DiagnosticCounters.lastUploadError = ""
                        Result.success(unsent.size)
                    } else {
                        DiagnosticCounters.uploadFailCount++
                        val error = "上报失败: HTTP ${httpResp.code}, code=${response.code}, ${response.message}"
                        DiagnosticCounters.lastUploadResult = error
                        DiagnosticCounters.lastUploadError = error
                        Result.failure(Exception(error))
                    }
                },
                onFailure = { error ->
                    DiagnosticCounters.uploadFailCount++
                    val message = error.message ?: error.toString()
                    DiagnosticCounters.lastUploadResult = "上传异常: $message"
                    DiagnosticCounters.lastUploadError = message
                    Result.failure(error)
                }
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticCounters.uploadFailCount++
            val message = e.message ?: e.toString()
            DiagnosticCounters.lastUploadResult = "上传异常: $message"
            DiagnosticCounters.lastUploadError = message
            Result.failure(e)
        }
    }

    /** 删了行才谈回收；节流与判定见 [ReclaimThrottle]。 */
    private fun reclaimSpace(deletedRows: Int) {
        spaceReclaim.run(nowMs = System.currentTimeMillis(), deletedRows = deletedRows)
    }

    suspend fun registerDevice(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val request = DeviceRegisterRequest(
                deviceId = AppUtils.getDeviceId(),
                deviceName = AppUtils.getDeviceName(),
                manufacturer = AppUtils.getManufacturer(),
                model = android.os.Build.MODEL,
                androidVersion = AppUtils.getAndroidVersion(),
                appVersion = BuildConfig.VERSION_NAME,
                appBuild = BuildConfig.VERSION_CODE
            )
            val result = ApiService.registerDevice(request)
            result.fold(
                onSuccess = { httpResp ->
                    val response = ApiService.parseDeviceRegisterResponse(httpResp)
                    if (httpResp.code in 200..299 && response.code == 0) {
                        val token = response.data?.token ?: return@withContext Result.failure(Exception("No token"))
                        AppUtils.saveToken(token)
                        Result.success(token)
                    } else {
                        Result.failure(Exception("Register failed: ${httpResp.code}"))
                    }
                },
                onFailure = { Result.failure(it) }
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

/**
 * 清理后的空间回收节流：删了行、且距上次回收满一个窗口才真的执行一次。
 *
 * 为什么节流：VACUUM / incremental_vacuum 要独占库，与采集写入抢锁，每次上传后都做会卡住采集；
 * 而删行是每天一批（cacheMaxDays 窗口），一天回收一次就够。时间戳由调用方落 SharedPreferences，
 * 时钟与持久化都从外部注入，判定本身可以纯 JVM 单测（见 ReclaimThrottleTest）。
 */
internal class ReclaimThrottle(
    private val lastRunAt: () -> Long,
    private val markRun: (Long) -> Unit,
    private val reclaim: () -> Boolean,
    private val intervalMs: Long = RECLAIM_INTERVAL_MS,
) {
    /** @return 本次是否真的执行了回收 */
    fun run(nowMs: Long, deletedRows: Int): Boolean {
        if (deletedRows <= 0) return false
        val last = lastRunAt()
        if (last > 0L && nowMs - last < intervalMs) return false
        // 成败都推进窗口：失败多半是抢不到独占锁，下一个窗口再试即可，
        // 不必每批上传都去撞一次锁（那会把一次失败放大成每分钟一次失败）
        markRun(nowMs)
        return reclaim()
    }

    companion object {
        /** 24 小时：与 cacheMaxDays 的删行节奏同量级，更密的回收只换来抢锁。 */
        const val RECLAIM_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}
