// run-matrix.sh の出力ディレクトリ（threads・font・real・rss 段）を読み、反復の中央値を Markdown の表にする。
//   node summarize-matrix.js <出力ディレクトリ>
// :core は RESULT 行（mean / p50 / alloc）。Chrome との比は pair 段の pair.md（CompareRunMain summary。組ごとの比。計画書 BX-331）で見る。
// 以前ここで出していた Chrome との比（並列のタスクの時間の和と :core の経過時間の比）は区間が違うので消した。
const fs = require('fs'), path = require('path');
const dir = process.argv[2];
if (!dir) { console.error('usage: node summarize-matrix.js <dir>'); process.exit(2); }
const med = a => { const s = [...a].sort((x, y) => x - y); return s.length ? s[s.length >> 1] : NaN; };
const range = a => a.length ? `${Math.min(...a).toFixed(a[0] < 1 ? 3 : 2)}–${Math.max(...a).toFixed(a[0] < 1 ? 3 : 2)}` : '';
const f = v => !isFinite(v) ? '—' : v < 0.01 ? v.toFixed(4) : v < 1 ? v.toFixed(3) : v.toFixed(2);

function readFine(file) {
  const rows = new Map();
  if (!fs.existsSync(file)) return rows;
  for (const line of fs.readFileSync(file, 'utf8').split('\n')) {
    const m = line.match(/^\[(.*?)\] RESULT scenario=(\S+) doc=(\S+) backend=(\S+) frames=(\d+) drawn=(\d+) mean=([\d.]+) p50=([\d.]+) .* alloc=([\d.]+) KB/);
    if (!m) continue;
    const tag = m[1].replace(/rep=\d+\s*/, '');
    const key = [m[3], m[2], m[4], tag].join('|');
    if (!rows.has(key)) rows.set(key, { doc: m[3], scen: m[2], be: m[4], tag, mean: [], p50: [], alloc: [], drawn: [] });
    const r = rows.get(key);
    r.mean.push(+m[7]); r.p50.push(+m[8]); r.alloc.push(+m[9]); r.drawn.push(+m[6]);
  }
  return rows;
}

// ---- BX-117 ----
const th = readFine(path.join(dir, 'threads.log'));
if (th.size) {
  console.log('## BX-117: ワーカー数ごとの fontsize（GL・内蔵の簡易書体・' + [...th.values()][0].mean.length + ' 回の中央値）\n');
  console.log('| 文書 | ワーカー | mean ms（範囲） | p50 ms | 確保 KB/フレーム | 144Hz（6.94 ms） |');
  console.log('| :-- | :--: | :--: | :--: | :--: | :--: |');
  for (const r of th.values()) {
    const m = med(r.mean);
    console.log(`| ${r.doc} | ${r.tag.replace('threads=', '')} | ${f(m)}（${range(r.mean)}） | ${f(med(r.p50))} | ${med(r.alloc).toFixed(0)} | ${m <= 6.94 ? '✅' : '❌'} |`);
  }
  console.log();
}

// ---- BX-116 ----
const fo = readFine(path.join(dir, 'font.log'));
if (fo.size) {
  console.log('## BX-116: 内蔵の簡易書体と実書体の :core の差（' + [...fo.values()][0].mean.length + ' 回の中央値）\n');
  console.log('| 文書 | シナリオ | 簡易書体 mean | 実書体 mean（p50・確保 KB） | 実書体 / 簡易書体 |');
  console.log('| :-- | :-- | :--: | :--: | :--: |');
  const keys = new Set([...fo.values()].map(r => [r.doc, r.scen, r.be].join('|')));
  for (const k of keys) {
    const [doc, scen, be] = k.split('|');
    const fb = [...fo.values()].find(r => r.doc === doc && r.scen === scen && r.be === be && r.tag === 'font=fallback');
    const rf = [...fo.values()].find(r => r.doc === doc && r.scen === scen && r.be === be && r.tag !== 'font=fallback');
    const a = fb ? med(fb.mean) : NaN, b = rf ? med(rf.mean) : NaN;
    const noop = rf && med(rf.drawn) === 0 ? '（描画なし）' : '';
    console.log(`| ${doc} | ${scen}（${be}） | ${f(a)} | ${f(b)}（${rf ? f(med(rf.p50)) : '—'}・${rf ? med(rf.alloc).toFixed(1) : '—'}）${noop} | ${isFinite(b / a) ? (b / a).toFixed(2) + 'x' : '—'} |`);
  }
  console.log();
}

// ---- BX-089 ----
const re = readFine(path.join(dir, 'real.log'));
if (re.size) {
  console.log('## BX-089: 実文書（GL・実書体・' + [...re.values()][0].mean.length + ' 回の中央値）\n');
  console.log('| 文書 | シナリオ | :core mean ms（範囲） | p50 ms | 確保 KB/フレーム | 描いたフレーム | 144Hz |');
  console.log('| :-- | :-- | :--: | :--: | :--: | :--: | :--: |');
  for (const r of re.values()) {
    const m = med(r.mean), drawn = med(r.drawn);
    console.log(`| ${r.doc} | ${r.scen} | ${f(m)}（${range(r.mean)}） | ${f(med(r.p50))} | ${med(r.alloc).toFixed(1)} | ${drawn === 0 ? '0（変化なし）' : drawn} | ${m <= 6.94 ? '✅' : '❌'} |`);
  }
  console.log();
}

// ---- rss.js（プロセスのメモリ。決定 BG の ④）----
const rssFile = path.join(dir, 'rss.log');
if (fs.existsSync(rssFile)) {
  const rows = new Map();
  for (const line of fs.readFileSync(rssFile, 'utf8').split('\n')) {
    if (!line.startsWith('{')) continue;
    const o = JSON.parse(line);
    if (!rows.has(o.doc)) rows.set(o.doc, { core: [], chrome: [] });
    rows.get(o.doc)[o.side].push(o);
  }
  const m = (a, k) => med(a.map(o => o[k]));
  const n = [...rows.values()][0];
  console.log('## プロセスのメモリ（rss.js。:core は JVM の 1 プロセス、Chrome は全プロセスの合計。' + (n ? n.core.length : 0) + ' 回の中央値 MB）\n');
  console.log('| 文書 | :core 固有の WS（WS・コミット・ヒープ） | Chrome 固有の WS（WS・コミット・プロセス数） | 比（固有の WS） | 比（WS） |');
  console.log('| :-- | :--: | :--: | :--: | :--: |');
  for (const [doc, r] of rows) {
    const cp = m(r.core, 'privateWsMB'), hp = m(r.chrome, 'privateWsMB'), cw = m(r.core, 'workingSetMB'), hw = m(r.chrome, 'workingSetMB');
    console.log(`| ${doc} | ${f(cp)}（${f(cw)}・${f(m(r.core, 'privateBytesMB'))}・${f(m(r.core, 'heapUsedMB'))}） | ${f(hp)}（${f(hw)}・${f(m(r.chrome, 'privateBytesMB'))}・${m(r.chrome, 'procs')}） | ${(cp / hp).toFixed(2)}x | ${(cw / hw).toFixed(2)}x |`);
  }
  console.log();
}
