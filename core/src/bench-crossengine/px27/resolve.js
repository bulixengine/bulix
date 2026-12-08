// 刻みごとの差の検知（PX/27 の課題 (2)。:core の対は PupilExperimentMain の det・resolve）。
// 瞳孔の頁を中心の例の台本（200 ms に光を押すだけ・0〜1500 ms）で、Chrome の方式（seek・beginframe）ごと・刻みごとに流し、
//   ① base を無負荷で K 回・P 本並列で L 回流して、軌跡がいくつに分かれたか（誤検出の元）
//   ② 小さな時間の変更（latency+N・constrict+N）を 1 回ずつ流し、base の多数派の軌跡と最初に違った標本の時刻
// を 1 行の JSON で出す。環境変数 SCRIPT・END・BASE で台本・終わりの時刻・比べる元の版を替える（既定 central・1500・base。
// 止めるボタンの実験は SCRIPT=hold END=2500 BASE=hold で版 holdbug）。
//   node resolve.js <seek|beginframe|realtime> <刻み,…> [K=5] [P=6] [L=5] [版,…]
// 各回の全標本は OUT（既定 ./resolve-out）に <方式>-<刻み>-<版>-<組>.dump で残す。
const cp = require('child_process'), fs = require('fs'), path = require('path');
const [mode, stepsArg, K = '5', P = '6', L = '5', variantsArg] = process.argv.slice(2);
const VARIANTS = (variantsArg || 'latency+1,latency+4,latency+16,constrict+1,constrict+4,constrict+16').split(',');
const OUT = process.env.OUT || path.join(__dirname, 'resolve-out');
fs.mkdirSync(OUT, { recursive: true });
const CHS = path.join(__dirname, 'chs/chrome-headless-shell/win64-158.0.8127.89/chrome-headless-shell-win64/chrome-headless-shell.exe');
const extra = mode.startsWith('beginframe') ? [CHS, '--deterministic-mode'] : [];
const SCRIPT = process.env.SCRIPT || 'central', END = process.env.END || '1500', BASE = process.env.BASE || 'base';

// replay.js を 1 本流す（runs 回）。全標本を dump に書き、[[標本…], …] を返す
function replay(step, variant, runs, tag) {
  const dump = path.join(OUT, `${mode}-${step}-${variant.replace('+', 'p')}-${tag}.dump`);
  return new Promise((res) => {
    const env = { ...process.env, PAGE: 'pupil', SCRIPT, STEP: String(step), END, DUMP: dump };
    const c = cp.spawn(process.execPath, [path.join(__dirname, 'replay.js'), mode, variant, String(runs), ...extra], { env, stdio: ['ignore', 'pipe', 'pipe'] });
    let out = '';
    c.stdout.on('data', (d) => (out += d));
    c.on('close', () => {
      try { res(JSON.parse(fs.readFileSync(dump, 'utf8'))); } catch (e) { res({ error: out.slice(0, 300) }); }
    });
  });
}

const FIELDS = ['pupil', 'dil', 'iris', 'lid', 'scroll', 'date'];
// 状態（算出値・目の向き・スクロール・時計）と画素を分けて見る（Chrome は状態が同じでも、層を描く時機で画素が 1 段ずれることがある）
const stateKey = (s) => JSON.stringify(FIELDS.map((f) => s.p && s.p[f]));
const sampleKey = (s) => stateKey(s) + '|' + s.h;
const runKey = (r, k = sampleKey) => r.map(k).join('|');
const firstDiff = (a, b, k = sampleKey) => { for (let i = 0; i < Math.min(a.length, b.length); i++) if (k(a[i]) !== k(b[i])) return a[i].t; return null; };
const countDiff = (a, b, k = sampleKey) => a.filter((s, i) => b[i] && k(s) !== k(b[i])).length;
const cmp = (r, main) => ({ state: firstDiff(r, main, stateKey), stateSamples: countDiff(r, main, stateKey), pixels: firstDiff(r, main, (s) => s.h), pixelSamples: countDiff(r, main, (s) => s.h) });

(async () => {
  for (const step of stepsArg.split(',').map(Number)) {
    const idle = await replay(step, BASE, +K, 'idle');
    const loaded = (await Promise.all(Array.from({ length: +P }, (_, i) => replay(step, BASE, +L, 'load' + i)))).filter((x) => Array.isArray(x)).flat();
    if (!Array.isArray(idle)) { console.log(JSON.stringify({ mode, step, error: idle.error })); continue; }
    const all = [...idle, ...loaded];
    const groups = {}, stateGroups = {};
    for (const r of all) { groups[runKey(r)] = (groups[runKey(r)] || 0) + 1; stateGroups[runKey(r, stateKey)] = (stateGroups[runKey(r, stateKey)] || 0) + 1; }
    const ranked = Object.entries(groups).sort((a, b) => b[1] - a[1]);
    const main = all.find((r) => runKey(r) === ranked[0][0]);
    const idleGroups = new Set(idle.map((r) => runKey(r))).size, idleStateGroups = new Set(idle.map((r) => runKey(r, stateKey))).size;
    const offMain = loaded.filter((r) => runKey(r) !== ranked[0][0]);
    const drift = offMain.map((r) => cmp(r, main));
    const detect = {};
    for (const v of VARIANTS) {
      const r = await replay(step, v, 1, 'v');
      detect[v] = Array.isArray(r) ? cmp(r[0], main) : { error: r.error };
    }
    if (process.env.CURVE) console.log('CURVE ' + JSON.stringify(main.map((x) => [x.t, x.p && x.p.pupil, x.p && x.p.lid])));
    console.log(JSON.stringify({ mode, step, samples: main.length, idleRuns: idle.length, idleTrajectories: idleGroups, idleStateTrajectories: idleStateGroups,
      stateTrajectories: Object.keys(stateGroups).length,
      loadedRuns: loaded.length, loadedOffMain: offMain.length, drift, detect }));
  }
})();
