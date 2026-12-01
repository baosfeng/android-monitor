package com.bsfeng.monitor.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/**
 * 权限清单与「为什么需要」的统一来源（纯逻辑，不碰 UI，可单测）。
 *
 * ## 为什么必须有这张表
 *
 * 合规要求把「申请了什么、用来做什么、不给会怎样」讲清楚；散落实现做不到这一点 ——
 * 旧代码里权限在三处各自申请（MainActivity 只申通知、设置页定位行只申位置+运动、
 * 电话状态从来没申请过），界面上也没有一页能一次看全。Android 上**从未 requestPermissions
 * 过的权限不会出现在应用信息列表**，用户想开都找不到入口（真机实测 ACTIVITY_RECOGNITION
 * 与 READ_PHONE_STATE 都停在这个状态）。
 *
 * ## 分三类，界面按同一顺序展示
 *
 * - [Kind.RUNTIME]：运行时权限，可以在应用内弹窗申请，没授权就能直接问；
 * - [Kind.SPECIAL]：特殊权限，只能引导用户去系统设置里手动开（无障碍）；
 * - [Kind.INSTALL]：安装时自动授予（普通权限），只需说明用途，不需要申请动作。
 *
 * 三类共用一个列表是为了让面板能**一次讲全**：只列运行时权限会漏掉无障碍 ——
 * 而那恰好是本 App 最敏感的一项。
 */
object PermissionCatalog {

    /** 权限的授予方式，决定面板上给什么操作。 */
    enum class Kind {
        /** 运行时权限：应用内弹窗申请。 */
        RUNTIME,

        /** 特殊权限：只能跳系统设置手动开（无障碍、电池优化这类不在权限表里的另算）。 */
        SPECIAL,

        /** 安装时自动授予，只需说明用途。 */
        INSTALL,
    }

    /**
     * 一项权限的说明元数据。
     *
     * @param permissions 系统权限名（多项时必须同批申请，如 FINE + COARSE）
     * @param title 面板上的短名
     * @param purpose 用来做什么（用户视角的一句话）
     * @param deniedConsequence 不给会怎样（功能后果，不写「无法使用全部功能」这种空话）
     * @param dataNote 涉及的数据如何处理（是否出本机 / 是否可关闭），合规说明的核心
     * @param featureTitle 属于哪个功能（面板按功能分组展示；null = 基础设施）
     * @param minSdk 最低生效 SDK，低于它不申请也不展示
     */
    data class PermissionEntry(
        val permissions: List<String>,
        val kind: Kind,
        val title: String,
        val purpose: String,
        val deniedConsequence: String,
        val dataNote: String,
        val featureTitle: String? = null,
        val minSdk: Int = 0,
    ) {
        val primary: String get() = permissions.first()
    }

    // ── 运行时权限 ──

    val NOTIFICATIONS = PermissionEntry(
        permissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
        kind = Kind.RUNTIME,
        title = "通知",
        purpose = "展示前台服务常驻通知、监控停止告警与额度预警",
        deniedConsequence = "这些提示静默失效，监控仍在后台运行但你收不到异常告知",
        dataNote = "通知内容只在本机生成，不上传",
        minSdk = 33,
    )

