---
name: devloop
description: 在 android-monitor 仓库里构建、跑测试、装真机、调试、过门禁、提交与发版时使用——gradle 命令与版本矩阵、debug-cli.sh 调试通道、check-docs/check-anchors/checkUiStyle/checkA11y 四条门禁、提交信息格式与每功能一提交、release.sh 发版与签名注入、ADB 红线（不用 force-stop / 不用 adb input 点界面）
---

# devloop：本仓库的开发闭环

> 一句话：改完 → 测试 → 出 APK → 装真机 → 过门禁 → 提交；装不上手机不跳过编译。

## 环境

| 项 | 值 |
|---|---|
| JDK | 25，`export JAVA_HOME=/opt/homebrew/opt/openjdk@25`（21 可回退，AGP 最低 17） |
| SDK | API 37，包名 `platforms;android-37.0`（`platforms;android-37` 不存在）；`ANDROID_HOME` 指向仓库内 `android-sdk/` |
| ADB | 全路径 `~/android-platform-tools/adb`；`adb devices` 显示 `device` 才可用 |
| 机型 | 小米 14（houji）HyperOS；开发者选项开 USB 调试 + USB 安装，通知栏选「文件传输」 |

版本矩阵（改 SDK/AGP/Kotlin 时同步）：compileSdk/targetSdk 37、minSdk 29、AGP 9.4.1、Gradle 9.8.2、Kotlin 2.4.21、Compose BOM 2026.09.00、Robolectric 4.17、Coroutines 1.11.0。

## 每次改动的闭环

