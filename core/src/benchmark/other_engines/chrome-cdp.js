// Chrome 側の共通の部品（計画書 BX-331・BX-353）: 場面の写しの読み込み、文書の配信、Chrome の起動と CDP、ページの中の入力の規則、PNG の升の色。
// 時間の試行（chrome-trial.js）と表示の照合（chrome-check.js）が使う。入力の規則は本エンジン側の TrialDriver と同じ。
'use strict';
const http = require('http'), fs = require('fs'), path = require('path'), cp = require('child_process'), os = require('os'), crypto = require('crypto'),
  zlib = require('zlib');

const CHROME = process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
// 本エンジンと同じ重ねるスクロールバー（BX-353）。古典的な 15px のバーはスクロールする箱の中身の幅を縮め、折り返し・矩形・hover の位置が
// 本エンジンと違った（varied-list の行の折り返しが変わる）。CHROME_FLAGS で足せる（記録の env.flags に残る）
const FLAGS = ['--enable-features=OverlayScrollbar', ...(process.env.CHROME_FLAGS ? process.env.CHROME_FLAGS.split(/\s+/).filter(Boolean) : [])];

/** <export-dir>/scenarios.json の場面と文書の本文。 */
function loadScenario(dir, id) {
  const catalog = JSON.parse(fs.readFileSync(path.join(dir, 'scenarios.json'), 'utf8'));
  const S = catalog.scenarios.find(s => s.id === id);
  if (!S) { console.error('未知の場面: ' + id); process.exit(2); }
  const docBytes = fs.readFileSync(path.join(dir, S.docFile));
  const docHash = crypto.createHash('sha256').update(docBytes).digest('hex').slice(0, 16);
  return { catalog, S, docBytes, docHash };
}

/** 幅を変える場面は同じ大きさの iframe に文書を入れ、iframe の幅を変える。 */
const resizePage = S => `<!doctype html><body style="margin:0;overflow:hidden"><iframe id="bench-frame" src="/doc" style="display:block;width:${S.width}px;height:${S.height}px;border:0"></iframe></body>`;

/**
 * ページの中の共通の規則（文字列。駆動の中に埋める）: 値の表・セレクタ・矩形、入力を当てる apply（本エンジンの TrialDriver#apply と同じ規則）、
 * 入力の結果の要約 observe（TrialDriver#observe と同じ。反映された入力の数を数える）、終わりの状態。
 * send(payload) はポインタ・ホイールを CDP へ渡す口（返り値の約束は drv.sent に残る。照合はそれを待つ）。
 */
