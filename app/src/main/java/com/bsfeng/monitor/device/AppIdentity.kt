package com.bsfeng.monitor.device

// s29 设备使用：应用身份色槽位（包名 → 一个**稳定的**颜色身份）。
//
// 为什么要有它：排行行左侧是「应用图标 + 名称」，取不到真实图标时用「身份色块 + 首字」兜底；
// 同一个应用在时长排行与流量排行里必须是同一个颜色，否则用户读不出「这是同一个 App」。
//
// 为什么不是随机 / 按行序取色：按行序会在排序变化时整片换色，读起来像换了一批应用；
// 这里按包名做稳定散列，同一个包名永远落在同一格。
//
// 槽位只有两类：
//   ① 原型已经给了品牌压暗档的应用（--app-<slug>-ink），按包名点对点映射；
//   ② 其余应用按 chart-N-ink 循环（N = 1..16，见 DeviceUsageIdentity.kt 的取色处）。

/**
 * 应用身份色槽位。
 *
 * [Branded] 的 11 个槽位与原型 `--app-<slug>-ink` 一一对应；[Chart] 的 16 个槽位对应
 * `--chart-N-ink`。枚举顺序即取值顺序，[AppIdentities.of] 按下标算 chart 槽位。
 */
enum class AppIdentity {
    Wechat,
    Bili,
    Taobao,
    Amap,
    Zhihu,
    Netease,
    Alipay,
    Jd,
    Weibo,
    Xhs,
    Douyin,
    Chart1,
    Chart2,
    Chart3,
    Chart4,
    Chart5,
    Chart6,
    Chart7,
    Chart8,
    Chart9,
    Chart10,
    Chart11,
    Chart12,
    Chart13,
    Chart14,
    Chart15,
    Chart16,
    ;

    /** 品牌专属槽位（true）还是 chart 色板循环（false）。 */
    val isBrand: Boolean get() = ordinal < BRANDED_COUNT

    /** chart 槽位序号 1..16；品牌槽位为 0（调用方按 [isBrand] 分流）。 */
    val chartSlot: Int get() = if (isBrand) 0 else ordinal - BRANDED_COUNT + 1

    companion object {
        /** 品牌槽位数（= 原型 `--app-*-ink` 的条数）。 */
        const val BRANDED_COUNT = 11

        /** chart 槽位数（= chart-1..chart-16）。 */
        const val CHART_SLOTS = 16
    }
}

/** 包名 → 身份槽位（纯函数，无 Android 依赖）。 */
object AppIdentities {

    /** 与原型 `.s29-ico[data-app='…']` 逐条对应的包名。 */
    private val BY_PACKAGE: Map<String, AppIdentity> = mapOf(
        "com.tencent.mm" to AppIdentity.Wechat,
        "tv.danmaku.bili" to AppIdentity.Bili,
        "com.taobao.taobao" to AppIdentity.Taobao,
        "com.autonavi.minimap" to AppIdentity.Amap,
        "com.zhihu.android" to AppIdentity.Zhihu,
        "com.netease.cloudmusic" to AppIdentity.Netease,
        "com.eg.android.AlipayGphone" to AppIdentity.Alipay,
        "com.jingdong.app.mall" to AppIdentity.Jd,
        "com.sina.weibo" to AppIdentity.Weibo,
        "com.xingin.xhs" to AppIdentity.Xhs,
        "com.ss.android.ugc.aweme" to AppIdentity.Douyin,
    )

    /** 品牌应用走专属槽位，其余按包名散列到 chart 色板；null / 空包名同样落到 chart 色板。 */
    fun of(packageName: String?): AppIdentity {
        val pkg = packageName.orEmpty()
        BY_PACKAGE[pkg]?.let { return it }
        // String.hashCode 是规范定义的（同一内容在任何 JVM 上结果一致），可以当稳定键；
        // 先做一次 xor 高位混洗，避免 com.a1 / com.b1 这类只差低位的包名扎堆在同一格。
        val mixed = pkg.hashCode() xor (pkg.hashCode() ushr 16)
        val slot = (mixed and Int.MAX_VALUE) % AppIdentity.CHART_SLOTS
        return AppIdentity.entries[AppIdentity.BRANDED_COUNT + slot]
    }
}
