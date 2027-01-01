// contenteditable の操作の並びを実機の Chrome で動かし、結果を表へ書く（BX-381）。表は場合の一覧も兼ねる: 場合を足すときは、結果の無い塊を書き足してから走らせる。
//   node scripts/chrome-recordings/contenteditable-operations.mjs [chrome の場所] [表]   … 表の既定は core/src/test/resources/chrome_comparison/contenteditable/chrome-operations.txt
//
// 塊の形（空行で区切る。=> より後ろは、この道具が書く。html の改行は \n、文字の参照は HTML のまま）:
//   <名前>
//   mode plaintext-only            … 省略なら true
//   css <規則>                     … 省略なら無し
//   body <編集の根を含む本文>      … 省略なら幅 300px の div。編集の根は id=host
//   html <根の中身>               … 終わりの空白は &#32;（結果も同じ）
//   at 0/0:2 => <p>ab[]</p>        … 選択の始め（子の番号を / でつないだ節と、中の位置）。a->f なら範囲
//   Enter => <p>ab</p><p>[]<br></p>
// 操作: キー（Enter・Shift+Enter・Ctrl+z・ArrowUp …）/ type X（文字の入力）/ char X（キーとしての 1 文字）/ insert "a\nb"（JSON の文字列）/
//   ime X・imeCommit X・imeCancel / click x,y / at a->f / caret（キャレットの矩形。画面を撮って測る）
// 結果の [ と ] は選択の始点と終点（文字の節の中。要素の子の間なら { と }）。書体は試験と同じ Ahem（1 字が 16px 四方）。
import { spawn } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { inflateSync } from 'node:zlib';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] || 'core/src/test/resources/chrome_comparison/contenteditable/chrome-operations.txt';
const PAGES = 4; // 頁を分けて並べて取る
const FONT = readFileSync('core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf').toString('base64');
const KEYS = { ArrowLeft: 37, ArrowUp: 38, ArrowRight: 39, ArrowDown: 40, Home: 36, End: 35, Enter: 13, Backspace: 8, Delete: 46, Tab: 9, a: 65, y: 89, z: 90 };
const FIELDS = ['mode', 'css', 'body', 'html'];

function read(text) {
  const head = [], cases = [];
  for (const block of text.replaceAll('\r', '').split(/\n\n+/)) {
    const lines = block.split('\n').filter(l => l !== '');
    if (lines.length === 0) continue;
    if (lines[0].startsWith('#')) { head.push(...lines); continue; }
    const c = { name: lines[0], mode: 'true', css: '', body: '', html: '', ops: [] };
    for (const l of lines.slice(1)) {
      const word = l.split(' ', 1)[0];
      if (FIELDS.includes(word)) c[word] = l.slice(word.length + 1);
      else c.ops.push(l.split(' => ', 1)[0].replace(/ =>$/, ''));
    }
    if (!c.ops[0]?.startsWith('at ')) throw new Error(c.name + ': 始めは at');
    cases.push(c);
  }
  return { head, cases };
}

function write({ head, cases }, browser) {
  const out = [head.map(l => l.startsWith('# Browser:') ? '# Browser: ' + browser : l).join('\n')];
  for (const c of cases) {
    const lines = [c.name];
    for (const f of FIELDS) if (f === 'html' || c[f] !== '' && !(f === 'mode' && c.mode === 'true')) lines.push(c[f] === '' ? f : f + ' ' + c[f]);
    c.ops.forEach((op, i) => lines.push(op + ' => ' + c.results[i]));
    out.push(lines.join('\n'));
  }
  return out.join('\n\n') + '\n';
}

