#!/usr/bin/env bash
# 模拟器验证闭环：起机 → 装包 → 补齐运行时授权 → 六页巡检。
#
# 为什么需要：真机不在手边时，模拟器是唯一能验证「旋转不丢草稿 / 空态错态 / 退后台停轮询」的
# 环境。而把 App 跑起来要过五道系统配置（权限、无障碍、用量访问、调试解锁、屏幕方向），
# 每次手敲 6~8 条 adb 命令，漏一条就得到「功能不工作」的假故障：
#   - 漏 pm grant ACTIVITY_RECOGNITION → 计步器注册失败，定位门禁永远停在 SLEEPING；
#   - 漏 enabled_accessibility_services → ui dump / click 全部 ok=false reason=accessibility_off；
#   - 漏 unlock → dump / ui / seed 全部 need_confirm。
#
# 用法：
#   bash scripts/emulator.sh start [--avd <名>] [--window]   # 默认 headless，无 AVD 名时用 tokenverify
#   bash scripts/emulator.sh install                         # assembleDebug + 装包 + 授权 + 解锁
#   bash scripts/emulator.sh smoke                           # 六页巡检：截图 + 无障碍审计
#   bash scripts/emulator.sh rotate <0|1>                    # 0 竖屏 / 1 横屏（改的是系统设置，不是 adb input）
#   bash scripts/emulator.sh stop
#
# 产品与真机口径同 skill devloop：界面操作一律走 scripts/debug-cli.sh（不用 adb input tap）。
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1

export ANDROID_HOME="${ANDROID_HOME:-$PWD/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
EMULATOR="$ANDROID_HOME/emulator/emulator"
ADB="${ADB:-$HOME/android-platform-tools/adb}"
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
PKG="com.bsfeng.monitor"
A11Y="${PKG}/com.google.android.accessibility.selecttospeak.SelectToSpeakService"
LOG_DIR=".open-design/impl-notes/emu-logs"
SHOT_DIR=".open-design/impl-notes/emu-shots"

# 首次进入要补的运行时权限：运动识别（计步器）、通知、定位三档、相机（扫码）、电话状态。
PERMS=(
  android.permission.ACTIVITY_RECOGNITION
  android.permission.POST_NOTIFICATIONS
  android.permission.ACCESS_FINE_LOCATION
  android.permission.ACCESS_COARSE_LOCATION
  android.permission.ACCESS_BACKGROUND_LOCATION
  android.permission.CAMERA
  android.permission.READ_PHONE_STATE
)

log() { printf '[emulator] %s\n' "$*"; }
die() { printf '[emulator] %s\n' "$*" >&2; exit 1; }

device_up() { "$ADB" devices 2>/dev/null | grep -q "^$ANDROID_SERIAL[[:space:]]*device$"; }

wait_boot() {
  local i
  for i in $(seq 1 120); do
    if device_up && [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
      return 0
    fi
    sleep 2
  done
  return 1
}

cmd_start() {
  local avd="tokenverify" window=0
  while [ $# -gt 0 ]; do
    case "$1" in
      --avd) avd="${2:?--avd 需要名字}"; shift 2 ;;
      --window) window=1; shift ;;
      *) die "start 不认识的参数：$1" ;;
    esac
  done
  if device_up; then
    log "$ANDROID_SERIAL 已在运行，跳过启动"
    return 0
  fi
  [ -x "$EMULATOR" ] || die "找不到模拟器：$EMULATOR（先装 SDK emulator 组件）"
  mkdir -p "$LOG_DIR"
  local args=(-avd "$avd" -no-audio -no-boot-anim -no-snapshot -camera-back none -camera-front none)
  # headless 时 swiftshader 保证没有 GPU 也能画；有窗口时交给宿主机 GPU，交互更顺
  [ "$window" -eq 0 ] && args+=(-no-window -gpu swiftshader_indirect)
  # 中文全角括号紧跟在 $var 后面会被 bash 当成变量名的一部分（set -u 下直接 unbound variable），
  # 所以变量后一律用花括号界定。
  log "启动 ${avd}（headless=$((window == 0))）"
  nohup "$EMULATOR" "${args[@]}" >"$LOG_DIR/emulator.log" 2>&1 &
  wait_boot || die "等启动超时，看 $LOG_DIR/emulator.log"
  log "启动完成"
}

