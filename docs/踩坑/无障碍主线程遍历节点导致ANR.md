# 无障碍主线程遍历节点导致 ANR

## 症状

用户反馈「App 卡死，被系统杀掉了」。系统侧证据：

```bash
adb -s $S shell "dumpsys dropbox --print | grep -n 'data_app_anr' | tail -5"
adb -s $S logcat -d -b events | grep -E 'am_anr|am_kill'
```

- `am_anr  No response to onStartJob for ...SystemJobService`
- 紧接着 `am_kill  user request after error`（系统弹「应用无响应」后被结束）
- `Package: com.bsfeng.monitor v7 (1.6.0)`

## 根因

`Subject` 指向 WorkManager 的 `onStartJob` 超时，但**那是受害者不是凶手**：主线程栈才是答案。

```
"main" prio=5 tid=1 TimedWaiting
  at AccessibilityInteractionClient.waitForResultTimedLocked
  at AccessibilityNodeInfo.getChild
  at NodeTextCollector.collect(NodeTextCollector.kt:59)
  at AutoBookEngine.onAccessibilityEvent(AutoBookEngine.kt:165)
```

两个成因叠加：

1. **每个 `getChild()` 都是一次跨进程调用**，等待上限 5 秒；600 个节点的树能把主线程钉住十几秒。节点数上限挡不住「跨进程慢」。
2. **读树发生在去重之前**：`TYPE_WINDOW_CONTENT_CHANGED` 是系统每 100ms 一批地投递，旧顺序是「先整树读、再算指纹去重」，于是同一页面每秒读十几次全树。

主线程被占住时，`SystemJobService.onStartJob`（WorkManager 的 Glance 小组件刷新）等不到主线程，8 秒后判超时 → ANR。所以 ANR 的 `Subject` 会指向一个**跟根因无关**的组件。

## 修法

| 位置 | 做法 |
|---|---|
| `NodeTextCollector.collect` | 加毫秒级时间预算 `BUDGET_MS`（默认 800ms），节点数与子节点循环都检查；到点带着已有文本返回。少几个节点只影响字段识别率 |
| `AutoBookEngine.onAccessibilityEvent` | **读树前**先按 `COLLECT_MIN_INTERVAL_MS`（200ms）粗筛内容变化事件；页面切换事件不设闸 |

200ms 的取值：支付页「渲染完成到可读」实测约 940ms，200ms 的闸不会错过那一刻，又把读树压到最多 5 次/秒。

## 判读要点

- **别被 ANR 的 `Subject` 带偏**：它只说明「谁在等主线程」，主线程栈里最深的那个业务帧才是根因。
- **`dumpsys dropbox` 比 `logcat` 可靠**：ANR 全文在 dropbox 里（`data_app_anr`）；`/data/anr/*` 通常没有读权限。
- **WorkManager 线程空闲是重要反证**：`WM.task-*` 全部 park 在 `LinkedBlockingQueue.take`，说明 job 根本没拿到 CPU，问题不在 Worker 实现里。

## 后果与取舍

预算到点会丢弃尾部节点。代价可接受：支付页关键字段（金额 / 商户 / 成功文案）通常在树的浅层，而 ANR 会让整机卡死、进程被杀、必须重开无障碍服务。
