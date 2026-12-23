// contenteditable の移動・選択の文字列・範囲の削除を、実機の Chrome のキー入力（CDP）で取り、
// core/src/test/resources/contenteditable/chrome-navigation.txt の形で標準出力へ書く（M6f-11）。
//   node scripts/contenteditable-navigation.mjs [chrome の場所] > core/src/test/resources/contenteditable/chrome-navigation.txt
// 利用者のクリップボードには触れない（コピーの文字列は Selection.toString() で取る。Chrome はどちらも同じ走査で作る）。
import { spawn } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const chrome = process.argv[2] ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const profile = mkdtempSync(join(tmpdir(), 'ce-nav-'));

const LINES = '<div>one</div><div><br></div><div>two</div><div>three</div>';
const DOCS = {
  lines: LINES,
  two: '<div>ab</div><div>cd</div>',
  typed: 'ab<div>cd</div><div>ef</div>',
  paragraphs: '<p>ab</p><p>cd</p>',
  br: 'ab<br>cd',
  brbr: 'ab<br><br>cd',
  inline: '<div>a<b>b</b>c</div><div><i>d</i>e</div>',
  nested: '<div><div>ab</div><div>cd</div></div><div>ef</div>',
  list: '<ul><li>ab</li><li>cd</li></ul>',
  trailingBr: '<div>ab<br></div><div>cd</div>',
  empties: '<div>ab</div><div><br></div><div><br></div><div>cd</div>',
  spaced: '<div>ab</div>\n  <div>cd</div>',
  words: '<div>aa bb</div><div>cc dd</div>',
  firstEmpty: '<div><br></div><div>ab</div>',
  lastEmpty: '<div>ab</div><div><br></div>',
  one: '<div>ab</div>',
  text: 'ab',
  pre: '<div style="white-space:pre-wrap">ab\n\ncd</div><div>ef</div>',
  preEnd: '<div style="white-space:pre-wrap">ab\n\n</div><div>ef</div>',
};
const KEYS = { ArrowLeft: 37, ArrowUp: 38, ArrowRight: 39, ArrowDown: 40, Home: 36, End: 35, Enter: 13, Backspace: 8, Delete: 46 };