function png(b64) { // 8 bit の RGB(A)・インターレースなし
  const b = Buffer.from(b64, 'base64'), parts = [];
  let p = 8, w, h, ch;
  while (p < b.length) {
    const n = b.readUInt32BE(p), t = b.toString('latin1', p + 4, p + 8), d = b.subarray(p + 8, p + 8 + n);
    if (t === 'IHDR') { w = d.readUInt32BE(0); h = d.readUInt32BE(4); ch = d[9] === 6 ? 4 : 3; } else if (t === 'IDAT') parts.push(d);
    p += 12 + n;
  }
  const raw = inflateSync(Buffer.concat(parts)), s = w * ch, px = Buffer.alloc(s * h);
  for (let y = 0; y < h; y++) {
    const f = raw[y * (s + 1)];
    for (let x = 0; x < s; x++) {
      const a = x >= ch ? px[y * s + x - ch] : 0, u = y ? px[(y - 1) * s + x] : 0, c = y && x >= ch ? px[(y - 1) * s + x - ch] : 0;
      let v = raw[y * (s + 1) + 1 + x];
      if (f === 1) v += a;
      else if (f === 2) v += u;
      else if (f === 3) v += (a + u) >> 1;
      else if (f === 4) { const q = a + u - c, A = Math.abs(q - a), U = Math.abs(q - u), C = Math.abs(q - c); v += A <= U && A <= C ? a : U <= C ? u : c; }
      px[y * s + x] = v & 255;
    }
  }
  return { w, h, at: (x, y) => { const i = (y * w + x) * ch; return [px[i], px[i + 1], px[i + 2]]; } };
}

const page = c => `<!DOCTYPE html><style>@font-face{font-family:Ahem;src:url(data:font/ttf;base64,${FONT})}*{caret-color:#f00;caret-animation:manual;outline:none}${c.css}</style>`
  + `<body style='margin:0;font:16px Ahem'>` + (c.body || `<div id=host style='width:300px'></div>`).replaceAll('\\n', '\n');

const HELPERS = `
  window.host = document.getElementById('host');
  window.at = p => { const [path, o] = p.split(':'); let n = host; if (path !== '.') for (const i of path.split('/')) n = n.childNodes[+i]; return [n, +o]; };
  window.pick = p => { const [a, f = a] = p.split('->'); getSelection().setBaseAndExtent(...at(a), ...at(f)); };
  window.show = () => {
    const s = getSelection(), esc = t => t.replaceAll('\\n', '\\\\n').replaceAll('\\t', '\\\\t').replace(/ $/, '&#32;');
    if (!s.anchorNode || !host.contains(s.anchorNode) || !host.contains(s.focusNode)) return esc(host.innerHTML) + ' (outside)';
    const copy = host.cloneNode(true);
    const twin = n => { const path = []; for (; n !== host; n = n.parentNode) path.unshift([...n.parentNode.childNodes].indexOf(n)); return path.reduce((c, i) => c.childNodes[i], copy); };
    const put = (n, o, text, box) => n.nodeType === 1 ? n.insertBefore(document.createTextNode(box), n.childNodes[o] ?? null) : n.insertData(o, text);
    const a = twin(s.anchorNode), f = twin(s.focusNode), i = s.anchorOffset, k = s.focusOffset;
    if (a === f && i === k) put(a, i, '[]', '{}');
    else if (a === f && i > k) { put(a, i, '[', '{'); put(f, k, ']', '}'); }
    else { put(f, k, ']', '}'); put(a, i, '[', '{'); }
    return esc(copy.innerHTML);
  };`;

