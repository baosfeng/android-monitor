---
name: pitfalls
description: android-monitor 里出现「功能不工作 / 没有日志 / 界面位置不对 / 装完组件空白 / 点击后跳到别的 App」等异常时使用——按症状先查崩溃留痕、进程冻结、无障碍取证副作用、根窗口包名、事件节流、Glance 截断、mock provider，含取证命令与判读依据
---

# pitfalls：症状 → 先查什么

> 一句话：**先分层定位（进程 → 取证副作用 → 窗口选择 → 规则/代码），再读业务逻辑。** 详情文档在 `docs/踩坑/`。

## 速判顺序

0. **先看有没有崩溃记录**：`adb shell run-as com.bsfeng.monitor cat files/crash/last.txt`，或 `scripts/debug-cli.sh state` 的 `lastCrash` 字段（时间 / 线程 / 异常类名）。有 → 按栈修，不必实时抓 logcat。常驻后台 App 崩了往往没有弹窗，只表现为「功能静默失效」。
1. `logcat | grep MonitorDebug` **一条都没有** → 进程级问题，别读业务代码。
2. 有日志但界面不对 → 取证动作本身有没有副作用（uiautomator / 悬浮窗）。
3. 日志命中但点错地方 → 窗口包名校验。
4. 以上都正常，才进规则、选择器、UI 代码。

## 后台 / 无障碍

| 症状 | 首查 | 处置 |
|---|---|---|
| 广告跳过与自动记账**同时**失效，日志全空 | `/proc/<pid>/stat` 的 utime/stime 5 秒内零增长 + `cgroup.freeze=1` | 拉起到前台；别信「服务已开启 / Bound」——冻结时两项仍正常。看门狗已记「上次监控中断」（3 分钟阈值） |
| 日志说浮窗弹了，截图却没有 | 同批日志里有没有 `uiautomator` 启动行 | `uiautomator dump` 会断开其它无障碍服务；**先截图再 dump**，浮窗是否存在看 `showSurfaceRobustly.*com.bsfeng.monitor` |
| 读不到目标 App 节点，读到的是别的 App 文案 | 日志里的窗口清单与「实际读到的文本」 | `rootInActiveWindow` ≠ 目标窗口；按包名从 `service.windows` 挑（`flagRetrieveInteractiveWindows` 已开） |
| 无障碍已开但重启后不工作 | 有没有执行过 `am force-stop` | MIUI 会自动摘掉无障碍权限；改用 `adb install -r` / `am start`，手动机上重开 |
| 覆盖安装后设置页显示「未开启」，几秒后自愈 | 三重判定是否生效 | `AccessibilityStatus.isEnabled` = 服务实例 || Settings.Secure || Manager（用 `FEEDBACK_ALL_MASK`） |
| 系统偶发 ANR，`Subject` 指向 WorkManager / 无关组件 | `dumpsys dropbox` 里的主线程栈 | 主线程遍历节点树是根因；读树加 800ms 预算、`CONTENT_CHANGED` 200ms 粗筛、页面切换不设闸 |

## 记账

| 症状 | 首查 | 处置 |
|---|---|---|
| 支付成功页完全不解析，日志像「没收到页面」 | 指纹页与成功页事件间隔（常见 402ms） | 节流只挡 `CONTENT_CHANGED`；`WINDOW_STATE_CHANGED` 永远放行并重置窗口 |
| 付款前页面就弹窗（未支付完成） | `isBillPage` 是否先过 `PRE_PAY_WORDS` | 「请验证指纹 / 立即支付 / 确认付款」等先挡掉 |
| 点保存后跳到支付宝 | `logcat | grep FATAL` | `LocalDate` 没有时刻字段，格式化 `HH:mm` 必崩；时刻取 `LocalDateTime`，并抽纯函数配测试 |
| 右下角「+」点了没反应 | 蓝色像素统计 + `content-desc="添加"` | FAB 别套 `windowInsetsBottomHeight(navigationBars)`；`align(BottomEnd)` 直接给 FAB |
| 抽屉贴屏幕顶端 | `BottomSheet` 的 modifier 落在哪 | 自研容器 modifier 必须作用在根节点（`AnimatedVisibility`），否则 `align` 这类 parentData 静默失效 |

## 小组件

| 症状 | 首查 | 处置 |
|---|---|---|
| 桌面列表里看不到组件 | `dumpsys appwidget \| grep bsfeng` 0 命中 | widget receiver 必须 `exported="true"`，intent-filter 只留 `APPWIDGET_UPDATE`；改完重装 |
| 只显示一半内容 / 档位永远 Tiny | `dumpsys appwidget` 的 minWidth/minHeight | 尺寸读 `AppWidgetOptions`（`LocalSize` 不可信）；info 按「格数×70−30」写；高度门槛 45dp |
| 装新版后整块空白 | `SessionWorker attempted restart but Session is not available` | 旧实例 session 失效，删掉重加；`am force-stop <launcher>` 无效 |
| 卡片里少了一行 | `Truncated Column container from N to 10` | Glance Column 直接子元素上限 10，把「一行 + 轨道」包进内层 Column |
| 系统大字体下数值整段消失 | `font_scale 1.3` 复现 | `fontScale >= 1.2` 切一行摘要；改回 100% 需重启进程才恢复 |

## 定位 / 调试

| 症状 | 首查 | 处置 |
|---|---|---|
| mock 坐标不驱动门禁 | 门禁证据只由 `LocationGateState.offer` 写入，SLEEPING 不采点 | adb 无法模拟走动；用真走、模拟器传感器或单测覆盖。**测完必须对称 `remove-test-provider network/gps`**，否则真实 provider 被顶替、后续定位全失败 |
| `adb shell input text` 填出汉字 | `ime list -s` 只有中文输入法 | `input keycombination KEYCODE_SHIFT_LEFT KEYCODE_SPACE` 切英文，先输 `abc` 探针 dump 确认 |
| 权限弹窗被当成广告点了 | `records` 里 `action like 'AD_SKIP%'` 的 `matched_text` | 窗口包名 ≠ 节点树包名；匹配前校验 `root.packageName`，不一致整棵放弃；`permissioncontroller` 进排除名单 |
| GKD 订阅真机下载失败 / 404 | 地址是否 `registry.npmmirror.com/<包>/latest/files/<包内路径>` | jsdelivr 真机不稳定；包内路径要真实存在。社区订阅无 LICENSE，不内置，只由用户添加 |

## 常见误判

- 「服务状态正常」不等于进程在跑：授权、Bound、`isRunning` 三项在冻结时都可能为真。
- 「日志成功」不等于功能生效：取证工具（uiautomator）、第三方悬浮窗都会改变被验证对象。
- ANR 的 `Subject` 只说明谁在等主线程，主线程栈最深的业务帧才是根因。
- `dumpsys appwidget` 有 `views=RemoteViews@...` 不等于内容完整（被截断的树照样存）。

## 详情

`docs/踩坑/README.md` 有全量清单；每篇含真机日志片段、判定命令与修复前后对比。