const child = spawn(chrome, ['--headless=new', '--disable-gpu', '--no-first-run', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
try {
  const ws = await new Promise((ok, bad) => {
    let log = '';
    child.stderr.on('data', d => { log += d; const m = /DevTools listening on (ws:\S+)/.exec(log); if (m) ok(m[1]); });
    child.on('exit', () => bad(new Error('Chrome が終わった: ' + log)));
  });
  const port = new URL(ws).port;
  const capture = async mode => {
  const page = await (await fetch(`http://127.0.0.1:${port}/json/new?about:blank`, { method: 'PUT' })).json();
  const sock = new WebSocket(page.webSocketDebuggerUrl);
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
    const r = await send('Runtime.evaluate', { expression, returnByValue: true });
    if (r.exceptionDetails) throw new Error(expression + '\n' + JSON.stringify(r.exceptionDetails));
    return r.result.value;
  };
  const key = async (name, mods) => {
    const p = { key: name, code: name, windowsVirtualKeyCode: KEYS[name], modifiers: mods };
    if (name === 'Enter') await send('Input.dispatchKeyEvent', { type: 'keyDown', text: '\r', ...p });
    else await send('Input.dispatchKeyEvent', { type: 'rawKeyDown', ...p });
    await send('Input.dispatchKeyEvent', { type: 'keyUp', ...p });
  };
  await send('Emulation.setFocusEmulationEnabled', { enabled: true });
  await js(`document.write("<!DOCTYPE html><body style='margin:0;font:16px sans-serif'><div id=host style='width:300px'></div>"); document.close();
    window.host = document.getElementById('host');
    window.pathOf = (n, o) => { const s = []; while (n !== host) { s.unshift([...n.parentNode.childNodes].indexOf(n)); n = n.parentNode; } return (s.join('/') || '.') + ':' + o; };
    window.at = p => { const [path, o] = p.split(':'); let n = host; if (path !== '.') for (const i of path.split('/')) n = n.childNodes[+i]; return [n, +o]; };
    window.put = (mode, html, a, f) => { host.contentEditable = mode; host.innerHTML = html; host.focus(); getSelection().setBaseAndExtent(...at(a), ...at(f)); };
    window.now = () => { const s = getSelection(), a = pathOf(s.anchorNode, s.anchorOffset), f = pathOf(s.focusNode, s.focusOffset); return a === f ? f : a + '->' + f; };
    window.edge = end => { let last = null; const w = document.createTreeWalker(host, NodeFilter.SHOW_ALL); for (let n; n = w.nextNode();) {
        const br = n.nodeName === 'BR', text = n.nodeType === 3 && n.data.trim(); if (!br && !text) continue;
        const p = br ? pathOf(n.parentNode, [...n.parentNode.childNodes].indexOf(n)) : pathOf(n, end ? n.length : 0); if (!end) return p; last = p; } return last; };`);
  const q = JSON.stringify;
  const out = [];
  const row = (...c) => out.push(c.map(x => String(x).replaceAll('\n', '\\n')).join('\t'));
  const walk = async (mode, id, html, name, mods, label, count, fromEnd) => {
    await js(`put(${q(mode)}, ${q(html)}, '.:0', '.:0')`);
    const start = await js(`edge(${fromEnd})`);
    await js(`put(${q(mode)}, ${q(html)}, ${q(start)}, ${q(start)})`);
    const seen = [];
    for (let i = 0; i < count; i++) { await key(name, mods); seen.push(await js('now()')); }
    row(mode, id, html, start, 'walk', label, seen.join(' '));
    return seen;
  };
    for (const [id, html] of Object.entries(DOCS)) {
      const n = 3 + html.replace(/<[^>]*>/g, '').trim().length + (html.match(/<(div|p|li|br)/g) ?? []).length;
      const right = await walk(mode, id, html, 'ArrowRight', 0, 'ArrowRight', n, false);
      await walk(mode, id, html, 'ArrowLeft', 0, 'ArrowLeft', n, true);
      await walk(mode, id, html, 'ArrowDown', 0, 'ArrowDown', 5, false);
      await walk(mode, id, html, 'ArrowUp', 0, 'ArrowUp', 5, true);
      await walk(mode, id, html, 'ArrowRight', 8, 'Shift+ArrowRight', n, false);
      await walk(mode, id, html, 'ArrowLeft', 8, 'Shift+ArrowLeft', n, true);
      await walk(mode, id, html, 'ArrowRight', 2, 'Ctrl+ArrowRight', 6, false);
      await walk(mode, id, html, 'ArrowLeft', 2, 'Ctrl+ArrowLeft', 6, true);
      await walk(mode, id, html, 'End', 0, 'End', 1, false);
      await walk(mode, id, html, 'Home', 0, 'Home', 1, true);
      // 止まる位置の全ての組の、選択の文字列と範囲の削除
      const stops = [...new Set([await js(`(put(${q(mode)}, ${q(html)}, '.:0', '.:0'), edge(false))`), ...right])];
      for (let a = 0; a < stops.length; a++) for (let b = a + 1; b < stops.length; b++) {
        await js(`put(${q(mode)}, ${q(html)}, ${q(stops[a])}, ${q(stops[b])})`);
        row(mode, id, html, stops[a] + '->' + stops[b], 'text', '', q(await js('getSelection().toString()')));
        await key('Delete', 0);
        row(mode, id, html, stops[a] + '->' + stops[b], 'delete', '', q(await js('host.innerHTML')) + ' ' + await js('now()'));
      }
      await js(`put(${q(mode)}, ${q(html)}, '.:0', '.:0'); getSelection().selectAllChildren(host)`);
      row(mode, id, html, 'all', 'text', '', q(await js('getSelection().toString()')));
      await key('Delete', 0);
      row(mode, id, html, 'all', 'delete', '', q(await js('host.innerHTML')) + ' ' + await js('now()'));
      // それぞれの位置で 1 文字消す・打つ
      for (const s of stops) for (const [op, k] of [['Backspace', 0], ['Delete', 0], ['Ctrl+Backspace', 2], ['Ctrl+Delete', 2], ['type', 0]]) {
        await js(`put(${q(mode)}, ${q(html)}, ${q(s)}, ${q(s)})`);
        if (op !== 'type') await key(op.replace('Ctrl+', ''), k); else await send('Input.insertText', { text: 'X' });
        row(mode, id, html, s, 'edit', op, q(await js('host.innerHTML')) + ' ' + await js('now()'));
      }
    }
  const browser = (await send('Browser.getVersion')).product;
  sock.close();
  return { browser, out };
  };
  const [rich, plain] = await Promise.all(['true', 'plaintext-only'].map(capture)); // 頁を分けて並べて取る
  console.log('# contenteditable の移動・選択の文字列・削除の Chrome の実測（M6f-11。scripts/contenteditable-navigation.mjs が書く）');
  console.log('# Browser: ' + rich.browser);
  console.log('# Format: mode<TAB>id<TAB>html<TAB>start<TAB>kind<TAB>op<TAB>result（html の改行は \\n。result の文字列は JSON）');
  console.log([...rich.out, ...plain.out].join('\n'));
} finally {
  child.kill();
  await new Promise(ok => child.exitCode !== null ? ok() : child.on('exit', ok));
  try { rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 }); } catch { /* Chrome がまだ握っている */ }
}
