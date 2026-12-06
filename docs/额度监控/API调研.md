# 多 provider 额度监控 · API 调研

> 抓取 2026-10-23（来源为官方文档或官方端点实测）。标注 **[已验证]** / **[推测]**。

## 结论

四家里只有 Ollama 同时给余额、用量与按模型分组；DeepSeek 只有余额（用量走平台内部接口）；opencode-go 只有三窗口已用百分比、无明细；opendesign 无公开额度接口。

统一模型必须容下三种语义：**金额余额**（Ollama 内含 / 已购）、**百分比限额**（Ollama 旧版、opencode-go）、**多币种余额**（DeepSeek，金额是字符串）。客户端只需 `INTERNET`，全部 `Authorization: Bearer`。

## 能力矩阵

| provider | 余额 | 用量 | 额度语义 | 限流 | 首版 |
|---|---|---|---|---|---|
| Ollama | `GET /api/balance` | `GET /api/usage` | 内含 USD（oneOf）+ 已购 USD / 旧版百分比 | 10 次/分钟/用户，跨 Key 与设备共享 | ✅ |
| DeepSeek | `GET /user/balance` | 平台内部 `/api/v0/usage/by_api_key/*` | 多币种余额（CNY/USD，字符串）+ 按模型按小时用量 | 平台会话 token（非 API Key） | ✅ 余额 + 用量 |
| opencode-go | 无 | 百分比三窗口，无明细 | 套餐百分比 | 官方未公布 | ✅ 仅额度卡 |
| opendesign | 无 | 无 | 套餐 credits | — | 手动录入 |

## Ollama [已验证]

- 端点 `https://ollama.com/api/balance`、`/api/usage?range=24h|7d|30d&scope=self&group_by=model`。
- `included` 是 **oneOf 互斥**：新版 `balance_usd/allowance_usd/period{from,until}` 或旧版 `session/weekly{remaining_percent,resets_at}`，必须三态解析。
- 周期跟随订阅日（9-15 → 10-15，UTC，`until` 不含端点），不是自然月 1 号。
- `granularity` 由 range 决定：24h→hour（25 桶）、7d/30d→day（8 / 31 桶）；`partial=true` 只出现在当前桶。
- `groups` 最多 10 组 + `remainder`（第 11 名起合并）→ UI 必须补「其他」行，否则分组之和小于总量。
- 429 带 `Retry-After`（秒），错误体 `{"error":"..."}`；`group_by` 仅支持 `model`。
- 用量写入有延迟，**不能用 usage 反推余额**，余额以 `/api/balance` 为准。

## DeepSeek 余额 [已验证]

- `https://api.deepseek.com/user/balance` → `is_available` + `balance_infos[]{currency,total_balance,granted_balance,topped_up_balance}`。
- 金额是 **string**，必须 `BigDecimal`；多币种分行展示，**禁止跨币种相加**。
- 402 = 余额不足（比 `is_available` 快照可靠）；401 有两种响应体（网关纯文本 / 应用 JSON），要同时兼容。

## DeepSeek 平台内部接口（用量 / 花费）[已验证]

```
GET https://platform.deepseek.com/api/v0/usage/by_api_key/amount?start=<unix>&end=<unix>&tz=<秒偏移>
GET https://platform.deepseek.com/api/v0/usage/by_api_key/cost?start=<unix>&end=<unix>&tz=<秒偏移>
Authorization: Bearer <平台会话 token>   # 不是 sk- API Key
User-Agent: <任意非空>                     # 必需，缺了被 WAF 直接 429
```

- `amount` → `biz_data.{bucket, models[], series[{api_key, model, buckets[{time, usage{RESPONSE_TOKEN, REQUEST, PROMPT_CACHE_HIT_TOKEN, PROMPT_CACHE_MISS_TOKEN}}]}]}`；控制台两张图就是它的两种画法。
- `cost` → `biz_data.data[{currency, series[{model, buckets[{time, cost:"0.00"}]}]}]`，按币种分组、金额字符串。
- `bucket` 自动选：区间 ≤24h 为 3600 秒，更长 86400 秒；**区间上限 31 天**（32 天起 `biz_code:1 INVALID_PARAM`）。
- 错误恒为 HTTP 200，靠 body 判断：`40002` 缺 token、`40003` token 无效、`biz_code:1` 参数或范围非法；只带 cookie 不够。
- 风险：`/api/v0/` 是内部接口，无文档、无版本承诺；token 过期要用户重贴。

## opencode-go [已验证 401/403]

```
GET https://opencode.ai/zen/go/v1/usage
Authorization: Bearer sk-…   # Go API Key，与推理同一把
```

- `usage.rolling/.weekly/.monthly` 三窗口，`percent` = **已用比例**（不是余额、不是 token），`resetsAt` 为 RFC3339 UTC，`status=rate-limited` 表示窗口耗尽。
- **旧形态兼容**：`rollingUsage/weeklyUsage/monthlyUsage` + `usagePercent` + `resetInSec`（相对秒），解析同时认两套键名。
- 语义：额度按月美元定义，5h 窗口 = 月限额 20%、周 = 50%、月 = 100%；月周期跟随订阅日（28/29/31 天），接口只给 `resetsAt`。
- 口径相反：`percent` 是已用，Ollama `remaining_percent` 是剩余；App 内统一存剩余，转换在 provider 内做。
- 错误：无/错 key → `401 AuthError`；有 key 无订阅 → `403 EntitlementError`；其它路径 404（**没有余额接口**）。UA 不受限。
- 限流未验证，默认按 5 分钟起轮询（不套 Ollama 的 60 秒，避免撞未知限流后整块失败）。
- 降级：401 提示重贴 key、403 提示订阅缺失；三窗口任一缺失按窗口独立渲染，不整块报错。

## opendesign

- 推理网关 `amr-link.open-design.ai/v1` 不返回额度 [已验证]；控制台内部接口 `/api/v1/workspaces/{ws}/billing/coding-plan-usage` 要**浏览器会话令牌** + workspace id，字段 `windows[{durationSeconds,usedCredits,limitCredits,remainingCredits,resetsAt}]`，`10000 credits = $1` [结构推测]。
- 直连不可行（令牌会过期、要 workspace id、非公开接口）；首版降级顺序：手动录入（档位 + 剩余百分比，参与预警）→ 局域网互传旁路（Mac 端取数推到手机）→ 仅跳转控制台。

## 对客户端的约束

| 项 | 取值 | 依据 |
|---|---|---|
| Ollama 前台轮询 | 60 秒 | 10 次/分钟且跨设备共享 |
| Ollama 后台轮询 | ≥15 分钟 | 系统后台调度下限 + 共享配额 |
| 手动刷新节流 | ≥10 秒 | 防连点打爆配额 |
| 429 退避 | 读 `Retry-After` + ±20% 抖动；无头时指数退避 1→2→4s，上限 60s | — |
| 金额存储 | `BigDecimal` 或整数分 | DeepSeek 字符串、Ollama 小数美元 |
| 时间 | 全 UTC 存储，展示转本地；周期进度按毫秒差 | `until` 不含端点 |
