#!/usr/bin/env bash
# 全量门禁的唯一入口：本地跑的就是 CI 跑的那一组命令。
#
# 为什么需要：门禁命令散在 devloop 的「4 条」、CI 的 7 个 step、build.gradle 的 3 个
# preBuild 任务里，三处口径已经漂移（devloop 少列 prototype-rules / coverage / lint，
# 也没有行数门禁）。新加一道闸时最容易被漏掉的就是本地那一份，于是「本地绿、CI 红」。
#
# 用法：
#   bash scripts/gate.sh            # 全量：静态 6 道 + 单测 + 覆盖率 + lint
#   bash scripts/gate.sh --static   # 只跑静态（秒级，改文档/脚本时用）
#
# CI 仍分 step 跑（缓存与并行需要分步），但每一 step 的命令必须与这里逐字一致；
# 加闸顺序：先在本文件加，再在 .github/workflows/android-ci.yml 加同名 step。

set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

# JDK 25：不设时用本机 Homebrew 路径兜底（与 devloop 一致）
if [ -z "${JAVA_HOME:-}" ] && [ -d /opt/homebrew/opt/openjdk@25 ]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@25
fi

STATIC_ONLY=0
[ "${1:-}" = "--static" ] && STATIC_ONLY=1

PASSED=()
FAILED=()
step() {
  local name="$1"; shift
  echo ""
  echo "──────── $name ────────"
  if "$@"; then
    PASSED+=("$name")
  else
    FAILED+=("$name")
  fi
}

# ── 静态（秒级，不需要 JDK / SDK）──
step "doc 文档（行数/死链/索引）"       node scripts/check-docs.mjs
step "anchor 锚点账本 ↔ testTag"       node scripts/check-anchors.mjs
step "proto 原型规则"                  node scripts/check-prototype-rules.mjs
step "size 源文件行数（800 ratchet）"  node scripts/check-size.mjs
step "ui 裸色值/字号/圆角/转场"          bash scripts/check-ui-rules.sh
step "a11y 无障碍四条红线"             bash scripts/check-a11y.sh

if [ "$STATIC_ONLY" -eq 0 ]; then
  # ── 动态（需要 JDK 25 + Android SDK）──
  step "test 单测（app + domain）"        ./gradlew test
  step "coverage 生成报告"                ./gradlew :app:coverageReport :domain:jacocoTestReport
  step "coverage 阈值判定"                bash scripts/check-coverage.sh
  step "lint Android lint（零 error/warning）" ./gradlew :app:lintDebug
fi

echo ""
echo "──────── 汇总 ────────"
for s in "${PASSED[@]:-}"; do [ -n "$s" ] && echo "  PASS  $s"; done
for s in "${FAILED[@]:-}"; do [ -n "$s" ] && echo "  FAIL  $s"; done
echo ""
if [ "${#FAILED[@]}" -eq 0 ]; then
  echo "门禁全绿（${#PASSED[@]} 项）"
  exit 0
fi
echo "门禁未过（${#FAILED[@]} 项失败）：先修上面的 FAIL，别用 --no-verify 绕过。"
exit 1
