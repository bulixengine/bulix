// プロセスのメモリ（RSS）を :core と Chrome で同じ道具で測る（計画書 §1.12 決定 BG の ④。run-matrix.sh の rss 段から呼ぶ）。
//   CORE_CP=<クラスパス> [JAVA_BIN=<java>] [BENCH_FONT=Arial] [REPS=5] [VARIED_FILE=<varied-list-2000.html>] node rss.js <文書...>
//
// どちらも文書を開いて描き終えた後に、OS のプロセスの性能の値（Win32_PerfFormattedData_PerfProc_Process）を読む。
//   :core   : RssProbeMain（GL・実書体・既定のワーカー数）が 120 フレーム描いて GC した後の JVM の 1 プロセス
//   Chrome  : chrome-trial.js と同じ起動（headless=new・GPU・800x600）で文書を開き、JS の GC の後に、ブラウザのプロセスとその子孫の全部
//             （GPU・ネットワーク・ストレージ・レンダラ・crashpad）の合計
// 値: workingSet（RSS。共有のページも数える。Chrome は同じ DLL を各プロセスで数え直す）・privateWs（プロセスに固有の working set。
// 比は主にこれで見る）・privateBytes（コミットした固有の領域）。反復ごとに先に測る側を入れ替える。1 行 1 計測の JSON を標準出力へ。
const http = require('http'), fs = require('fs'), os = require('os'), path = require('path'), cp = require('child_process');
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const JAVA = process.env.JAVA_BIN || 'java';
const CORE_CP = process.env.CORE_CP;
const FONT = process.env.BENCH_FONT || '';
const REPS = parseInt(process.env.REPS || '5');
const docs = process.argv.slice(2);
if (!CORE_CP || !docs.length) { console.error('usage: CORE_CP=<cp> node rss.js <doc...>'); process.exit(2); }
const sleep = ms => new Promise(r => setTimeout(r, ms));

// Workloads.withFont と同じ書体の規則
function withFont(html) { if (!FONT) return html; const rule = '* { font-family: ' + FONT + ' !important; } '; const i = html.indexOf('<style>'); return i >= 0 ? html.slice(0, i + 7) + rule + html.slice(i + 7) : html + '<style>' + rule + '</style>'; }
function fixture(name) { const a = path.join(__dirname, '../../../mod/src/main/resources/data/enderframelib/enderframe_ui', name); return fs.existsSync(a) ? a : path.join(__dirname, '../../../core/src/test/resources/benchmark', name); }
function largeList(n) { let s = '<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { padding: 4px; border-bottom: 1px solid #ccc; }</style></head><body><div id="scroller" style="height: 400px; overflow-y: auto;"><ul>'; for (let i = 1; i <= n; i++) s += '<li id="item-' + i + '">Row item #' + i + ' with description text</li>'; return s + '</ul></div></body></html>'; }
function docHtml(doc) {
  if (doc.endsWith('.html')) return fs.readFileSync(fixture(doc), 'utf8');
  if (doc.startsWith('varied-list')) return fs.readFileSync(process.env.VARIED_FILE, 'utf8');
  if (doc.startsWith('large-list')) return largeList(parseInt(doc.split('-')[2] || '500'));
  return fs.readFileSync(path.join(__dirname, '../../../mod/src/main/resources/data/enderframelib/enderframe_ui/showcase.html'), 'utf8');
}

function ps(script) { return cp.execFileSync('powershell', ['-NoProfile', '-Command', script], { maxBuffer: 64 << 20 }).toString(); }

/** 根 {@code root} とその子孫のプロセスの、working set・固有の working set・固有のコミット（MB）。 */
function treeMemory(root) {
  const all = ps('Get-CimInstance Win32_Process | ForEach-Object { "$($_.ProcessId) $($_.ParentProcessId) $($_.Name)" }')
    .split(/\r?\n/).filter(Boolean).map(l => { const [pid, ppid, ...n] = l.trim().split(' '); return { pid: +pid, ppid: +ppid, name: n.join(' ') }; });
  const ids = new Set([root]);
  for (let grew = true; grew;) { grew = false; for (const p of all) if (!ids.has(p.pid) && ids.has(p.ppid)) { ids.add(p.pid); grew = true; } }
  const list = [...ids].join(',');
  const rows = ps(`$ids=@(${list}); Get-CimInstance Win32_PerfFormattedData_PerfProc_Process | Where-Object { $ids -contains $_.IDProcess } | ForEach-Object { "$($_.IDProcess) $($_.WorkingSet) $($_.WorkingSetPrivate) $($_.PrivateBytes)" }`)
    .split(/\r?\n/).filter(Boolean).map(l => l.trim().split(' ').map(Number));
  const mb = b => +(b / 1048576).toFixed(1);
  const sum = k => mb(rows.reduce((a, r) => a + r[k], 0));
  const name = pid => (all.find(p => p.pid === pid) || {}).name;
  return { procs: rows.length, workingSetMB: sum(1), privateWsMB: sum(2), privateBytesMB: sum(3),
    detail: rows.map(r => ({ pid: r[0], name: name(r[0]), ws: mb(r[1]), pws: mb(r[2]) })).sort((a, b) => b.pws - a.pws) };
}

