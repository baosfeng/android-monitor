#!/usr/bin/env node
// 源文件行数门禁：单文件 > 800 行必须在基线里，且**只允许下降**。
//
// 为什么需要它：质量基线/代码规范写了「单文件别太大」，但全仓没有任何校验 ——
// quality-gates 的第 5 项（模块大小）在本仓从未有证据，最大文件已到 1356 行。
// 800 行是团队口径：按 1000 行以内拆、不为了 200 行硬拆，留出 20% 余量给格式化与注释。
//
// 规则（与 check-docs 同一套 ratchet 语义）：
//   1. > 800 行且不在基线 → 判红（新债不进基线）；
//   2. 在基线但当前行数 > 基线值 → 判红（只许下降）；
//   3. 已 ≤ 800 行却还挂在基线里 → 判红（提醒删条目，避免永久豁免）。
//
// 扫描范围：git 跟踪的 app/src、domain/src 下的 *.kt（含测试与 debug 源集）。
// 用法：
//   node scripts/check-size.mjs              # 判红即 exit 1
//   node scripts/check-size.mjs --json       # 机器可读
//   node scripts/check-size.mjs --update     # 按当前实测重写基线（只用于初始化/收缩）
//   node scripts/check-size.mjs --self-test  # 用内联 fixture 校验三条判据

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const LINE_LIMIT = 800;
const BASELINE_FILE = path.join(ROOT, 'scripts', 'size-baseline.json');
const SCAN_PREFIXES = ['app/src/', 'domain/src/'];

const args = new Set(process.argv.slice(2));

function listSources() {
  const out = execFileSync('git', ['ls-files', '-z', '*.kt'], { cwd: ROOT, encoding: 'utf8' });
  return out
    .split('\0')
    .filter(Boolean)
    .filter((f) => SCAN_PREFIXES.some((p) => f.startsWith(p)));
}

function lineCount(text) {
  return text.split('\n').length - (text.endsWith('\n') ? 1 : 0);
}

function readBaseline() {
  if (!fs.existsSync(BASELINE_FILE)) return {};
  return JSON.parse(fs.readFileSync(BASELINE_FILE, 'utf8'));
}

/** 纯判定：新超限 / 超基线 / 基线僵尸。fixture 直接喂这个函数。 */
function judge(files, baseline, limit = LINE_LIMIT) {
  const over = [];
  const stale = [];
  for (const { rel, lines } of files) {
    const base = baseline[rel];
    if (lines > limit) {
      if (base === undefined) over.push({ rel, lines, base: null });
      else if (lines > base) over.push({ rel, lines, base });
    } else if (base !== undefined) {
      stale.push({ rel, lines, base });
    }
  }
  return { over, stale };
}

function main() {
  const rels = listSources();
  const files = rels.map((rel) => ({
    rel,
    lines: lineCount(fs.readFileSync(path.join(ROOT, rel), 'utf8')),
  }));
  const baseline = readBaseline();

  if (args.has('--update')) {
    const next = {};
    for (const f of files) if (f.lines > LINE_LIMIT) next[f.rel] = f.lines;
    fs.writeFileSync(BASELINE_FILE, JSON.stringify(next, null, 2) + '\n');
    console.log('已写入基线 ' + Object.keys(next).length + ' 条：' + path.relative(ROOT, BASELINE_FILE));
    return 0;
  }

  const { over, stale } = judge(files, baseline);
  const failed = over.length + stale.length;

  if (args.has('--json')) {
    console.log(JSON.stringify({ limit: LINE_LIMIT, files: files.length, over, stale }, null, 2));
    process.exit(failed === 0 ? 0 : 1);
  }

  const overLimit = files.filter((f) => f.lines > LINE_LIMIT).length;
  console.log('=== 源文件行数门禁 ===');
  console.log('文件 ' + files.length + ' 个 | 超 ' + LINE_LIMIT + ' 行 ' + overLimit + ' 个（基线内 ' + Object.keys(baseline).length + ' 条）');
  console.log('');

  if (over.length) {
    console.log('❌ 超基线（只允许下降：先拆文件，或把拆出的部分放进新文件）：');
    over.forEach(({ rel, lines, base }) => {
      console.log('   ' + rel + '：' + lines + ' 行' + (base === null ? '（新超限，不进基线）' : '（基线 ' + base + ' 行）'));
    });
    console.log('');
  }
  if (stale.length) {
    console.log('❌ 基线已过期（这些文件已 ≤' + LINE_LIMIT + ' 行，请从基线删掉）：');
    stale.forEach(({ rel, lines, base }) => console.log('   ' + rel + '：' + lines + ' 行（基线 ' + base + '）'));
    console.log('');
  }
  if (failed === 0) {
    console.log('结果：PASS（无新增超限、存量未上涨、基线无僵尸）');
    process.exit(0);
  }
  console.log('结果：FAIL（' + failed + ' 处，见上）');
  process.exit(1);
}

// ── 自测：判据本身（--self-test）────────────────────────────────────────
function selfTest() {
  const cases = [];
  const f = (rel, lines) => ({ rel, lines });
  const base = { 'app/src/Big.kt': 900 };

  let r = judge([f('app/src/New.kt', 801)], base);
  cases.push(['新超限且不在基线 → 判红', r.over.length === 1 && r.over[0].base === null]);

  r = judge([f('app/src/Big.kt', 901)], base);
  cases.push(['比基线多 1 行 → 判红', r.over.length === 1 && r.over[0].base === 900]);

  r = judge([f('app/src/Big.kt', 890)], base);
  cases.push(['在基线内下降 → 判红 0 条', r.over.length === 0 && r.stale.length === 0]);

  r = judge([f('app/src/Big.kt', 800)], base);
  cases.push(['修到 800 行但基线未删 → 判红', r.stale.length === 1]);

  r = judge([f('app/src/Ok.kt', 800)], base);
  cases.push(['恰好 800 行 → 不判红', r.over.length === 0 && r.stale.length === 0]);

  cases.push(['行数口径（末尾无换行）', lineCount('a\nb') === 2 && lineCount('a\nb\n') === 2]);

  let failed = 0;
  console.log('行数门禁自测');
  console.log('');
  for (const [name, ok] of cases) {
    if (ok) console.log('  PASS ' + name);
    else { console.log('  FAIL ' + name); failed = 1; }
  }
  console.log('');
  if (failed === 0) {
    console.log('自测结果：PASS（新超限 / 超基线 / 基线僵尸 / 行数口径 四条判据成立）');
    return 0;
  }
  console.log('自测结果：FAIL（判据与 fixture 期望不符）');
  return 1;
}

if (args.has('--self-test')) {
  process.exit(selfTest());
}

process.exit(main());