cmd_install() {
  device_up || die "没有设备：先 bash scripts/emulator.sh start"
  log "构建 debug 包"
  ./gradlew :app:assembleDebug --console=plain >"$LOG_DIR/assemble.log" 2>&1 \
    || die "构建失败，看 $LOG_DIR/assemble.log"
  "$ADB" install -r app/build/outputs/apk/debug/app-debug.apk | tail -1
  local p
  for p in "${PERMS[@]}"; do
    "$ADB" shell pm grant "$PKG" "$p" >/dev/null 2>&1
  done
  # 用量访问没有运行时弹窗，只能走 appops
  "$ADB" shell appops set "$PKG" GET_USAGE_STATS allow >/dev/null 2>&1
  # 无障碍：ui dump / click 的唯一通道，未启用时 debug-cli 一律 accessibility_off
  "$ADB" shell settings put secure enabled_accessibility_services "$A11Y" >/dev/null 2>&1
  "$ADB" shell settings put secure accessibility_enabled 1 >/dev/null 2>&1
  # 首启权限弹窗会挡在界面上，装完直接拉起（不用 force-stop：那会摘掉无障碍授权）
  "$ADB" shell am start -n "$PKG/.MainActivity" >/dev/null 2>&1
  sleep 3
  "$ADB" shell am force-stop com.google.android.permissioncontroller >/dev/null 2>&1
  sleep 1
  scripts/debug-cli.sh unlock | tail -1
  log "装包完成：权限已授、无障碍已启用、调试层已解锁"
}

cmd_rotate() {
  local rot="${1:?rotate 需要 0（竖屏）或 1（横屏）}"
  # 先关自动旋转再写固定方向，否则传感器会把方向改回去
  "$ADB" shell settings put system accelerometer_rotation 0 >/dev/null 2>&1
  "$ADB" shell settings put system user_rotation "$rot" >/dev/null 2>&1
  sleep 3
  log "已切到 $([ "$rot" = "1" ] && echo 横屏 || echo 竖屏)"
}

# 六页巡检：每页截图 + 无障碍审计。审计有缺口时 debug-cli 退出码为 1，这里汇总成一条结论。
cmd_smoke() {
  device_up || die "没有设备"
  mkdir -p "$SHOT_DIR"
  # 令牌 10 分钟就过期：巡检经常在装包很久之后跑，先续一次，
  # 否则 ui 系列全部 need_confirm（表现为「切不到页」，很容易被当成界面坏了）。
  if ! scripts/debug-cli.sh unlock >/dev/null 2>&1; then
    die "解锁调试层失败：确认装的是 debug 包且 App 在跑"
  fi
  local failed=0 tab
  # 上一轮可能停在二级页 / 整屏覆盖层（验证器、额度设置、规则管理……）：这些页面没有底部 Tab，
  # 直接点 Tab 会 not_found。先连按返回退干净，再用 open 把 App 拉回前台的一级页。
  # 单靠 open 不够：它只清设置子页，覆盖层由各自的关闭回调控制。
  local i
  for i in 1 2 3; do
    scripts/debug-cli.sh ui back >/dev/null 2>&1
    sleep 1
  done
  scripts/debug-cli.sh open overview >/dev/null 2>&1
  sleep 2
  # tag 一律用 ASCII（端上 UiTag.sanitize 会把非 ASCII 折成 _ 后 trim 空，中文 tag 全落到
  # 同一个 a11y-.json，报告互相覆盖）；点击仍按中文文案。
  local tag title
  for pair in "overview:概览" "live:实时" "ad:广告" "finance:记账" "quota:额度" "settings:设置"; do
    tag="${pair%%:*}"
    title="${pair##*:}"
    if ! out=$(scripts/debug-cli.sh ui click --es text "$title" 2>&1); then
      log "切不到「${title}」页：${out##*RESULT }"
      failed=$((failed + 1))
      continue
    fi
    sleep 2
    scripts/debug-cli.sh shot "smoke-${tag}" >/dev/null 2>&1
    if ! scripts/debug-cli.sh ui audit "smoke-${tag}" >/dev/null 2>&1; then
      log "无障碍缺口：${title}（报告 files/dsh-ui/a11y-smoke-${tag}.json）"
      failed=$((failed + 1))
    fi
  done
  cp /tmp/smoke-*.png "$SHOT_DIR"/ 2>/dev/null
  if [ "$failed" -eq 0 ]; then
    log "六页巡检通过：截图在 $SHOT_DIR"
    return 0
  fi
  log "六页巡检：$failed 页有无障碍缺口"
  return 1
}

cmd_stop() {
  "$ADB" emu kill >/dev/null 2>&1
  log "已请求关闭 $ANDROID_SERIAL"
}

case "${1:-}" in
  start)   shift; cmd_start "$@" ;;
  install) cmd_install ;;
  smoke)   cmd_smoke ;;
  rotate)  shift; cmd_rotate "$@" ;;
  stop)    cmd_stop ;;
  *) sed -n '2,/^set -uo/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