async function measureCore(doc) {
  const args = ['-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8'];
  if (FONT) args.push('-Dprofile.font=' + FONT);
  args.push('-cp', CORE_CP, 'com.nishiyu.enderframelib.bench.RssProbeMain', doc, 'gl');
  const child = cp.spawn(JAVA, args, { stdio: ['pipe', 'pipe', 'inherit'] });
  const ready = await new Promise((resolve, reject) => {
    let buf = '';
    child.stdout.on('data', d => { buf += d; const m = buf.match(/RSS-READY ([^\r\n]*)\r?\n/); if (m) resolve(m[1]); });
    child.on('exit', c => reject(new Error('RssProbeMain exited ' + c + ': ' + buf)));
  });
  await sleep(1000);
  const mem = treeMemory(child.pid);
  const extra = Object.fromEntries(ready.trim().split(/\s+/).map(kv => kv.split('=')));
  child.stdin.end('\n');
  await new Promise(r => child.on('exit', r));
  return { side: 'core', doc, heapUsedMB: +extra.heapUsedMB, heapCommittedMB: +extra.heapCommittedMB, java: extra.java, ...mem };
}

async function measureChrome(doc) {
  const html = withFont(docHtml(doc));
  const srv = http.createServer((req, res) => { res.setHeader('Content-Type', 'text/html'); res.end(html); });
  await new Promise(r => srv.listen(0, r));
  const dbg = 9500 + Math.floor(Math.random() * 400);
  const prof = fs.mkdtempSync(path.join(os.tmpdir(), 'rss-'));
  const child = cp.spawn(CHROME, ['--headless=new', '--no-first-run', '--user-data-dir=' + prof, '--window-size=800,600',
    '--remote-debugging-port=' + dbg, '--remote-allow-origins=*', 'http://127.0.0.1:' + srv.address().port + '/'], { stdio: 'ignore' });
  let tab;
  for (let i = 0; i < 50 && !tab; i++) { try { tab = (await (await fetch(`http://127.0.0.1:${dbg}/json`)).json()).find(t => t.type === 'page'); } catch (e) { } if (!tab) await sleep(200); }
  const ws = new WebSocket(tab.webSocketDebuggerUrl);
  await new Promise(r => ws.onopen = r);
  let id = 0; const pend = new Map();
  ws.onmessage = m => { const o = JSON.parse(m.data); if (o.id && pend.has(o.id)) { pend.get(o.id)(o.result); pend.delete(o.id); } };
  const send = (method, params = {}) => new Promise(r => { const i = ++id; pend.set(i, r); ws.send(JSON.stringify({ id: i, method, params })); });
  for (let i = 0; i < 50; i++) { const r = await send('Runtime.evaluate', { expression: 'document.readyState', returnByValue: true }); if (r && r.result && r.result.value === 'complete') break; await sleep(200); }
  await sleep(2000);                         // 初めのフレームと遅れて来る仕事（書体・ラスタ）を待つ
  await send('HeapProfiler.collectGarbage');
  await sleep(1500);
  const mem = treeMemory(child.pid);
  ws.close(); child.kill(); srv.close();
  await sleep(800);
  try { fs.rmSync(prof, { recursive: true, force: true }); } catch (e) { }
  return { side: 'chrome', doc, ...mem };
}

(async () => {
  for (let rep = 1; rep <= REPS; rep++) {
    for (const doc of docs) {
      const order = rep % 2 ? ['core', 'chrome'] : ['chrome', 'core'];
      for (const side of order) {
        const r = side === 'core' ? await measureCore(doc) : await measureChrome(doc);
        r.rep = rep; r.font = FONT || 'default';
        console.log(JSON.stringify(r));
      }
    }
  }
  process.exit(0);
})().catch(e => { console.error(e); process.exit(1); });
setTimeout(() => { console.log('TIMEOUT'); process.exit(2); }, 60 * 60 * 1000);
