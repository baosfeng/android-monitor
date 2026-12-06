package com.bsfeng.monitor

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.bsfeng.monitor.autobook.AutoBookConfig
import com.bsfeng.monitor.backup.BackupManager
import com.bsfeng.monitor.backup.HealOutcome
import com.bsfeng.monitor.core.di.ServiceContainer
import com.bsfeng.monitor.quota.QuotaScheduler
import com.bsfeng.monitor.widget.WidgetRefresher
import kotlinx.coroutines.flow.drop
import com.bsfeng.monitor.record.RecordReceiver
import com.bsfeng.monitor.record.WifiConnectionTracker
import com.bsfeng.monitor.service.ensureAlarmCheck
import com.bsfeng.monitor.skip.GkdSubscription
import com.bsfeng.monitor.skip.SkipConfig
import com.bsfeng.monitor.util.CrashRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口 — 初始化 DI 容器并注册系统广播接收器。
 */
class MonitorApp : Application() {

    lateinit var container: ServiceContainer
        private set

    private lateinit var recordReceiver: RecordReceiver

    /** 应用级协程作用域（一次性后台任务：订阅检查等） */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // 最先装：后面的初始化任何一步崩了都要留下证据（常驻后台 App 崩了往往没有弹窗）
        CrashRecorder.install(this)
        instance = this
        // 上次还原若中断（restore.marker 还在），先回滚到 pre-restore 包再打开任何数据库句柄
        healInterruptedRestore()
        // 跳过配置需在规则管理器创建（读取内置规则时间闸门）之前装载
        SkipConfig.init(this)
        // 自动记账开关（默认开启）：无障碍服务会在支付结果页上读取它
        AutoBookConfig.init(this)
        container = ServiceContainer(this)
        registerRecordReceiver()
        registerWifiNetworkCallback()
        // 每分钟保活检查 + 周期上报(设备注册/心跳),开机后由 AlarmReceiver 自行恢复调度。
        // 走 ensure：闹钟还在就不动 —— 无条件 setInexactRepeating 会把下次触发重锚到 now+30s。
        ensureAlarmCheck(this)
        QuotaScheduler.reschedule(this)
        registerFinanceWidgetRefresh()
        syncFinanceCategoryCatalog()
        checkSubscriptionUpdate()
    }

    /**
     * 启动自愈：还原文件被中途打断时，用 pre-restore 包把数据回滚，避免带着半新半旧的库启动。
     *
     * 无 marker 时只做一次文件存在性检查；回滚失败只记日志，不阻塞启动（用户仍可手动还原）。
     */
    private fun healInterruptedRestore() {
        runCatching {
            when (val outcome = BackupManager(this).healIfNeeded()) {
                is HealOutcome.RolledBack -> Log.w(TAG, "还原中断，已回滚到 pre-restore：" + outcome.preRestoreName)
                is HealOutcome.NoBackup -> Log.w(TAG, "还原中断但无可用回滚包：" + outcome.reason)
                is HealOutcome.Failed -> Log.w(TAG, "还原中断且回滚失败：" + outcome.reason)
                HealOutcome.NothingToDo -> Unit
            }
        }.onFailure { Log.w(TAG, "还原自愈检查失败", it) }
    }

    /**
     * 记账写操作后立即刷桌面记账组件。
     *
     * 进程内信号不持久化、冷启动从 0 开始，所以它只是「更快」的通道；
     * 进程被杀后的恢复仍靠 AlarmReceiver 的 60 秒心跳（refreshAll）兜底。
     * 订阅挂在 appScope：AppWidgetProvider 是短命对象，不能在里面长期 collect。
     */
    private fun registerFinanceWidgetRefresh() {
        appScope.launch {
            try {
                container.financeManager.changeVersion.drop(1).collect {
                    WidgetRefresher.refreshFinance(this@MonitorApp)
                }
            } catch (e: Exception) {
                Log.w(TAG, "订阅记账变更信号失败（组件改由心跳兜底刷新）", e)
            }
        }
    }

    /**
     * 启动时补齐记账分类目录（每个目录版本一次）。
     *
     * 不能只等 [com.bsfeng.monitor.finance.ui.FinanceViewModel] 首次进入记账页：自动记账浮窗
     * （AutoBookEngine.loadCategoryTree）读的是同一张分类表，用户不点开记账页前新分类
     * 既不在库里、也不会出现在浮窗里。放在这里让「装完新包就生效」。
     * 与 FinanceViewModel 里那次重复调用无副作用：prefs 标记保证每版只写一次，且 syncCatalog 幂等。
     */
    private fun syncFinanceCategoryCatalog() {
        appScope.launch {
            runCatching { container.financeManager.syncCatalogOnce() }
                .onFailure { Log.w(TAG, "分类目录补齐失败（下次启动重试）", it) }
        }
    }

    /** 启动时后台检查一次规则订阅更新（未订阅或未到周期时立即返回，不发请求） */
    private fun checkSubscriptionUpdate() {
        appScope.launch {
            try {
                GkdSubscription.autoCheck(container.skipRuleManager)
            } catch (e: Exception) {
                Log.w(TAG, "订阅自动检查失败", e)
            }
        }
    }

    private fun registerRecordReceiver() {
        recordReceiver = RecordReceiver()
        val filters = RecordReceiver.createFilters()
        // ContextCompat 内部按版本分支：API 33+ 用 RECEIVER_EXPORTED，旧版本忽略该标志
        ContextCompat.registerReceiver(this, recordReceiver, filters[0], ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(this, recordReceiver, filters[1], ContextCompat.RECEIVER_EXPORTED)
    }

    /**
     * 使用 ConnectivityManager.NetworkCallback 监听 WiFi 实际连接状态，
     * 替代 WIFI_STATE_CHANGED_ACTION（后者监听的是 WiFi 硬件开关，在 HyperOS 上可能频繁误触发）。
     *
     * **onLost 不查 `getNetworkCapabilities`**：网络已被移除时该调用常返回 null，
     * 原来据此判 WIFI 会让断开事件永久静默（不写 DISCONNECTED 也不复位 lastConnected →
     * 重连时 `!lastConnected` 为假，CONNECTED 一起丢，直到进程重启）。
     * 现在 WiFi 身份在 [ConnectivityManager.NetworkCallback.onCapabilitiesChanged] 里缓存，
     * onLost 只读缓存 + lastConnected 兜底。
     */
    private fun registerWifiNetworkCallback() {
        val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        // 状态机本身是纯逻辑（record/WifiConnectionTracker），这里只负责取 capability 与 SSID
        val tracker = WifiConnectionTracker<Network>(
            onConnected = { ssid ->
                container.recordCollector.onWifiChanged("CONNECTED", ssid, System.currentTimeMillis())
            },
            onDisconnected = {
                container.recordCollector.onWifiChanged("DISCONNECTED", null, System.currentTimeMillis())
            },
        )
        val wifiCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val isWifi = connectivityManager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                tracker.onAvailable(network, isWifi) { getWifiSsid() }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                tracker.onCapabilities(network, caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
            }

            override fun onLost(network: Network) {
                // 不查 capabilities：网络已被移除时常返回 null，那会让断开事件永久静默
                tracker.onLost(network)
            }

            private fun getWifiSsid(): String? {
                return try {
                    val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    wifiManager.connectionInfo?.ssid?.trim('"')
                } catch (_: Exception) { null }
            }
        }
        connectivityManager.registerDefaultNetworkCallback(wifiCallback)
    }

    companion object {
        private const val TAG = "MonitorApp"

        @Volatile
        lateinit var instance: MonitorApp
            private set
    }
}