const profile = mkdtempSync(join(tmpdir(), 'ce-ops-'));
const child = spawn(chrome, ['--headless=new', '--disable-gpu', '--no-first-run', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
try {
  const ws = await new Promise((ok, bad) => {
    let log = '';
    child.stderr.on('data', d => { log += d; const m = /DevTools listening on (ws:\S+)/.exec(log); if (m) ok(m[1]); });
    child.on('exit', () => bad(new Error('Chrome が終わった: ' + log)));
  });
  const port = new URL(ws).port, all = read(readFileSync(table, 'utf8')), left = [...all.cases];
  let browser = '';
  const worker = async () => {
    const tab = await (await fetch(`http://127.0.0.1:${port}/json/new?about:blank`, { method: 'PUT' })).json();
    const sock = new WebSocket(tab.webSocketDebuggerUrl);
    await new Promise(ok => sock.addEventListener('open', ok));
    let next = 1;
    const waiting = new Map();
    sock.addEventListener('message', e => { const m = JSON.parse(e.data); waiting.get(m.id)?.(m); waiting.delete(m.id); });
    const send = (method, params = {}) => new Promise((ok, bad) => {
      const id = next++;
      waiting.set(id, m => m.error ? bad(new Error(method + ': ' + m.error.message)) : ok(m.result));
      sock.send(JSON.stringify({ id, method, params }));
    });
    const js = async expression => {
      const r = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true });
      if (r.exceptionDetails) throw new Error(expression.slice(0, 300) + '\n' + JSON.stringify(r.exceptionDetails));
      return r.result.value;
    };
    const key = async (name, mods) => {
      const p = { key: name, code: name, windowsVirtualKeyCode: KEYS[name], modifiers: mods };
      if (KEYS[name] === undefined) throw new Error('知らないキー ' + name);
      if (name === 'Enter') await send('Input.dispatchKeyEvent', { type: 'keyDown', text: '\r', ...p });
      else await send('Input.dispatchKeyEvent', { type: 'rawKeyDown', ...p });
      await send('Input.dispatchKeyEvent', { type: 'keyUp', ...p });
    };
    const caret = async () => {
      const shot = png((await send('Page.captureScreenshot', { format: 'png' })).data);
      let x0 = 1e9, y0 = 1e9, x1 = -1, y1 = -1;
      for (let y = 0; y < shot.h; y++) for (let x = 0; x < shot.w; x++) {
        const [r, g, b] = shot.at(x, y);
        if (r > 200 && g < 60 && b < 60) { x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y); }
      }
      return x1 < 0 ? 'none' : `${x0},${y0} ${x1 - x0 + 1}x${y1 - y0 + 1}`;
    };
    await send('Emulation.setFocusEmulationEnabled', { enabled: true });
    await send('Emulation.setDeviceMetricsOverride', { width: 400, height: 300, deviceScaleFactor: 1, mobile: false });
    browser = (await send('Browser.getVersion')).product;
    for (let c; (c = left.shift());) {
      try {
        await js(`document.open(); document.write(${JSON.stringify(page(c))}); document.close(); document.fonts.load('16px Ahem').then(() => 1)`);
        await js(HELPERS + `host.contentEditable = ${JSON.stringify(c.mode)}; host.innerHTML = ${JSON.stringify(c.html.replaceAll('\\n', '\n'))}; host.focus(); 1`);
        c.results = [];
        for (const op of c.ops) {
          const cut = op.indexOf(' '), word = cut < 0 ? op : op.slice(0, cut), rest = op.slice(word.length + 1);
          if (word === 'at') await js(`pick(${JSON.stringify(rest)})`);
          else if (word === 'type') await send('Input.insertText', { text: rest });
          else if (word === 'char') {
            await send('Input.dispatchKeyEvent', { type: 'keyDown', text: rest, key: rest });
            await send('Input.dispatchKeyEvent', { type: 'keyUp', key: rest });
          } else if (word === 'insert') await js(`document.execCommand('insertText', false, ${rest})`);
          else if (word === 'ime') await send('Input.imeSetComposition', { text: rest, selectionStart: rest.length, selectionEnd: rest.length });
          else if (word === 'imeCancel') await send('Input.imeSetComposition', { text: '', selectionStart: 0, selectionEnd: 0 });
          else if (word === 'imeCommit') await send('Input.insertText', { text: rest });
          else if (word === 'click') {
            const [x, y] = rest.split(',').map(Number);
            for (const type of ['mousePressed', 'mouseReleased']) await send('Input.dispatchMouseEvent', { type, x, y, button: 'left', clickCount: 1 });
          } else if (word !== 'caret') {
            const parts = op.split('+');
            await key(parts.at(-1), (parts.includes('Shift') ? 8 : 0) | (parts.includes('Ctrl') ? 2 : 0));
          }
          c.results.push(word === 'caret' ? await caret() : await js('show()'));
        }
      } catch (e) {
        throw new Error(c.name + ': ' + e.message);
      }
    }
    sock.close();
  };
  await Promise.all(Array.from({ length: PAGES }, worker));
  writeFileSync(table, write(all, browser));
  console.log(`${all.cases.length} 件 ${browser}`);
} finally {
  child.kill();
  await new Promise(ok => child.exitCode !== null ? ok() : child.on('exit', ok));
  try { rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 }); } catch { /* Chrome がまだ握っている */ }
}