    val LOCATION = PermissionEntry(
        // FINE 与 COARSE 必须同批申请：Android 12+ 只申请 FINE 会被系统直接忽略
        permissions = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ),
        kind = Kind.RUNTIME,
        title = "位置",
        purpose = "记录每日行程与轨迹，判断你是否在移动以决定采点频率",
        deniedConsequence = "定位功能不可用，行程页为空",
        dataNote = "坐标默认只存本机；逆地理编码只发 3 位粗坐标（约 110m）用于换地址名",
        featureTitle = "位置采集",
    )

    val BACKGROUND_LOCATION = PermissionEntry(
        permissions = listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
        kind = Kind.RUNTIME,
        title = "后台位置",
        purpose = "离开应用后仍能记录行程",
        deniedConsequence = "只有打开应用时才能采点，行程会出现大片空白",
        dataNote = "同「位置」：只存本机",
        featureTitle = "位置采集",
    )

    val ACTIVITY_RECOGNITION = PermissionEntry(
        permissions = listOf(Manifest.permission.ACTIVITY_RECOGNITION),
        kind = Kind.RUNTIME,
        title = "运动与健身",
        purpose = "读取硬件计步器，只在真的走路时才启动定位",
        deniedConsequence = "退化为加速度计判步态，更耗电也更迟钝；定位本身照常工作",
        dataNote = "只读步数累计值，不含任何运动轨迹或健康数据",
        featureTitle = "位置采集",
        minSdk = 29,
    )

    val PHONE_STATE = PermissionEntry(
        permissions = listOf(Manifest.permission.READ_PHONE_STATE),
        kind = Kind.RUNTIME,
        title = "电话状态",
        purpose = "记录来电 / 通话中 / 挂断三类事件",
        deniedConsequence = "少一类事件记录，其他功能不受影响",
        dataNote = "只记状态与时间；不读通讯录、不上传号码",
    )

    val CAMERA = PermissionEntry(
        permissions = listOf(Manifest.permission.CAMERA),
        kind = Kind.RUNTIME,
        title = "相机",
        purpose = "扫描 TOTP 二次验证二维码",
        deniedConsequence = "只能手动输入密钥，验证器其余功能不受影响",
        dataNote = "画面只在内存中解码，不保存照片、不上传",
        featureTitle = "验证器",
    )

    // ── 特殊权限 ──

    val ACCESSIBILITY = PermissionEntry(
        permissions = listOf(Manifest.permission.BIND_ACCESSIBILITY_SERVICE),
        kind = Kind.SPECIAL,
        title = "无障碍服务",
        purpose = "读取当前前台应用与界面文本，用于记录使用时长、跳过开屏广告、识别支付结果页",
        deniedConsequence = "监控、广告跳过、自动记账三项功能全部失效",
        dataNote = "界面文本只在本机解析；不采集输入框内容，不上传页面原文",
        featureTitle = "前台监控",
    )

    // ── 安装时授予 ──

    val INTERNET = PermissionEntry(
        permissions = listOf(Manifest.permission.INTERNET),
        kind = Kind.INSTALL,
        title = "网络访问",
        purpose = "局域网互传、检查更新、可选的服务器备份",
        deniedConsequence = "无法互传与更新（系统权限，用户不可单独关闭）",
        dataNote = "事件上报默认关闭，需自行配置服务器地址才会外发",
    )

    val NOTE = PermissionEntry(
        permissions = listOf(Manifest.permission.QUERY_ALL_PACKAGES),
        kind = Kind.INSTALL,
        title = "应用列表",
        purpose = "识别前台应用名称、按包名匹配跳过规则",
        deniedConsequence = "无法把包名显示成应用名，规则匹配也会失效",
        dataNote = "只读包名与应用名，不读其他应用内的数据",
    )

    val WIFI_STATE = PermissionEntry(
        permissions = listOf(
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_MULTICAST_STATE,
            Manifest.permission.NEARBY_WIFI_DEVICES,
        ),
        kind = Kind.INSTALL,
        title = "Wi-Fi 与局域网",
        purpose = "局域网互传的设备发现与文件传输；判断网络环境是否变化以调整采点频率",
        deniedConsequence = "互传不可用，采点频率判断退化为固定间隔",
        dataNote = "只读 SSID 与连接状态，不回传任何网络信息",
    )

    /** 全部条目，顺序 = 面板展示顺序 = 申请顺序。 */
    val all: List<PermissionEntry> = listOf(
        ACCESSIBILITY,
        LOCATION,
        BACKGROUND_LOCATION,
        ACTIVITY_RECOGNITION,
        NOTIFICATIONS,
        PHONE_STATE,
        CAMERA,
        INTERNET,
        NOTE,
        WIFI_STATE,
    )

    /** 面板按功能分组时的分组顺序（null = 基础设施）。 */
    val featureGroups: List<String?> = listOf(
        "前台监控",
        "位置采集",
        "验证器",
        null,
    )

    /** 该系统版本上真正可申请的条目（过滤掉高版本才存在的权限）。 */
    fun applicable(sdkInt: Int): List<PermissionEntry> = all.filter { sdkInt >= it.minSdk }

    /** 单项是否已授予。 */
    fun isGranted(context: Context, entry: PermissionEntry): Boolean =
        entry.permissions.all { permission ->
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }

    /** 全部条目的授权状态，供面板逐条展示。 */
    fun statusOf(context: Context, sdkInt: Int): Map<PermissionEntry, Boolean> =
        applicable(sdkInt).associateWith { isGranted(context, it) }

    /**
     * 当前缺失、且这次可以申请的运行时权限名（特殊/安装权限不在其中：前者只能跳设置，后者已自动授予）。
     *
     * @param onlyTargets 只检查这几项（null = 全部）；设置页按行申请时用得到
     */
    fun missingPermissions(
        context: Context,
        sdkInt: Int,
        onlyTargets: List<PermissionEntry>? = null,
    ): List<String> {
        val targets = onlyTargets ?: applicable(sdkInt)
        return targets.filter { sdkInt >= it.minSdk }
            .filter { it.kind == Kind.RUNTIME }
            .filterNot { isGranted(context, it) }
            .flatMap { it.permissions }
    }

    /** 是否还有缺失的运行时可申请项（面板据此显示「补齐」入口）。 */
    fun hasMissing(context: Context, sdkInt: Int): Boolean = missingPermissions(context, sdkInt).isNotEmpty()
}
