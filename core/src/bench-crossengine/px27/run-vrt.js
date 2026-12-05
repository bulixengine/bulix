// vrt.spec.js を型（MODE）ごとに流して表にする: 基準を base で撮り、base を R 回（誤検出・揺れ）、4 つの版を各 D 回（検出）流す。
//   node run-vrt.js [R=20] [D=5] [workers=6] [modes=static,motion,clock]
// 出力: 型ごとに 1 行の JSON（版ごとの失敗の回数 / 回数・1 回の所要時間の中央値）
const cp = require('child_process'), fs = require('fs'), path = require('path');
const [R = 20, D = 5, W = 6] = process.argv.slice(2, 5).map(Number);
const MODES = (process.argv[5] || 'static,motion,clock').split(',');
const VARIANTS = ['layout', 'motion', 'text', 'refactor'];
const pw = (env, args) => {
  const out = path.join(__dirname, `pw-${process.env.PAGE || 'page'}-${env.MODE}-${env.V}.json`);
  cp.spawnSync(process.platform === 'win32' ? 'npx.cmd' : 'npx', ['playwright', 'test', ...args], {
    cwd: __dirname, env: { ...process.env, ...env, PW_JSON: out }, stdio: 'ignore', shell: true });
  const r = JSON.parse(fs.readFileSync(out, 'utf8'));
  const results = [];
  const walk = (s) => { for (const sp of s.specs || []) for (const t of sp.tests) for (const x of t.results) results.push(x);
                        for (const c of s.suites || []) walk(c); };
  for (const s of r.suites) walk(s);
  const ms = results.map((x) => x.duration).sort((a, b) => a - b);
  const reasons = {};
  for (const x of results) if (x.status !== 'passed') {
    const m = ((x.error && x.error.message) || x.status).replace(/\u001b\[[0-9;]*m/g, '');
    const key = (m.match(/(\S+\.png)/) || [, m.split('\n')[0].slice(0, 60)])[1];
    reasons[key] = (reasons[key] || 0) + 1;
  }
  return { failed: results.filter((x) => x.status !== 'passed').length, runs: results.length, msMedian: ms[ms.length >> 1], reasons };
};
for (const MODE of MODES) {
  fs.rmSync(path.join(__dirname, 'vrt.spec.js-snapshots'), { recursive: true, force: true });
  pw({ MODE, V: 'base' }, ['--update-snapshots', '--workers=1']);
  const row = { mode: MODE, base: pw({ MODE, V: 'base' }, [`--repeat-each=${R}`, `--workers=${W}`]) };
  for (const V of VARIANTS) row[V] = pw({ MODE, V }, [`--repeat-each=${D}`, `--workers=${W}`]);
  console.log(JSON.stringify(row));
}
