'use strict';
// HTML DnD の Chrome 実測参照表を撮る道具（BX-361F）。
// 使い方: node scripts/chrome-recordings/drag-and-drop-reference.js
const http = require('http');
const fs = require('fs');
const path = require('path');
const cp = require('child_process');
const os = require('os');

const CHROME = process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const DIR = path.join(__dirname, '../../core/src/test/resources/chrome_comparison/dnd');
const HTML_PATH = path.join(DIR, 'capture.html');
const OUT_PATH = path.join(DIR, 'chrome-reference.txt');

const sleep = ms => new Promise(r => setTimeout(r, ms));

async function run() {
  const htmlBytes = fs.readFileSync(HTML_PATH);
  const srv = http.createServer((req, res) => {
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.end(htmlBytes);
  });
  await new Promise(r => srv.listen(0, '127.0.0.1', r));
  const port = srv.address().port;

  const dbg = 9600 + Math.floor(Math.random() * 200);
  const prof = fs.mkdtempSync(path.join(os.tmpdir(), 'dnd-prof-'));
  const child = cp.spawn(CHROME, [
    '--headless=new', '--no-first-run', '--no-default-browser-check',
    '--disable-gpu', '--user-data-dir=' + prof,
    '--window-size=400,200', '--remote-debugging-port=' + dbg,
    '--remote-allow-origins=*', 'about:blank',
  ], { stdio: 'ignore' });

  let ws;
  try {
    let tabs;
    for (let i = 0; i < 75; i++) {
      try {
        tabs = await (await fetch(`http://127.0.0.1:${dbg}/json`)).json();
        if (tabs.find(t => t.type === 'page')) break;
      } catch (e) {}
      await sleep(150);
    }
    const version = await (await fetch(`http://127.0.0.1:${dbg}/json/version`)).json();
    const tab = tabs.find(t => t.type === 'page');
    ws = new WebSocket(tab.webSocketDebuggerUrl);
    await new Promise(r => ws.onopen = r);

    let seq = 0;
    const pend = new Map(), handlers = new Map();
    const send = (method, params = {}) => new Promise((resolve, reject) => {
      const i = ++seq;
      pend.set(i, { resolve, reject });
      ws.send(JSON.stringify({ id: i, method, params }));
    });
    ws.onmessage = m => {
      const o = JSON.parse(m.data);
      if (o.id && pend.has(o.id)) {
        const p = pend.get(o.id);
        pend.delete(o.id);
        o.error ? p.reject(new Error(o.error.message)) : p.resolve(o.result);
      } else if (o.method && handlers.has(o.method)) {
        handlers.get(o.method)(o.params);
      }
    };
    const ev = async expr => {
      const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
      if (r.exceptionDetails) throw new Error('Eval failed: ' + JSON.stringify(r.exceptionDetails));
      return r.result.value;
    };

    await send('Page.enable');
    await send('Runtime.enable');
    let loaded;
    const waitLoad = new Promise(r => loaded = r);
    handlers.set('Page.loadEventFired', () => loaded());
    await send('Page.navigate', { url: `http://127.0.0.1:${port}/` });
    await waitLoad;

    const lines = [
      `# HTML Drag and Drop Chrome reference capture (BX-361F)`,
      `# Browser: ${version.Browser}`,
      `# Platform: ${os.type()} ${os.release()} ${os.arch()}`,
      `# Date: ${new Date().toISOString()}`,
      `# Format: section<TAB>key<TAB>value`,
      ``,
    ];

    for (const row of await ev('window.__dnd.probeDraggable()')) {
      const eq = row.indexOf('=');
      lines.push(`draggable\t${row.slice(0, eq)}\t${row.slice(eq + 1)}`);
    }
    for (const row of await ev('window.__dnd.probeSyntheticStore()')) {
      const eq = row.indexOf('=');
      lines.push(`store\t${row.slice(0, eq)}\t${row.slice(eq + 1)}`);
    }

    // CDP Input.dispatchDragEvent による enter/over/drop の検証
    await ev(`window.__dnd.setupEvents('copyMove', 'copy', true)`);
    const dragData = { items: [{ mimeType: 'text/plain', data: 'payload' }], dragOperationsMask: 3 };
    await send('Input.dispatchDragEvent', { type: 'dragEnter', x: 180, y: 30, data: dragData });
    await send('Input.dispatchDragEvent', { type: 'dragOver', x: 180, y: 30, data: dragData });
    await send('Input.dispatchDragEvent', { type: 'drop', x: 180, y: 30, data: dragData });
    lines.push(`cdp_events\tdrop_copy\t${(await ev('window.__dnd.getEvents()')).join(' ; ')}`);

    await ev(`window.__dnd.setupEvents('copyMove', 'move', false)`);
    await send('Input.dispatchDragEvent', { type: 'dragEnter', x: 180, y: 30, data: dragData });
    await send('Input.dispatchDragEvent', { type: 'dragOver', x: 180, y: 30, data: dragData });
    await send('Input.dispatchDragEvent', { type: 'dragCancel', x: 10, y: 10, data: dragData });
    lines.push(`cdp_events\tuncanceled_cancel\t${(await ev('window.__dnd.getEvents()')).join(' ; ')}`);

    fs.writeFileSync(OUT_PATH, lines.join('\n') + '\n', 'utf8');
    console.log(`Wrote ${OUT_PATH} (${lines.length} lines, ${version.Browser})`);
  } finally {
    try { ws && ws.close(); } catch (e) {}
    child.kill();
    srv.close();
    try { fs.rmSync(prof, { recursive: true, force: true }); } catch (e) {}
  }
}

run().catch(err => {
  console.error(err);
  process.exit(1);
});