function pageCommon(catalog, S) {
  const cfg = { S, NOTCH: catalog.wheelNotchPx, EVERY: catalog.wheelEvery, SETTLE: catalog.wheelSettleFrames };
  return `
  const {S, NOTCH, EVERY, SETTLE} = ${JSON.stringify(cfg)};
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
  const makeDriver = send => {
    const frame = document.getElementById('bench-frame');
    const doc = frame ? frame.contentDocument : document;
    const view = frame ? frame.contentWindow : window;
    const d = { doc, view, frame, target: null, parent: null, anchor: null, inserted: null, queried: null, scroller: null, centers: null,
      width: S.width, sent: null, queryMs: 0, sink: 0 };
    if (S.input === 'HOVER') d.centers = [center(pick(doc, S.targets[0])), center(pick(doc, S.targets[1]))];
    if (['SCROLL', 'WHEEL', 'TEXT', 'STYLE', 'QUERY'].includes(S.input)) d.target = pick(doc, S.targets[0]);
    if (S.input === 'QUERY') d.queried = pick(doc, S.targets[1]);
    if (['SCROLL', 'WHEEL', 'QUERY'].includes(S.input)) d.scroller = d.target;
    if (S.input === 'CHILD') { d.parent = pick(doc, S.targets[0]); d.anchor = pick(doc, S.targets[1]); }
    const wheelAt = S.input === 'WHEEL' ? center(d.scroller) : null;
    // ホイールの前にポインタを回す位置へ置く（本エンジンの TrialDriver#prepare の mouseMove と同じ。BX-353: CDP のホイールはポインタを
    // 動かさないので、Chrome だけ下の行が :hover にならず、照合で varied-list の行の色が違った）。d.pointer はその約束
    d.pointer = wheelAt ? send({ type: 'move', x: wheelAt[0], y: wheelAt[1] }) : null;
    d.apply = k => {
      d.sent = null;
      switch (S.input) {
        case 'IDLE': return false;
        case 'HOVER': d.sent = send({ type: 'move', x: d.centers[k & 1][0], y: d.centers[k & 1][1] }); return true;
        case 'SCROLL': d.target.scrollTop = +valueAt(k); return true;
        case 'QUERY': { const t0 = performance.now(); d.target.scrollTop = +valueAt(k); const b = d.queried.getBoundingClientRect(); d.queryMs = performance.now() - t0; d.sink += b.y; return true; }
        case 'WHEEL': { const n = notchesAt(k); if (!n) return false; d.sent = send({ type: 'wheel', x: wheelAt[0], y: wheelAt[1], dy: n * NOTCH }); return true; }
        case 'TEXT': d.target.firstChild.data = valueAt(k); return true;
        case 'STYLE': d.target.setAttribute('style', valueAt(k)); return true;
        case 'CHILD':
          if ((k & 1) === 0) {
            if (S.values.length === 0) { d.inserted = doc.createElement('li'); d.inserted.textContent = 'inserted ' + k; }
            else { d.inserted = d.anchor.cloneNode(true); d.inserted.removeAttribute('id'); }
            d.parent.insertBefore(d.inserted, d.anchor);
          } else if (d.inserted) { d.parent.removeChild(d.inserted); d.inserted = null; }
          return true;
        case 'RESIZE': d.width = S.width - (k & 1); d.frame.style.width = d.width + 'px'; return true;
      }
      throw new Error(S.input);
    };
    d.observe = () => {
      switch (S.input) {
        case 'HOVER': return pick(doc, S.targets[0]).matches(':hover') + '/' + pick(doc, S.targets[1]).matches(':hover');
        case 'SCROLL': case 'WHEEL': case 'QUERY': return String(Math.round(d.target.scrollTop));
        case 'TEXT': return d.target.firstChild.textContent;
        case 'STYLE': return String(d.target.getAttribute('style'));
        case 'CHILD': return String(d.parent.childElementCount);
        case 'RESIZE': return String(view.innerWidth);
      }
      return '';
    };
    d.endState = () => S.input === 'HOVER' ? 'hover=' + pick(doc, S.targets[1]).matches(':hover')
      : S.input === 'CHILD' ? 'children=' + d.parent.childElementCount
      : S.input === 'RESIZE' ? 'width=' + d.width
      : S.input === 'STYLE' ? 'style=' + d.target.getAttribute('style')
      : S.input === 'TEXT' ? 'text=' + d.target.firstChild.textContent : '';
    // ページから見える寸法と倍率（幅を変える場面は iframe の中の窓。本エンジンのビューと同じ）
    d.viewState = () => ({ width: view.innerWidth, height: view.innerHeight, dpr: view.devicePixelRatio });
    return d;
  };`;
}

