// Chrome 側の 1 回の試行（計画書 M6g-0。run-matrix.sh の pair 段が呼ぶ）。本エンジン側（CoreTrial）と同じ形の記録を 1 行で出す。
//   node chrome-trial.js <export-dir> <場面> <反復> <先手 0|1>   → "TRIAL {...}"
// 場面の定義と文書の本文は Java（CompareRunMain export）が書いた <export-dir>/scenarios.json と *.html だけを読む（規則をここで持たない）。
//
// 区間（TrialRecord.Kinds と同じ定義）:
//   toSubmit       PipelineReporter の始まり（BeginImplFrame）→ StartDrawToSwapStart の終わり（スワップの開始 = 描く命令を出し終えた）。
//                  主スレッドの更新は次の描く期限まで待つので、本エンジンの即時の描画（窓なし）とは定義を分け、比を取らない
//   toPresent      PipelineReporter の始まり → 終わり（提示）
//   styleLayout    描画プロセスの主スレッドの LocalFrameView::RunStyleAndLayoutLifecyclePhases（BeginMainFrame ごとの和）
//   draw           GPU プロセスの Display::DrawAndSwap
//   inputToPresent EventLatency（入力の発生 → 提示。HOVER は MOUSE_MOVED、WHEEL はスクロールの更新）
//   cpu            描画と GPU のプロセスの最上位のタスク（toplevel）の CPU 時間（tdur）の窓の和 ÷ フレーム数
//   coldOpen/open  文書の作成（最初のスクリプト）→ 最初のレイアウトを含むフレームのスワップの開始
// トレースそのものの費用は Chrome 側の時間に入る（本エンジン側は計測の記録だけ）。比が 1 に近い場面の「上回った」の主張には使わない。
'use strict';
const http = require('http'), fs = require('fs'), path = require('path'), cp = require('child_process'), os = require('os'), crypto = require('crypto');

const CHROME = process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const CATEGORIES = ['cc', 'benchmark', 'disabled-by-default-devtools.timeline.frame', 'devtools.timeline', 'viz', 'toplevel', 'input',
  'blink.user_timing', 'graphics.pipeline'].join(',');
const WINDOW_SHIFT_US = 4000; // PipelineReporter の始まりは rAF の少し前。窓の両端を同じだけ前へずらし、窓の rAF 0〜F-1 のフレームを数える

const [, , dir, scenarioId, repArg, orderArg] = process.argv;
if (!dir || !scenarioId) { console.error('usage: node chrome-trial.js <export-dir> <scenario> <rep> <order>'); process.exit(2); }
const catalog = JSON.parse(fs.readFileSync(path.join(dir, 'scenarios.json'), 'utf8'));
const S = catalog.scenarios.find(s => s.id === scenarioId);
if (!S) { console.error('未知の場面: ' + scenarioId); process.exit(2); }
const docBytes = fs.readFileSync(path.join(dir, S.docFile));
const docHash = crypto.createHash('sha256').update(docBytes).digest('hex').slice(0, 16);

