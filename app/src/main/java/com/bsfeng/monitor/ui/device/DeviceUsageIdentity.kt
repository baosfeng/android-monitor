package com.bsfeng.monitor.ui.device

// s29 设备使用：应用身份色的取色处（包名 → 压暗档 ink token）。
//
// 为什么彩色文字 / 色块必须走压暗档：原型 .s29-ico 是「色块 + 白字」，原色上白字最低只有
// 2.38:1（微信绿）过不了 4.5:1；--app-<slug>-ink 与 --chart-N-ink 是「原色 60% + 前景 40%」
// 的压暗档（见 docs/UI设计/设计规范.md），白字压上去才达标。图表填充仍用原色（chart-2 等）。
//
// 槽位怎么定见 device/AppIdentity.kt：品牌应用点对点，其余按包名稳定散列到 chart-1..16。

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.bsfeng.monitor.device.AppIdentities
import com.bsfeng.monitor.device.AppIdentity
import com.bsfeng.monitor.ui.components.AppIcon
import com.bsfeng.monitor.ui.theme.DesignTokens
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/**
 * 包名 → 身份色（压暗档）。
 *
 * 同一个包名在时长排行、流量排行、KPI 图例里拿到的是同一个颜色：身份色只由包名决定，
 * 不由行序或调用点决定（否则排序一变整片换色，读起来像换了一批应用）。
 */
internal fun DesignTokens.identityInk(packageName: String?): Color {
    val identity = AppIdentities.of(packageName)
    return when (identity) {
        AppIdentity.Wechat -> appWechatInk
        AppIdentity.Bili -> appBiliInk
        AppIdentity.Taobao -> appTaobaoInk
        AppIdentity.Amap -> appAmapInk
        AppIdentity.Zhihu -> appZhihuInk
        AppIdentity.Netease -> appNeteaseMusicInk
        AppIdentity.Alipay -> appAlipayInk
        AppIdentity.Jd -> appJdInk
        AppIdentity.Weibo -> appWeiboInk
        AppIdentity.Xhs -> appXhsInk
        AppIdentity.Douyin -> appDouyinInk
        else -> chartInk(identity.chartSlot)
    }
}

/** chart-N-ink 按下标取：槽位 1..16 与 token 一一对应，越界回落到第一档（不会发生，防御即可）。 */
private fun DesignTokens.chartInk(slot: Int): Color = when (slot) {
    1 -> chart1Ink
    2 -> chart2Ink
    3 -> chart3Ink
    4 -> chart4Ink
    5 -> chart5Ink
    6 -> chart6Ink
    7 -> chart7Ink
    8 -> chart8Ink
    9 -> chart9Ink
    10 -> chart10Ink
    11 -> chart11Ink
    12 -> chart12Ink
    13 -> chart13Ink
    14 -> chart14Ink
    15 -> chart15Ink
    else -> chart16Ink
}

/**
 * 应用图标块（原型 .s29-ico，24dp）。
 *
 * 真实图标取不到时用「身份色块 + 应用名首字」兜底；取得到也保留身份色作为兜底色，
 * 这样同一应用在任何时刻的颜色都不会跳。
 */
@Composable
internal fun DeviceAppIcon(packageName: String?, appName: String, modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    AppIcon(
        packageName = packageName,
        appName = appName,
        modifier = modifier,
        size = t.space6,
        plateColor = t.identityInk(packageName),
    )
}