/** 文書を配る（幅を変える場面は / が iframe の頁、/doc が文書）。 */
function serve(S, docBytes, onReady) {
  const srv = http.createServer((req, res) => {
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    if (S.input === 'QUERY') {
      // 問いは 1 回 10 µs 前後で、隔離していない頁の performance.now() は 100 µs 刻み（ほとんどが 0 か 0.1 ms）。隔離すると 5 µs 刻みになる
      res.setHeader('Cross-Origin-Opener-Policy', 'same-origin');
      res.setHeader('Cross-Origin-Embedder-Policy', 'require-corp');
    }
    if (S.input === 'RESIZE' && !req.url.startsWith('/doc')) { res.end(resizePage(S)); return; }
    res.end(docBytes);
  });
  srv.listen(0, '127.0.0.1', () => onReady(srv, srv.address().port));
  return srv;
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

/**
 * Chrome を起動して最初のタブに CDP で繋ぐ。返す口: send(method, params)・ev(式)・on(method, fn)（CDP の知らせ）・version・gpu・flags・
 * close(code)（Chrome と配信を止めて終わる）。
 */
async function launch(S, srv, timeoutMs) {
  const dbg = 9300 + Math.floor(Math.random() * 500);
  const prof = fs.mkdtempSync(path.join(os.tmpdir(), 'bench-prof-'));
  const flags = [...FLAGS];
  if (S.mode === 'soft') flags.push('--disable-gpu');
  const args = ['--headless=new', '--no-first-run', '--no-default-browser-check', '--user-data-dir=' + prof, `--window-size=${S.width},${S.height}`,
    '--remote-debugging-port=' + dbg, '--remote-allow-origins=*', ...flags, 'about:blank'];
  const child = cp.spawn(CHROME, args, { stdio: 'ignore' });
  let ws;
  const close = code => { try { ws && ws.close(); } catch (e) { } child.kill(); srv.close(); try { fs.rmSync(prof, { recursive: true, force: true }); } catch (e) { } process.exit(code); };
  setTimeout(() => { console.error('TIMEOUT'); close(3); }, timeoutMs);
  let tabs;
  for (let i = 0; i < 75; i++) {
    try { tabs = await (await fetch(`http://127.0.0.1:${dbg}/json`)).json(); if (tabs.find(t => t.type === 'page')) break; } catch (e) { }
    await sleep(200);
  }
  const version = await (await fetch(`http://127.0.0.1:${dbg}/json/version`)).json();
  const tab = tabs.find(t => t.type === 'page');
  ws = new WebSocket(tab.webSocketDebuggerUrl);
  await new Promise(r => ws.onopen = r);
  let id = 0;
  const pend = new Map(), handlers = new Map();
  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const i = ++id; pend.set(i, { resolve, reject }); ws.send(JSON.stringify({ id: i, method, params }));
  });
  ws.onmessage = m => {
    const o = JSON.parse(m.data);
    if (o.id && pend.has(o.id)) { const p = pend.get(o.id); pend.delete(o.id); o.error ? p.reject(new Error(o.error.message)) : p.resolve(o.result); }
    else if (o.method && handlers.has(o.method)) handlers.get(o.method)(o.params);
  };
  const on = (method, fn) => handlers.set(method, fn);
  const ev = async e => (await send('Runtime.evaluate', { expression: e, returnByValue: true, awaitPromise: true })).result.value;
  await send('Page.enable');
  await send('Runtime.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: S.width, height: S.height, deviceScaleFactor: S.dpr, mobile: false });
  const sys = await send('SystemInfo.getInfo').catch(() => null);
  const gpu = sys && sys.gpu && sys.gpu.devices && sys.gpu.devices[0] ? (sys.gpu.devices[0].deviceString + ' ' + sys.gpu.devices[0].driverVersion).trim() : '';
  return { send, ev, on, close, version, gpu, flags: flags.join(' ') };
}

/** 記録の env（本エンジン側の BenchEnv と同じ欄）。 */
function env(c) {
  return { os: os.type() + ' ' + os.release() + ' ' + os.arch(), cpu: os.cpus()[0].model.trim(), logicalCpus: os.cpus().length,
    runtime: c.version.Browser, gpu: c.gpu, date: new Date().toLocaleDateString('sv-SE'), flags: c.flags };
}

/** 文書を開いて load とページの準備（駆動の ready）を待つ。 */
async function navigate(c, url, readyExpr) {
  let loaded;
  const l = new Promise(r => loaded = r);
  c.on('Page.loadEventFired', () => loaded());
  await c.send('Page.navigate', { url });
  await l;
  for (let i = 0; i < 100 && !(await c.ev(readyExpr)); i++) await sleep(100);
}

