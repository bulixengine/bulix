// 方式ごとの再生の決定性（論文の Table 2 の瞳孔の頁の版）。
// 瞳孔の頁・評価の台本（200 ms 目に乗る・700 ms 光を押す・2000 ms ホイール、0〜2500 ms・50 ms 刻み・51 標本）を、
// 1 つの方式で P 本並列 × L 回流し、項目（瞳孔・開き・目の向き・瞼・スクロール・Date・performance.now・画素）ごとに
// 回の間で食い違った標本の数と、状態・画素の軌跡がいくつに分かれたかを 1 行の JSON で出す。
//   node matrix.js <realtime|fakeclock|virtual|beginframe|seek> <P> <L> [版=base]
// P=1 が無負荷。各回の全標本は OUT（既定 ./resolve-out）に matrix-<方式>-<P>x<L>-<組>.dump で残す。
const cp = require('child_process'), fs = require('fs'), path = require('path');
const [mode, P = '1', L = '5', variant = 'base'] = process.argv.slice(2);
const OUT = process.env.OUT || path.join(__dirname, 'resolve-out');
fs.mkdirSync(OUT, { recursive: true });
const CHS = path.join(__dirname, 'chs/chrome-headless-shell/win64-158.0.8127.89/chrome-headless-shell-win64/chrome-headless-shell.exe');
const extra = mode.startsWith('beginframe') ? [CHS, '--deterministic-mode'] : [];
const TIMEOUT_MS = +(process.env.BATCH_TIMEOUT_MS || 600000);

function batch(i) {
  const dump = path.join(OUT, `matrix-${mode}-${P}x${L}-${variant.replace('+', 'p')}-${i}.dump`);
  try { fs.unlinkSync(dump); } catch (e) {}
  return new Promise((res) => {
    const env = { ...process.env, PAGE: 'pupil', STEP: '50', END: '2500', DUMP: dump };
    const c = cp.spawn(process.execPath, [path.join(__dirname, 'replay.js'), mode, variant, String(L), ...extra], { env, stdio: ['ignore', 'pipe', 'pipe'] });
    const t0 = Date.now();
    const kill = setTimeout(() => c.kill(), TIMEOUT_MS); // 応答しなくなった組は打ち切る（数えて報告する）
    c.on('close', () => {
      clearTimeout(kill);
      try { res({ runs: JSON.parse(fs.readFileSync(dump, 'utf8')), ms: Date.now() - t0 }); } catch (e) { res({ error: true, ms: Date.now() - t0 }); }
    });
  });
}

const FIELDS = ['pupil', 'dil', 'iris', 'lid', 'scroll', 'date', 'perf'];
const STATE = ['pupil', 'dil', 'iris', 'lid', 'scroll', 'date'];
const val = (s, f) => (f === 'shot' ? s.h : JSON.stringify(s.p && s.p[f]));

(async () => {
  const t0 = Date.now();
  const batches = await Promise.all(Array.from({ length: +P }, (_, i) => batch(i)));
  const runs = batches.filter((b) => !b.error).flatMap((b) => b.runs);
  const failedBatches = batches.filter((b) => b.error).length;
  const out = { mode, variant, parallel: +P, perBatch: +L, batches: +P, failedBatches, runs: runs.length, wallMs: Date.now() - t0 };
  if (runs.length) {
    const n = runs[0].length;
    out.samples = n;
    out.mismatchedSamples = {};
    for (const f of [...FIELDS, 'shot']) {
      let c = 0;
      for (let k = 0; k < n; k++) { const a = val(runs[0][k], f); if (runs.some((r) => !r[k] || val(r[k], f) !== a)) c++; }
      out.mismatchedSamples[f] = c;
    }
    const key = (r, fs) => r.map((s) => fs.map((f) => val(s, f)).join('|')).join('\n');
    const count = (fs) => { const g = {}; for (const r of runs) g[key(r, fs)] = (g[key(r, fs)] || 0) + 1; return Object.values(g).sort((a, b) => b - a); };
    out.stateTrajectories = count(STATE);
    out.pixelTrajectories = count(['shot']);
    out.timeouts = runs.flat().filter((s) => s.h === 'TIMEOUT' || (s.p && s.p.timeout)).length;
  }
  console.log(JSON.stringify(out));
})();
