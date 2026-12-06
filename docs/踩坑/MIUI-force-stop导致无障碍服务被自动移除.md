# 踩坑：MIUI/HyperOS 上 force-stop 导致无障碍服务被自动移除

## 一句话结论

`adb shell am force-stop` 强制停止应用后，MIUI/HyperOS 的安全机制会把本应用的无障碍服务**从已启用列表中自动移除**；重启应用不恢复，必须用户手动重新开启。

## 触发条件

| 操作 | 命令 | 风险 |
|---|---|---|
| 强制停止应用 | `adb shell am force-stop com.bsfeng.monitor` | ⚠️ 高 — 必定触发 |
| 直接改 settings 数据库 | `adb shell settings put secure enabled_accessibility_services ...` | ⚠️ 中 — 可能被 VirusScanJobService 回滚 |
| 开发者选项里强制停止 | 设置 → 应用管理 → 强制停止 | ⚠️ 高 — 必定触发 |
| 卸载应用 | `adb uninstall` | ⚠️ 正常 — 卸载后服务当然会消失 |

## 根本原因

无障碍服务进程**非正常 `unbind`**（被强杀而非主动停服）时，MIUI/HyperOS 的 `VirusScanJobService` 与 servicetracker 判定该应用不可信，把条目从 `enabled_accessibility_services` 中回收。标准 Android 上 `force-stop` 不会移除无障碍服务，这是 MIUI 的额外安全设计。

## 日志特征

```log
vendor.qti.hardware.servicetrackeraidl-service: destroyService is called for service : 
  com.bsfeng.monitor/.service.MonitorAccessibilityService
VirusScanJobService: onChanged: [...com.bsfeng.monitor/.service.MonitorAccessibilityService]
settings get secure enabled_accessibility_services   # 输出中已无本服务
```

## 替代方案（推荐）

**不用 `adb shell am force-stop` 重启应用。**

| 场景 | 正确做法 |
|---|---|
| 安装新版 APK | `adb install -r app-debug.apk`（覆盖安装会自己处理进程切换） |
| 仅重启应用 | `adb shell am start -n com.bsfeng.monitor/.MainActivity`（唤醒前台即可） |
| 更新后重置状态 | 覆盖安装自然重启即可，不手动 force-stop |

开发时一条命令跑完（无需 force-stop）：

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25 && ./gradlew test && ./gradlew assembleDebug && ~/Downloads/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 服务已被移除后的手动恢复

1. 设置 → 辅助功能 → 已安装的服务
2. 找到「行为记录（Monitor）」
3. 打开无障碍服务开关
4. 确认对话框点「确定」

## 验证

```bash
~/Downloads/platform-tools/adb shell settings get secure enabled_accessibility_services
~/Downloads/platform-tools/adb shell dumpsys accessibility | grep -A 5 "com.bsfeng.monitor/.service.MonitorAccessibilityService"
~/Downloads/platform-tools/adb logcat -v time | grep "MonitorService"   # 有事件处理日志即正常
```

相关文件：`app/src/main/java/com/bsfeng/monitor/service/MonitorAccessibilityService.kt` · ADB 调试流程见 skill `devloop` · 后台服务见 [概述](../后台服务/概述.md)