// ---- ページに入れる駆動（文書を変えないよう、CDP で文書の作成時に入れる。iframe の中では動かない）----
function driverSource() {
  const cfg = { S, NOTCH: catalog.wheelNotchPx, EVERY: catalog.wheelEvery, SETTLE: catalog.wheelSettleFrames };
  return `(() => {
  if (window.top !== window) return;
  const {S, NOTCH, EVERY, SETTLE} = ${JSON.stringify(cfg)};
  performance.mark('bench:doc');
  const mod = (a, n) => ((a % n) + n) % n;
  const valueAt = k => S.values[mod(k, S.values.length)];
  const notchesAt = k => S.input !== 'WHEEL' || mod(k, EVERY) !== 0 ? 0 : +S.values[mod(Math.floor(k / EVERY), S.values.length)];
  const pick = (doc, spec) => {
    if (!spec) return doc.scrollingElement;
    const at = spec.lastIndexOf('@');
    const e = at > 0 ? doc.querySelectorAll(spec.slice(0, at))[+spec.slice(at + 1)] : doc.querySelector(spec);
    if (!e) throw new Error('対象が無い: ' + spec);
    return e;
  };
  const rect = e => { const b = e.getBoundingClientRect(); return [b.x, b.y, b.width, b.height]; };
  const center = e => { const b = e.getBoundingClientRect(); return [b.x + b.width / 2, b.y + b.height / 2]; };
  window.__bench = { ready: false };
  addEventListener('load', () => setTimeout(() => { window.__bench.ready = true; }, 300));
  window.__benchRun = () => new Promise(resolve => {
    const frame = document.getElementById('bench-frame');
    const doc = frame ? frame.contentDocument : document;
    const view = frame ? frame.contentWindow : window;
    let target = null, parent = null, anchor = null, inserted = null, scroller = null, centers = null, width = S.width;
    if (S.input === 'HOVER') centers = [center(pick(doc, S.targets[0])), center(pick(doc, S.targets[1]))];
    if (['SCROLL', 'WHEEL', 'TEXT', 'STYLE'].includes(S.input)) target = pick(doc, S.targets[0]);
    if (S.input === 'SCROLL' || S.input === 'WHEEL') scroller = target;
    if (S.input === 'CHILD') { parent = pick(doc, S.targets[0]); anchor = pick(doc, S.targets[1]); }
    const wheelAt = scroller ? center(scroller) : null;
    const apply = k => {
      switch (S.input) {
        case 'IDLE': return false;
        case 'HOVER': window.benchInput(JSON.stringify({ type: 'move', x: centers[k & 1][0], y: centers[k & 1][1] })); return true;
        case 'SCROLL': target.scrollTop = +valueAt(k); return true;
        case 'WHEEL': { const n = notchesAt(k); if (!n) return false; window.benchInput(JSON.stringify({ type: 'wheel', x: wheelAt[0], y: wheelAt[1], dy: n * NOTCH })); return true; }
        case 'TEXT': target.firstChild.data = valueAt(k); return true;
        case 'STYLE': target.setAttribute('style', valueAt(k)); return true;
        case 'CHILD':
          if ((k & 1) === 0) { inserted = doc.createElement('li'); inserted.textContent = 'inserted ' + k; parent.insertBefore(inserted, anchor); }
          else if (inserted) { parent.removeChild(inserted); inserted = null; }
          return true;
        case 'RESIZE': width = S.width - (k & 1); frame.style.width = width + 'px'; return true;
      }
      throw new Error(S.input);
    };
    let k = -S.warmup, inputs = 0, prev = 0, travel = 0;
    const finish = () => {
      // 寸法は場面のビューポート（最上位の窓。幅の変更の場面の iframe の今の幅は終わりの状態 width= で照合する）
      const r = { inputs, width: window.innerWidth, height: window.innerHeight, dpr: window.devicePixelRatio, frames: S.frames,
        scrollFinal: scroller ? scroller.scrollTop : null, scrollTravel: scroller ? travel : null, probe: rect(pick(doc, S.probe)) };
      r.endState = S.input === 'HOVER' ? 'hover=' + pick(doc, S.targets[1]).matches(':hover')
        : S.input === 'CHILD' ? 'children=' + parent.childElementCount
        : S.input === 'RESIZE' ? 'width=' + width
        : S.input === 'STYLE' ? 'style=' + target.getAttribute('style')
        : S.input === 'TEXT' ? 'text=' + target.firstChild.textContent : '';
      resolve(r);
    };
    const settle = () => { // ホイールで動き終えるまで待つ（計測しない。CDP のホイールは減速しないが、入力が届くのが遅れる）
      let last = scroller.scrollTop, still = 0, n = 0;
      const tick = () => {
        const y = scroller.scrollTop;
        still = Math.abs(y - last) < 0.01 ? still + 1 : 0;
        last = y;
        if (still >= 30 || ++n > SETTLE * 3) { finish(); return; }
        requestAnimationFrame(tick);
      };
      requestAnimationFrame(tick);
    };
    const hovered = () => { // 最後のポインタの移動は CDP を経て非同期に届く。届くまで待ってから終わりの状態を読む（計測しない。30 フレームまで）
      let n = 0;
      const tick = () => { if (pick(doc, S.targets[1]).matches(':hover') || ++n > 30) finish(); else requestAnimationFrame(tick); };
      requestAnimationFrame(tick);
    };
    const step = () => {
      if (k === 0) { performance.mark('bench:start'); if (scroller) prev = scroller.scrollTop; }
      if (k > 0 && k <= S.frames && scroller) { const y = scroller.scrollTop; travel += Math.abs(y - prev); prev = y; }
      if (k === S.frames) { performance.mark('bench:end'); if (S.input === 'WHEEL') settle(); else if (S.input === 'HOVER') hovered(); else finish(); return; }
      if (apply(k) && k >= 0) inputs++;
      k++;
      requestAnimationFrame(step);
    };
    requestAnimationFrame(step);
  });
})();`;
}