```bash
./gradlew test && ./gradlew assembleDebug \
  && ~/android-platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

- 产物 `app/build/outputs/apk/debug/app-debug.apk`；多设备加 `-s <序列号>`。
- 手机没连：编译与测试不能跳，只跳安装。
- 常用：`./gradlew :app:test --tests "com.bsfeng.monitor.finance.*"`、`./gradlew clean`、`./gradlew :app:createDebugUnitTestCoverageReport`（报告 `app/build/reports/coverage/test/debug/index.html`）。
- 全量测试约 15–25 秒（`maxParallelForks = max(CPU/2, 2)`），失败只打堆栈。
- Robolectric 用例不计入 JaCoCo 覆盖率（沙箱 ClassLoader 绕过在线插桩），`FinanceDao` 等显示 0% 不代表没测；验收证据是「断言 + 回滚修复后用例必须变红」。

## 测试口径

- 只为核心业务逻辑写：落库与查询、金额统计、协议编解码、凭据与锁屏、状态机与门禁、迁移去重、算法参数。
- 展示层（视觉 / 布局 / 文案 / 焦点 / 动效 / 原型对齐 / 出图）不写单测，靠真机截图与审查清单。
- 每条用例都要能在实现坏掉时变红；断言常量等于常量、只导出数据的用例直接删。
- 测试失败不论是否本次引入都要修；修不了的记进 `docs/踩坑/`。

## 门禁（提交前全绿）

```bash
bash scripts/gate.sh            # 全量：6 道静态 + 单测 + 覆盖率 + lint（本地唯一入口）
bash scripts/gate.sh --static   # 只跑静态，秒级；改文档 / 脚本时用
```

- **本地就跑这一条**，别再逐条记：CI 为了缓存与并行拆成 step，但每个 step 的命令必须与 `scripts/gate.sh` 逐字一致。新增闸先加进 gate.sh，再加 CI step。
- 六道静态闸：`check-docs`（文档行数 ratchet / 死链 / 索引可达）、`check-anchors`（账本 ↔ testTag）、`check-prototype-rules`（原型新增 px 必须实现侧有 token 可用）、`check-size`（源文件 800 行 ratchet）、`check-ui-rules`（裸色值 / 字号 / 圆角 / 转场）、`check-a11y`（无障碍四条红线，ERROR 必须 0）。
- `check-docs` 的超限文档锁在 `LINE_BASELINE`，`check-size` 的超限文件锁在 `scripts/size-baseline.json`，**都只允许下降**：改到阈值内就把条目删掉落盘，不删脚本判红。
- 锚点三条硬判据：自增（代码有账本无）为 0；缺失全登记在 `scripts/anchor-retired.tsv`；清单无「已落地却还挂着」。testTag 写成字面量，复杂表达式静态求值不到会被判缺失。

## 装包与调试

```bash
scripts/debug-cli.sh unlock                 # 首次解锁调试层
scripts/debug-cli.sh state                  # 开关 / 定位权限 / 当日计数
scripts/debug-cli.sh open settings          # 直达设置页
scripts/debug-cli.sh seed day|stay|move|gap # 造数
scripts/debug-cli.sh reset all              # 清表；单类型写 reset LOCATION
scripts/debug-cli.sh dump 20 LOCATION       # 倒最近 20 条
scripts/debug-cli.sh db tables              # 取库优先走它，别 adb pull（WAL 主文件会拷坏）
scripts/debug-cli.sh db query "select type,count(*) c from records group by type"
```

回执在 logcat `DebugCmd`：`RESULT cmd=<n> ok=<bool> data=<json>`，脚本退出码 = ok；`Broadcast completed: result=0` 只代表投递成功。db 只放行单条 select/with，默认 50 行上限 200，单字段 500 字截断。

日志：`~/android-platform-tools/adb logcat -v time | grep -i "monitor\\|bsfeng"`；`-d -s DebugCmd` 看调试回执。

## 没有真机时用模拟器

`bash scripts/emulator.sh install`（起机 + 装包 + 补五道系统授权 + 解锁）→ `bash scripts/emulator.sh smoke`（六页截图 + 无障碍审计）。
验不了的项与判错陷阱见 [模拟器验证](docs/开发指南/模拟器验证.md)：传感器 / 门禁升级 / HyperOS 冻结只能真机。

## 红线

- **不用 `adb shell am force-stop`**：MIUI/HyperOS 会摘掉无障碍权限，`ui` 通道随之失效，只能手动机上重开。装新包用 `adb install -r`；唤起用 `adb shell am start -n com.bsfeng.monitor/.MainActivity`。
- **界面操作不走 `adb shell input` / monkey / keyevent**：伪造事件绕过真实链路、部分系统直接拦。看屏点击走 `scripts/debug-cli.sh ui ...`（App 内读无障碍节点树 + `performAction`），截图走 `scripts/debug-cli.sh shot`。
- 截图、屏幕原文、真实账目不进仓库；取证放 `.open-design/impl-notes/`。

## 提交

格式 `<type>: <中文描述>`，type 用小写：`feat` / `fix` / `docs` / `refactor` / `test` / `chore`。

- 一个可独立验证的改动一次提交，不攒批；每提交应可编译、可回滚。
- 提交前自查 `git status` + `git diff --cached`：过程截图、日志、临时脚本不入库。

## 发版

版本在 `version.properties`（`versionCode` 单调递增、`versionName` 语义化），构建时注入 `BuildConfig`。

```bash
scripts/release.sh 1.1.0     # 递增版本 → 提交 → 打 tag v1.1.0 → 推送
```

- GitHub Actions `Release` 用 Secrets 构建签名 APK、生成 `updates/version.json`、发 Release 并回写清单到 main。
- 签名材料只从 `local.properties`（`releaseStoreFile/Password/KeyAlias/KeyPassword`）或环境变量 / Secrets 注入；keystore 默认 `~/keystores/android-monitor-release.jks`，**必须自行备份**，丢了只能让用户卸载重装。
- 有 release 材料时 debug 与 release 同签名（可互相覆盖安装）；验证 `apksigner verify --print-certs` 的 SHA-256 一致。
- 私有更新源只进私有构建（`local.properties` 的 `updateBaseUrl/updateServer*`），公开仓库与公开 APK 不带服务器地址。
- 回滚：Release 里把旧版标 latest + 恢复旧 `version.json`；客户端按 `versionCode` 比较，强制回退需发更高 versionCode。

## 体积与依赖

- 零第三方业务依赖（Compose UI 除外）+ 算法白名单仅 zxing core（`totp/TotpQrDecoder.kt`）。
- Debug / Release 都开 R8（debug 因 debuggable 不混淆，shrink 生效）；干净包基线 19,211,897 B / 1295 项，增量重建应与之一致，`--rerun-tasks` 重出再判。
- 体积异常先查新增依赖与资源（图标、字体、AAR），再怀疑插桩：`classes*.dex` 里 `jacocoInit` 命中应为 0。