// ---- PNG（Chrome の画面写し。8 ビットの RGB / RGBA、飛び越しなし）----
function decodePng(buf) {
  if (buf.readUInt32BE(0) !== 0x89504e47) throw new Error('PNG ではない');
  let p = 8, w = 0, h = 0, type = 0, depth = 0, inter = 0;
  const idat = [];
  while (p < buf.length) {
    const len = buf.readUInt32BE(p), kind = buf.toString('ascii', p + 4, p + 8), data = buf.subarray(p + 8, p + 8 + len);
    if (kind === 'IHDR') { w = data.readUInt32BE(0); h = data.readUInt32BE(4); depth = data[8]; type = data[9]; inter = data[12]; }
    else if (kind === 'IDAT') idat.push(data);
    else if (kind === 'IEND') break;
    p += 12 + len;
  }
  if (depth !== 8 || inter !== 0 || (type !== 2 && type !== 6)) throw new Error(`扱えない PNG（深さ ${depth}・種類 ${type}・飛び越し ${inter}）`);
  const bpp = type === 6 ? 4 : 3, stride = w * bpp, raw = zlib.inflateSync(Buffer.concat(idat)), out = Buffer.alloc(w * h * 4);
  let prev = Buffer.alloc(stride), cur = Buffer.alloc(stride);
  for (let y = 0; y < h; y++) {
    const f = raw[y * (stride + 1)], row = raw.subarray(y * (stride + 1) + 1, (y + 1) * (stride + 1));
    for (let i = 0; i < stride; i++) {
      const a = i >= bpp ? cur[i - bpp] : 0, b = prev[i], c = i >= bpp ? prev[i - bpp] : 0;
      let v = row[i];
      if (f === 1) v += a; else if (f === 2) v += b; else if (f === 3) v += (a + b) >> 1;
      else if (f === 4) { const pp = a + b - c, pa = Math.abs(pp - a), pb = Math.abs(pp - b), pc = Math.abs(pp - c); v += pa <= pb && pa <= pc ? a : pb <= pc ? b : c; }
      cur[i] = v & 255;
    }
    for (let x = 0; x < w; x++) {
      out[(y * w + x) * 4] = cur[x * bpp]; out[(y * w + x) * 4 + 1] = cur[x * bpp + 1]; out[(y * w + x) * 4 + 2] = cur[x * bpp + 2];
      out[(y * w + x) * 4 + 3] = bpp === 4 ? cur[x * bpp + 3] : 255;
    }
    [prev, cur] = [cur, prev];
  }
  return { w, h, rgba: out };
}

/** 画素を CSS px で cellPx 四方の升の平均の色（白の上に重ねた 0xRRGGBB）にする（本エンジン側の CheckRecord.cells と同じ式）。 */
function cellsOf(img, dpr, cssW, cssH, cellPx) {
  const cols = Math.ceil(cssW / cellPx), rows = Math.ceil(cssH / cellPx), out = new Array(cols * rows);
  for (let cy = 0; cy < rows; cy++) {
    const y0 = Math.floor(cy * cellPx * dpr), y1 = Math.min(img.h, Math.floor((cy + 1) * cellPx * dpr));
    for (let cx = 0; cx < cols; cx++) {
      const x0 = Math.floor(cx * cellPx * dpr), x1 = Math.min(img.w, Math.floor((cx + 1) * cellPx * dpr));
      let r = 0, g = 0, b = 0, n = 0;
      for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) {
        const i = (y * img.w + x) * 4, a = img.rgba[i + 3], under = 255 - a;
        r += Math.floor(img.rgba[i] * a / 255) + under; g += Math.floor(img.rgba[i + 1] * a / 255) + under; b += Math.floor(img.rgba[i + 2] * a / 255) + under;
        n++;
      }
      out[cy * cols + cx] = n === 0 ? 0xffffff : (Math.min(255, Math.floor(r / n)) << 16 | Math.min(255, Math.floor(g / n)) << 8 | Math.min(255, Math.floor(b / n)));
    }
  }
  return { cols, rows, cells: out };
}

module.exports = { CHROME, FLAGS, loadScenario, resizePage, pageCommon, serve, launch, env, navigate, sleep, decodePng, cellsOf };