const RESIZE_PAGE = `<!doctype html><body style="margin:0;overflow:hidden"><iframe id="bench-frame" src="/doc" style="display:block;width:${S.width}px;height:${S.height}px;border:0"></iframe></body>`;

// ---- トレースの読み方 ----
const us2ms = v => v / 1000;
function pct(sorted, q) { const i = Math.ceil(q * sorted.length) - 1; return sorted[Math.max(0, Math.min(sorted.length - 1, i))]; }
/** 中央値（{@code pct} と同じ最も近い順位。空なら null〈JSON では本エンジン側の NaN と同じく欠測〉）。 */
function median(values) { return values.length ? pct([...values].sort((x, y) => x - y), 0.5) : null; }
function segment(kind, values) {
  const s = { kind, n: values.length, mean: null, p50: null, p95: null, p99: null, max: null };
  if (!values.length) return s;
  const v = [...values].sort((a, b) => a - b);
  s.mean = v.reduce((a, b) => a + b, 0) / v.length; s.p50 = pct(v, 0.5); s.p95 = pct(v, 0.95); s.p99 = pct(v, 0.99); s.max = v[v.length - 1];
  return s;
}

/** b/e の非同期イベントを (pid, tid, id) ごとに順に辿り、外側の区間 name の 1 つずつに中の段の時刻を付けて返す。 */
function asyncSpans(events, name) {
  const groups = new Map();
  events.forEach((e, i) => {
    if ((e.ph !== 'b' && e.ph !== 'e') || !e.id2) return;
    const key = e.pid + ':' + e.tid + ':' + (e.id2.local || e.id2.global) + ':' + e.cat;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push([e, i]);
  });
  const spans = [];
  for (const list of groups.values()) {
    list.sort((a, b) => a[0].ts - b[0].ts || a[1] - b[1]);
    let cur = null;
    for (const [e] of list) {
      if (e.name === name && e.ph === 'b') cur = { begin: e.ts, pid: e.pid, args: e.args, subs: {} };
      else if (e.name === name && e.ph === 'e') { if (cur) { cur.end = e.ts; spans.push(cur); } cur = null; }
      else if (cur) cur.subs[e.name + ':' + e.ph] = e.ts;
    }
  }
  return spans.sort((a, b) => a.begin - b.begin);
}

