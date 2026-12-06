---
name: ui-impl
description: 在 android-monitor 仓库改界面时使用——新增/改一屏、改样式或 token、改原型分片、对齐原型几何、过 checkUiStyle/checkA11y、锚点三处对账（原型 data-od-id ↔ anchor-ledger.tsv ↔ 代码 testTag）、无障碍四红线、动效与触觉唯一出口、UI 审查清单、真机截图验收
---

# ui-impl：改界面的闭环

> 一句话：**原型是唯一真相源**（`.open-design/08-prototype.html`，源码分片在 `.open-design/src/`）；先改原型再改代码，锚点三处对齐，门禁全绿才算完。

## 顺序

1. 改分片 → `node scripts/assemble-prototype.mjs`（产物入库，别手改 `08-prototype.html`）。
2. 原型拍板后落实现；新页面优先复用 `ui/components/` 基元与 `LocalDesignTokens.current`。
3. 锚点三处对账：原型 `data-od-id` ↔ `scripts/anchor-ledger.tsv` ↔ 代码 `Modifier.testTag()`，逐字一致。
4. 门禁 + 真机截图；审查清单逐条过。

## 原型分片

| 改什么 | 文件 |
|---|---|
| 某一屏 | `.open-design/src/screens/<屏>-<标题>.html` |
| 颜色 / 圆角 / 间距 / 字阶 | `.open-design/src/styles/10-tokens.html`（8 套浅色主题的 `:root`，无深色） |
| 公共组件 | `.open-design/src/styles/20-base.html` |
| 外壳 / 状态栏 / Tab | `.open-design/src/00-shell.html` |
| 屏切换 / 返回栈 / 图表逻辑 | `.open-design/src/99-app.js` |

分片三段用独占一行的 `<!--@od:style-->` / `<!--@od:section-->` / `<!--@od:end-->` 分隔；产物必须单文件（GitHub Pages、README 截图、odops verify 都只吃它）。

```bash
node scripts/assemble-prototype.mjs --check    # 分片与产物不一致则 exit 1（CI 同款）
odops verify .open-design/08-prototype.html --platform mobile
odops preview .open-design/08-prototype.html
```

## 页面语法（新屏默认照抄）

- 页头两种：Tab 页 = 副标题 + 28 大标题 + ≤2 个 44dp 圆形动作；Push 页 = 返回 + 17 居中标题 + 动作。
- 卡片三档：`.card` 18 圆角 16 内边距 / `.kpi` 12 圆角 12 内边距 / `.group` 18 圆角 0 内边距；同屏 ≤2 档，瓦片放卡外。
- 间距只取 4 / 8 / 12 / 16；大间距 20 / 24 / 32 / 48；2px 只做行内微距，3 / 5 / 6px 归到 4 或 8。
- 字号只取 12 / 14 / 17 / 21 / 28（图表轴标签 11 是唯一豁免）。
- 彩色三层：语义（danger/success/warn）、数据（chartSeq / chart1..16 / heatRamp）、身份（app-<slug>）；彩色文字用压暗档 `-ink` / `-text`，原色只做填充与图形；首屏至少一处数据色面积。

## 代码侧 token

- 色 → `LocalDesignTokens.current`（`MaterialTheme.colorScheme` 是历史入口）；字 → `MaterialTheme.typography.xxx`；间距 / 圆角 → `t.space1..4` / `t.radiusSm/Md/Lg/Pill`；触达 → `t.tapMin`（44dp）。
- `Color(0xFF…)` 只允许出现在 `ui/theme/`；字号不写裸 `sp`（9sp 类型角标已封装）、圆角不写裸 `dp`、间距不写裸标准值。
- 组件优先复用：`InsetGroupedCard/Section`、`IOSRow`、`SettingsRow`、`IOSNavigationBar`、`AppCard`、`AppDialog`、`BottomSheet`、`Chip/SegmentedControl`、`Badge`、`StateContainer/EmptyState/ErrorState`；弹窗不用 Material3 `AlertDialog`。

## 无障碍四红线（ERROR 0，无豁免）

1. 可读名：可见文本，或图标 `contentDescription = "返回"`。
2. 稳定标识：`Modifier.testTag("s22-send")`，锚点优先取账本里的 `sXX-*`。
3. 触达 ≥ `t.tapMin` 44dp（判据与 token 同源，曾按 48 判造成误报）。
4. 状态可读：`toggleable` / `selectable` / `stateDescription`。

纯装饰 `Icon` 用 `clearAndSetSemantics {}` 或 `// decorative` 注释；纯文本与不可交互元素不适用。

## 动效与触觉

- 档位 `FULL / NORMAL / REDUCED`：经 `rememberMotionTier()` 取；时长经 `MotionTier.scaleDuration(ms)` 或 `t.springOf(MotionToken.Xxx)`；系统动画缩放 = 0 强制 REDUCED；卡顿自动降档只降不升。
- 转场唯一入口 `foundation/Transitions.kt`（或 `AnimatedScreenOverlay`）；调用点不写裸 `slideInHorizontally()` / `fadeIn()`（门禁第 4 项）。
- 位移/透明度走绘制期：`Modifier.gpuSlideX { }`，不写 `Modifier.offset(animate*)`；`Path`/`Brush` 进 `drawWithCache` + `rememberDrawCache()`。
- 按压 `Modifier.pressFeedback(interaction)`，`interaction` 与 `clickable` 共用同一实例；`AppFab/Chip/AppSwitch` 已内置，外层别再叠缩放或 `pointerInput`。
- 触觉唯一出口 `view.performHaptic(HapticTone.X)`（LIGHT/MEDIUM/HEAVY/SUCCESS/WARNING/REJECT），三重闸门在内部；开关与按钮必带，转场滚动不带。

## 锚点对账

```bash
node scripts/check-anchors.mjs             # 自增与缺失两向差集
node scripts/check-anchors.mjs --strict    # 作废清单内也不许缺
```

三条硬判据：自增为 0；缺失全部登记在 `scripts/anchor-retired.tsv`（状态：作废 / 原型外壳 / 待实现 + 理由）；清单里没有「已落地却还挂着」。testTag 写成字面量或放进花括号体函数——表达式体函数只取证前 8 行。

## 交付前检查

```bash
node scripts/assemble-prototype.mjs --check
node scripts/check-anchors.mjs
./gradlew checkUiStyle checkA11y
./gradlew test assembleDebug
```

审查逐条：无裸色值 / 裸字号 / 裸间距 / 裸圆角；导航与列表用统一组件；可交互元素四红线齐全；动效走基元；图表三色角色不混（柱单色、环只描边、分类色跨主题不变）；每屏空/错/边缘/骨架五态；文案进 strings 资源。

## 设计事实去哪看

- 色板取值与 token 家族、组件 API：[设计规范](../docs/UI设计/设计规范.md)
- 页面组合五条：[页面语法](../docs/UI设计/页面语法.md)
- 动效 API 逐项：[动效与触觉基建](../docs/UI设计/动效与触觉基建.md)
- 无障碍判据与档位：[无障碍基线](../docs/UI设计/无障碍基线.md)
- 原型目录与组装细节：[原型维护](../docs/UI设计/原型维护.md)
- 原型 ↔ 实现差异：[对齐台账](../docs/UI设计/原型实现对齐台账.md)
