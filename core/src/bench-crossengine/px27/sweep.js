// 入力の時刻の掃引を Chrome の seek で流す（PX/27。:core の対は PupilExperimentMain の sweep と UiSweep）。
// 瞳孔の頁で光を 700 ms に点け、消す時刻を from〜to ms・step ms おきに変える。消す時刻ごとに base を 2 回・版（既定 race）を 1 回流して、
//   ① base と版の状態・画素が違ったか（見つけたい違い）
//   ② base どうしの状態・画素が違ったか（変えていないのに出た違い。掃引の地図に混ざる揺れ）
// を数え、かかった時間と合わせて 1 行の JSON で出す。P 本を並列に流す。1 本が TIMEOUT 秒（既定 180）で終わらなければ止めて数える。
//   node sweep.js <from> <to> <step> [P=6] [版=race]
const cp = require('child_process'), fs = require('fs'), path = require('path');
const [from, to, step, P = '6', variant = 'race'] = process.argv.slice(2);
const OUT = process.env.OUT || path.join(__dirname, 'sweep-out');
const TIMEOUT = +(process.env.TIMEOUT || 180) * 1000;
fs.mkdirSync(OUT, { recursive: true });

function replay(offAt, v, runs) {
  const dump = path.join(OUT, `sweep-${offAt}-${v}.dump`);
  try { fs.unlinkSync(dump); } catch (e) {}
  return new Promise((res) => {
    const env = { ...process.env, PAGE: 'pupil', SCRIPT: 'toggle', OFF_AT: String(offAt), FINE: '1', STEP: '50', END: '2500', DUMP: dump };
    const c = cp.spawn(process.execPath, [path.join(__dirname, 'replay.js'), 'seek', v, String(runs)], { env, stdio: 'ignore' });
    const to = setTimeout(() => { try { cp.execSync(`taskkill /pid ${c.pid} /T /F`, { stdio: 'ignore' }); } catch (e) {} }, TIMEOUT);
    c.on('close', () => { clearTimeout(to); try { res(JSON.parse(fs.readFileSync(dump, 'utf8'))); } catch (e) { res(null); } });
  });
}

const FIELDS = ['pupil', 'dil', 'iris', 'lid', 'scroll', 'date'];
const stateKey = (s) => JSON.stringify(FIELDS.map((f) => s.p && s.p[f]));
const differs = (a, b, k) => a.filter((s, i) => !b[i] || k(s) !== k(b[i])).map((s) => s.t);
const ranges = (ts) => { const out = []; for (const t of ts) { const l = out[out.length - 1]; if (l && t - l[1] === +step) l[1] = t; else out.push([t, t]); } return out.map((r) => r[0] + '-' + r[1]); };

(async () => {
  const times = []; for (let t = +from; t <= +to; t += +step) times.push(t);
  const cells = new Array(times.length); let next = 0; const wall0 = Date.now();
  await Promise.all(Array.from({ length: +P }, async () => {
    for (;;) {
      const i = next++; if (i >= times.length) return;
      const t = times[i];
      const [base, v] = await Promise.all([replay(t, 'base', 2), replay(t, variant, 1)]);
      if (!base || !v || base.length < 2) { cells[i] = { t, failed: true }; continue; }
      cells[i] = { t, state: differs(base[0], v[0], stateKey), pixels: differs(base[0], v[0], (s) => s.h),
        nullState: differs(base[0], base[1], stateKey), nullPixels: differs(base[0], base[1], (s) => s.h) };
    }
  }));
  const ok = cells.filter((c) => !c.failed);
  const pick = (f) => ok.filter((c) => c[f].length).map((c) => c.t);
  console.log(JSON.stringify({ variant, inputTimes: times.length, parallel: +P, failed: cells.filter((c) => c.failed).map((c) => c.t),
    stateDiffers: ranges(pick('state')), pixelsDiffer: ranges(pick('pixels')),
    falseState: pick('nullState'), falsePixels: pick('nullPixels'), wallMs: Date.now() - wall0 }));
  fs.writeFileSync(path.join(OUT, 'cells.json'), JSON.stringify(cells));
})();