function analyzeSteady(events, result) {
  const procs = {}, threads = {};
  for (const e of events) {
    if (e.ph === 'M' && e.name === 'process_name') procs[e.pid] = e.args.name;
    if (e.ph === 'M' && e.name === 'thread_name') threads[e.pid + ':' + e.tid] = e.args.name;
  }
  const start = events.find(e => e.name === 'bench:start'), end = events.find(e => e.name === 'bench:end');
  if (!start || !end) throw new Error('窓の印がトレースに無い');
  const rpid = start.pid, gpid = +Object.keys(procs).find(p => procs[p] === 'GPU Process');
  const w0 = start.ts - WINDOW_SHIFT_US, w1 = end.ts - WINDOW_SHIFT_US, inWin = ts => ts >= w0 && ts < w1;
  const rep = { segments: {}, missing: {}, counts: {} };
  const reporters = asyncSpans(events, 'PipelineReporter').filter(s => s.pid === rpid && inWin(s.begin));
  const presented = [], toSubmit = [], toPresent = [];
  let dropped = 0, other = 0;
  for (const r of reporters) {
    const st = r.args && r.args.frame_reporter ? r.args.frame_reporter.state : '';
    rep.counts[st] = (rep.counts[st] || 0) + 1;
    // 主スレッドの更新を含んで提示したフレームだけ（PARTIAL は合成器だけの更新で、主スレッドの変更はまだ載っていない）
    if (st === 'STATE_PRESENTED_ALL') {
      presented.push(r);
      const swap = r.subs['StartDrawToSwapStart:e'];
      if (swap !== undefined) toSubmit.push(us2ms(swap - r.begin));
      if (r.end !== undefined) toPresent.push(us2ms(r.end - r.begin));
    } else if (st === 'STATE_DROPPED') dropped++;
    else if (st !== 'STATE_PRESENTED_PARTIAL') other++;
  }
  // Chrome は主スレッドの更新を次の描く期限（vsync）まで待って描くので、同じ端点でも本エンジンの窓なしの即時の描画とは比べない（定義を分ける）
  rep.segments.toSubmit = segment('wall:frame-begin->draw-issued@vsync-deadline', toSubmit);
  rep.segments.toPresent = segment('wall:frame-begin->presented', toPresent);
  // 主スレッドの BeginMainFrame ごとのスタイルとレイアウト
  const main = events.filter(e => e.pid === rpid && e.ph === 'X' && threads[e.pid + ':' + e.tid] === 'CrRendererMain' && inWin(e.ts));
  const bmfs = main.filter(e => e.name === 'ProxyMain::BeginMainFrame');
  const sl = main.filter(e => e.name === 'LocalFrameView::RunStyleAndLayoutLifecyclePhases');
  rep.segments.styleLayout = segment('wall:style+layout', bmfs.map(b => us2ms(sl.filter(x => x.ts >= b.ts && x.ts < b.ts + b.dur).reduce((a, x) => a + x.dur, 0))));
  rep.segments.draw = segment('wall:draw', events.filter(e => e.pid === gpid && e.ph === 'X' && e.name === 'Display::DrawAndSwap' && inWin(e.ts)).map(e => us2ms(e.dur)));
  // 仕事の量（M8-14）: BeginMainFrame ごとの、解き直した要素（UpdateLayoutTree の elementCount）と組み直しが要った LayoutObject（Layout の dirtyObjects）の和の中央値
  const perFrame = (name, read) => {
    const evs = main.filter(e => e.name === name);
    return median(bmfs.map(b => evs.filter(x => x.ts >= b.ts && x.ts < b.ts + b.dur).reduce((a, x) => a + (read(x.args || {}) || 0), 0)));
  };
  rep.styleNodes = perFrame('UpdateLayoutTree', a => a.elementCount !== undefined ? a.elementCount : a.endData && a.endData.elementCount);
  rep.layoutBoxes = perFrame('Layout', a => a.beginData && a.beginData.dirtyObjects);
  // CPU: スレッドごとに外側の toplevel のタスクだけを足す
  let cpuUs = 0;
  const byThread = new Map();
  for (const e of events) {
    if (e.ph !== 'X' || (e.pid !== rpid && e.pid !== gpid) || !inWin(e.ts) || !e.cat.split(',').includes('toplevel')) continue;
    const k = e.pid + ':' + e.tid;
    if (!byThread.has(k)) byThread.set(k, []);
    byThread.get(k).push(e);
  }
  for (const list of byThread.values()) {
    list.sort((a, b) => a.ts - b.ts || b.dur - a.dur);
    let until = -Infinity;
    for (const e of list) { if (e.ts >= until) { cpuUs += e.tdur !== undefined ? e.tdur : e.dur; until = e.ts + e.dur; } }
  }
  rep.segments.cpu = { kind: 'cpu:all-threads/frame', n: S.frames, mean: us2ms(cpuUs) / S.frames, p50: null, p95: null, p99: null, max: null };
  if (S.input === 'HOVER' || S.input === 'WHEEL') {
    const types = S.input === 'HOVER' ? ['MOUSE_MOVED_EVENT', 'MOUSE_MOVED'] : ['FIRST_GESTURE_SCROLL_UPDATE', 'GESTURE_SCROLL_UPDATE'];
    const lat = asyncSpans(events, 'EventLatency').filter(s => inWin(s.begin) && s.end !== undefined && s.args && s.args.event_latency
      && types.includes(s.args.event_latency.event_type));
    rep.segments.inputToPresent = segment('wall:input->presented', lat.map(s => us2ms(s.end - s.begin)));
    if (!lat.length) rep.missing.inputToPresent = 'EventLatency が窓の中に無い';
  }
  const gcs = events.filter(e => e.pid === rpid && e.ph === 'X' && (e.name === 'MinorGC' || e.name === 'MajorGC') && inWin(e.ts));
  rep.gc = { count: gcs.length, totalMs: us2ms(gcs.reduce((a, e) => a + e.dur, 0)), maxMs: us2ms(gcs.reduce((a, e) => Math.max(a, e.dur), 0)) };
  rep.updated = presented.length;
  rep.skipped = other;
  rep.missed = dropped;
  return rep;
}

/** 開く: 文書ごとの印（bench:doc）から、最初のレイアウトの後にコミットしたフレームのスワップの開始まで。 */
function analyzeOpen(events) {
  const marks = events.filter(e => e.name === 'bench:doc').sort((a, b) => a.ts - b.ts);
  const reporters = asyncSpans(events, 'PipelineReporter');
  const out = [];
  marks.forEach((m, i) => {
    const next = i + 1 < marks.length ? marks[i + 1].ts : Infinity;
    const layout = events.find(e => e.pid === m.pid && e.ph === 'X' && e.name === 'Layout' && e.ts > m.ts && e.ts < next);
    if (!layout) { out.push(null); return; }
    const done = layout.ts + layout.dur;
    const f = reporters.find(r => r.pid === m.pid && r.subs['SendBeginMainFrameToCommit:e'] !== undefined && r.subs['SendBeginMainFrameToCommit:e'] >= done
      && r.subs['StartDrawToSwapStart:e'] !== undefined && r.args && r.args.frame_reporter && /PRESENTED/.test(r.args.frame_reporter.state));
    out.push(f ? us2ms(f.subs['StartDrawToSwapStart:e'] - m.ts) : null);
  });
  return out;
}

// ---- 実行 ----
const sleep = ms => new Promise(r => setTimeout(r, ms));
const srv = http.createServer((req, res) => {
  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  if (S.input === 'RESIZE' && !req.url.startsWith('/doc')) { res.end(RESIZE_PAGE); return; }
  res.end(docBytes);
}).listen(0, '127.0.0.1', async () => {
  const port = srv.address().port, dbg = 9300 + Math.floor(Math.random() * 500);
  const prof = fs.mkdtempSync(path.join(os.tmpdir(), 'bench-prof-'));
  const args = ['--headless=new', '--no-first-run', '--no-default-browser-check', '--user-data-dir=' + prof, `--window-size=${S.width},${S.height}`,
    '--remote-debugging-port=' + dbg, '--remote-allow-origins=*', 'about:blank'];
  if (S.mode === 'soft') args.push('--disable-gpu');
  const child = cp.spawn(CHROME, args, { stdio: 'ignore' });
  let ws;
  const cleanup = code => { try { ws && ws.close(); } catch (e) { } child.kill(); srv.close(); try { fs.rmSync(prof, { recursive: true, force: true }); } catch (e) { } process.exit(code); };
  setTimeout(() => { console.error('TIMEOUT'); cleanup(3); }, 240000);
  try {
    let tabs, version;
    for (let i = 0; i < 75; i++) {
      try { tabs = await (await fetch(`http://127.0.0.1:${dbg}/json`)).json(); if (tabs.find(t => t.type === 'page')) break; } catch (e) { }
      await sleep(200);
    }
    version = await (await fetch(`http://127.0.0.1:${dbg}/json/version`)).json();
    const tab = tabs.find(t => t.type === 'page');
    ws = new WebSocket(tab.webSocketDebuggerUrl);
    await new Promise(r => ws.onopen = r);
    let id = 0, done = null, loaded = null, inputChain = Promise.resolve();
    const pend = new Map(), events = [];
    const send = (method, params = {}) => new Promise((resolve, reject) => {
      const i = ++id; pend.set(i, { resolve, reject }); ws.send(JSON.stringify({ id: i, method, params }));
    });
    ws.onmessage = m => {
      const o = JSON.parse(m.data);
      if (o.id && pend.has(o.id)) { const p = pend.get(o.id); pend.delete(o.id); o.error ? p.reject(new Error(o.error.message)) : p.resolve(o.result); }
      else if (o.method === 'Tracing.dataCollected') { for (const e of o.params.value) events.push(e); }
      else if (o.method === 'Tracing.tracingComplete') { done && done(); }
      else if (o.method === 'Page.loadEventFired') { loaded && loaded(); }
      else if (o.method === 'Runtime.bindingCalled' && o.params.name === 'benchInput') {
        const p = JSON.parse(o.params.payload);
        inputChain = inputChain.then(() => p.type === 'move'
          ? send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: p.x, y: p.y })
          : send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: p.x, y: p.y, deltaX: 0, deltaY: p.dy }));
      }
    };
    const ev = async e => (await send('Runtime.evaluate', { expression: e, returnByValue: true, awaitPromise: true })).result.value;
    await send('Page.enable');
    await send('Runtime.enable');
    await send('Runtime.addBinding', { name: 'benchInput' });
    await send('Emulation.setDeviceMetricsOverride', { width: S.width, height: S.height, deviceScaleFactor: S.dpr, mobile: false });
    await send('Page.addScriptToEvaluateOnNewDocument', { source: driverSource() });
    const sys = await send('SystemInfo.getInfo').catch(() => null);
    const gpu = sys && sys.gpu && sys.gpu.devices && sys.gpu.devices[0] ? (sys.gpu.devices[0].deviceString + ' ' + sys.gpu.devices[0].driverVersion).trim() : '';
    const base = `http://127.0.0.1:${port}`;
    const traceStart = () => send('Tracing.start', { categories: CATEGORIES, transferMode: 'ReportEvents' });
    const traceEnd = async () => { const fin = new Promise(r => done = r); await send('Tracing.end'); await fin; };

    const rec = {
      schema: 1, side: 'chrome', scenario: S.id, rep: +repArg || 1, order: +orderArg || 0,
      env: { os: os.type() + ' ' + os.release() + ' ' + os.arch(), cpu: os.cpus()[0].model.trim(), logicalCpus: os.cpus().length,
        runtime: version.Browser, gpu, date: new Date().toLocaleDateString('sv-SE') },
      work: { docHash, width: S.width, height: S.height, dpr: S.dpr, font: catalog.font, fontResolved: '', input: S.input, backend: S.mode,
        warmup: S.warmup, frames: S.frames, inputs: 0, updated: 0, skipped: 0, scrollFinal: null, scrollTravel: null, endState: '', probe: [] },
      segments: {}, missing: { gpu: 'Chrome のトレースから GPU の実行時間を取れない' }, missed: 0,
      missedRule: 'PipelineReporter の STATE_DROPPED（提示の機会に新しいフレームが間に合わなかった）', gc: { count: 0, totalMs: 0, maxMs: 0 }, alloc: null,
    };

    if (S.input === 'OPEN') {
      await traceStart();
      const n = S.warmup + S.frames + 1;
      for (let i = 0; i < n; i++) {
        const l = new Promise(r => loaded = r);
        await send('Page.navigate', { url: base + '/doc?i=' + i });
        await l;
        await sleep(400);
      }
      await traceEnd();
      const opens = analyzeOpen(events);
      const cold = opens[0], warm = opens.slice(1 + S.warmup).filter(v => v !== null);
      rec.segments.coldOpen = { kind: 'wall:parse->first-frame-issued', ...pick(segment('', cold === null || cold === undefined ? [] : [cold])) };
      rec.segments.open = { kind: 'wall:parse->first-frame-issued', ...pick(segment('', warm)) };
      if (cold === null || cold === undefined) rec.missing.coldOpen = '最初の文書のフレームをトレースで見つけられない';
      rec.missing.toPresent = '開く場面は提示を測らない';
      rec.missing.cpu = '開く場面は CPU 時間をトレースから分けない';
      rec.work.inputs = S.frames;
      rec.work.updated = warm.length;
      rec.missedRule = '開く場面は数えない';
      rec.work.probe = await ev(`(() => { const s = ${JSON.stringify(S.probe)}; const at = s.lastIndexOf('@');
        const e = at > 0 ? document.querySelectorAll(s.slice(0, at))[+s.slice(at + 1)] : document.querySelector(s); const b = e.getBoundingClientRect(); return [b.x, b.y, b.width, b.height]; })()`);
    } else {
      const l = new Promise(r => loaded = r);
      await send('Page.navigate', { url: base + '/' });
      await l;
      for (let i = 0; i < 100 && !(await ev('window.__bench && window.__bench.ready')); i++) await sleep(100);
      await traceStart();
      const r = await ev('window.__benchRun()');
      await inputChain;
      await sleep(300);
      await traceEnd();
      if (process.env.BENCH_TRACE_DIR) fs.writeFileSync(path.join(process.env.BENCH_TRACE_DIR, S.docFile.replace(/\.html$/, '') + '-rep' + rec.rep + '.trace.json'), JSON.stringify(events));
      const a = analyzeSteady(events, r);
      Object.assign(rec.segments, a.segments);
      Object.assign(rec.missing, a.missing);
      rec.gc = a.gc;
      rec.missed = a.missed;
      Object.assign(rec.work, { width: r.width, height: r.height, dpr: r.dpr, inputs: r.inputs, updated: a.updated, skipped: a.skipped,
        scrollFinal: r.scrollFinal, scrollTravel: r.scrollTravel, endState: r.endState, probe: r.probe,
        styleNodes: a.styleNodes, layoutBoxes: a.layoutBoxes });
      rec.stateCounts = a.counts;
    }
    // 見本の要素の実際の書体（参考。照合は強制した書体の名前だけ）
    try {
      const docNode = await send('DOM.getDocument', { depth: 0 });
      const sel = S.probe.includes('@') ? S.probe.slice(0, S.probe.lastIndexOf('@')) : S.probe;
      const q = await send('DOM.querySelector', { nodeId: docNode.root.nodeId, selector: S.input === 'RESIZE' ? 'iframe' : sel });
      await send('DOM.enable');
      await send('CSS.enable');
      const f = await send('CSS.getPlatformFontsForNode', { nodeId: q.nodeId });
      rec.work.fontResolved = f.fonts.map(x => x.familyName).join(',');
    } catch (e) { rec.work.fontResolved = ''; }
    console.log('TRIAL ' + JSON.stringify(rec));
    cleanup(0);
  } catch (e) {
    console.error(e && e.stack || e);
    cleanup(1);
  }
});

function pick(s) { const { n, mean, p50, p95, p99, max } = s; return { n, mean, p50, p95, p99, max }; }
