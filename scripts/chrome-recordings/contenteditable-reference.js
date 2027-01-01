'use strict';
// contenteditable の Chrome の実測表を撮る道具（BX-361E）。
// 使い方: node scripts/chrome-recordings/contenteditable-reference.js
const http = require('http');
const fs = require('fs');
const path = require('path');
const cp = require('child_process');
const os = require('os');

const CHROME = process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const DIR = path.join(__dirname, '../../core/src/test/resources/chrome_comparison/contenteditable');
const HTML_PATH = path.join(DIR, 'capture.html');
const OUT_PATH = path.join(DIR, 'chrome-reference.txt');

const sleep = ms => new Promise(r => setTimeout(r, ms));

const CASES = [
  { id: 'insert_text', html: 'hello', a: ['0', 2], f: ['0', 2], ops: [['type', 'X']] },
  { id: 'insert_text_empty', html: '', a: ['.', 0], f: ['.', 0], ops: [['type', 'a']] },
  { id: 'insert_text_replaces_selection', html: 'hello', a: ['0', 1], f: ['0', 4], ops: [['type', 'Z']] },
  { id: 'delete_backward', html: 'hello', a: ['0', 3], f: ['0', 3], ops: [['key', 'Backspace', 'Backspace', 8, 0]] },
  { id: 'delete_backward_at_start', html: 'hello', a: ['0', 0], f: ['0', 0], ops: [['key', 'Backspace', 'Backspace', 8, 0]] },
  { id: 'delete_forward', html: 'hello', a: ['0', 2], f: ['0', 2], ops: [['key', 'Delete', 'Delete', 46, 0]] },
  { id: 'delete_forward_at_end', html: 'hello', a: ['0', 5], f: ['0', 5], ops: [['key', 'Delete', 'Delete', 46, 0]] },
  { id: 'delete_word_backward', html: 'hello world', a: ['0', 11], f: ['0', 11], ops: [['key', 'Backspace', 'Backspace', 8, 2, ['deleteWordBackward']]] },
  { id: 'delete_word_forward', html: 'hello world', a: ['0', 0], f: ['0', 0], ops: [['key', 'Delete', 'Delete', 46, 2, ['deleteWordForward']]] },
  { id: 'enter_split_mid', html: 'hello world', a: ['0', 5], f: ['0', 5], ops: [['enter', 0]] },
  { id: 'enter_split_end', html: 'hello', a: ['0', 5], f: ['0', 5], ops: [['enter', 0]] },
  { id: 'enter_split_start', html: 'hello', a: ['0', 0], f: ['0', 0], ops: [['enter', 0]] },
  { id: 'enter_split_in_div', html: '<div>hello</div>', a: ['0/0', 2], f: ['0/0', 2], ops: [['enter', 0]] },
  { id: 'enter_split_empty', html: '', a: ['.', 0], f: ['.', 0], ops: [['enter', 0]] },
  { id: 'shift_enter_mid', html: 'hello', a: ['0', 2], f: ['0', 2], ops: [['enter', 8]] },
  { id: 'shift_enter_end', html: 'hello', a: ['0', 5], f: ['0', 5], ops: [['enter', 8]] },
  { id: 'delete_across_nodes', html: '<b>foo</b><i>bar</i>', a: ['0/0', 1], f: ['1/0', 2], ops: [['key', 'Backspace', 'Backspace', 8, 0]] },
  { id: 'delete_across_blocks', html: '<div>alpha</div><div>beta</div>', a: ['0/0', 2], f: ['1/0', 2], ops: [['key', 'Backspace', 'Backspace', 8, 0]] },
  { id: 'delete_backward_merge_blocks', html: '<div>alpha</div><div>beta</div>', a: ['1/0', 0], f: ['1/0', 0], ops: [['key', 'Backspace', 'Backspace', 8, 0]] },
  { id: 'delete_forward_merge_blocks', html: '<div>alpha</div><div>beta</div>', a: ['0/0', 5], f: ['0/0', 5], ops: [['key', 'Delete', 'Delete', 46, 0]] },
  { id: 'paste_plain_single', html: 'hello', a: ['0', 2], f: ['0', 2], ops: [['paste', 'XYZ']] },
  { id: 'paste_plain_multiline', html: 'hello', a: ['0', 2], f: ['0', 2], ops: [['paste', 'line1\nline2']] },
  { id: 'ime_composition', html: 'ab', a: ['0', 1], f: ['0', 1], ops: [
    ['ime', 'にほん', 3],
    ['ime', '日本', 2],
    ['imeCommit', '日本'],
  ] },
  { id: 'undo_redo_insert', html: 'hello', a: ['0', 2], f: ['0', 2], ops: [
    ['type', 'X'],
    ['cmd', 'z', 'KeyZ', 90, 2, 'undo'],
    ['cmd', 'y', 'KeyY', 89, 2, 'redo'],
  ] },
  { id: 'undo_redo_delete', html: 'hello', a: ['0', 3], f: ['0', 3], ops: [
    ['key', 'Backspace', 'Backspace', 8, 0],
    ['cmd', 'z', 'KeyZ', 90, 2, 'undo'],
    ['cmd', 'y', 'KeyY', 89, 2, 'redo'],
  ] },
  { id: 'undo_redo_enter', html: 'hello', a: ['0', 2], f: ['0', 2], ops: [
    ['enter', 0],
    ['cmd', 'z', 'KeyZ', 90, 2, 'undo'],
    ['cmd', 'y', 'KeyY', 89, 2, 'redo'],
  ] },
  { id: 'beforeinput_prevent', html: 'hello', a: ['0', 2], f: ['0', 2], prevent: true, ops: [['type', 'X']] },
];

function fmtEvents(evs) {
  if (!evs.length) return '(none)';
  return evs.map(e => {
    if (e.type.startsWith('composition')) return `${e.type}(data=${JSON.stringify(e.data)})`;
    return `${e.type}(type=${e.inputType},data=${JSON.stringify(e.data)},comp=${e.isComposing},cancel=${e.cancelable},ranges=${e.targetRanges || '[]'})`;
  }).join('; ');
}

function escapeField(s) {
  return String(s).replace(/\\/g, '\\\\').replace(/\t/g, '\\t').replace(/\n/g, '\\n').replace(/\r/g, '\\r');
}

async function run() {
  const htmlBytes = fs.readFileSync(HTML_PATH);
  const srv = http.createServer((req, res) => {
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.end(htmlBytes);
  });
  await new Promise(r => srv.listen(0, '127.0.0.1', r));
  const port = srv.address().port;

  const dbg = 9400 + Math.floor(Math.random() * 400);
  const prof = fs.mkdtempSync(path.join(os.tmpdir(), 'ce-prof-'));
  const child = cp.spawn(CHROME, [
    '--headless=new', '--no-first-run', '--no-default-browser-check',
    '--disable-gpu', '--user-data-dir=' + prof,
    '--window-size=600,400', '--remote-debugging-port=' + dbg,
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
    await send('Browser.grantPermissions', {
      permissions: ['clipboardReadWrite', 'clipboardSanitizedWrite'],
      origin: `http://127.0.0.1:${port}`,
    });

    let loaded;
    const waitLoad = new Promise(r => loaded = r);
    handlers.set('Page.loadEventFired', () => loaded());
    await send('Page.navigate', { url: `http://127.0.0.1:${port}/` });
    await waitLoad;

    const lines = [
      `# contenteditable Chrome reference capture (BX-361E)`,
      `# Browser: ${version.Browser}`,
      `# Platform: ${os.type()} ${os.release()} ${os.arch()}`,
      `# Date: ${new Date().toISOString()}`,
      `# Format: mode<TAB>id<TAB>beforeHtml<TAB>beforeSel<TAB>afterHtml<TAB>afterSel<TAB>events`,
      ``,
    ];

    const nesting = await ev('window.__ce.probeNesting()');
    lines.push('# Nesting / editing host probe:');
    for (const row of nesting) lines.push('#   ' + row);
    lines.push('');

    async function doOp(op) {
      const kind = op[0];
      if (kind === 'type') {
        const text = op[1];
        await send('Input.insertText', { text });
      } else if (kind === 'key') {
        const [, key, code, vk, mods, commands] = op;
        const p = { key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk, modifiers: mods };
        if (commands) p.commands = commands;
        await send('Input.dispatchKeyEvent', { type: 'rawKeyDown', ...p });
        await send('Input.dispatchKeyEvent', { type: 'keyUp', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk, modifiers: mods });
      } else if (kind === 'enter') {
        const mods = op[1];
        await send('Input.dispatchKeyEvent', {
          type: 'keyDown', key: 'Enter', code: 'Enter', text: '\r', unmodifiedText: '\r',
          windowsVirtualKeyCode: 13, nativeVirtualKeyCode: 13, modifiers: mods,
        });
        await send('Input.dispatchKeyEvent', {
          type: 'keyUp', key: 'Enter', code: 'Enter',
          windowsVirtualKeyCode: 13, nativeVirtualKeyCode: 13, modifiers: mods,
        });
      } else if (kind === 'paste') {
        const text = op[1];
        await ev(`(() => {
          const s = window.getSelection();
          const saved = s.rangeCount ? [s.anchorNode, s.anchorOffset, s.focusNode, s.focusOffset] : null;
          const ta = document.createElement('textarea');
          ta.id = '__ce_clip';
          ta.value = ${JSON.stringify(text)};
          document.body.appendChild(ta);
          ta.focus();
          ta.select();
          window.__ce_saved = saved;
          return true;
        })()`);
        await send('Input.dispatchKeyEvent', {
          type: 'keyDown', key: 'c', code: 'KeyC', windowsVirtualKeyCode: 67, nativeVirtualKeyCode: 67,
          modifiers: 2, commands: ['Copy'],
        });
        await send('Input.dispatchKeyEvent', {
          type: 'keyUp', key: 'c', code: 'KeyC', windowsVirtualKeyCode: 67, nativeVirtualKeyCode: 67, modifiers: 2,
        });
        await ev(`(() => {
          const ta = document.getElementById('__ce_clip');
          if (ta) ta.remove();
          document.getElementById('host').focus();
          const saved = window.__ce_saved;
          if (saved) window.getSelection().setBaseAndExtent(saved[0], saved[1], saved[2], saved[3]);
          window.__ce_saved = null;
          return true;
        })()`);
        await send('Input.dispatchKeyEvent', {
          type: 'keyDown', key: 'v', code: 'KeyV', windowsVirtualKeyCode: 86, nativeVirtualKeyCode: 86,
          modifiers: 2, commands: ['Paste'],
        });
        await send('Input.dispatchKeyEvent', {
          type: 'keyUp', key: 'v', code: 'KeyV', windowsVirtualKeyCode: 86, nativeVirtualKeyCode: 86, modifiers: 2,
        });
      } else if (kind === 'ime') {
        const [, text, cursor] = op;
        await send('Input.imeSetComposition', { text, selectionStart: cursor, selectionEnd: cursor });
      } else if (kind === 'imeCommit') {
        const text = op[1];
        await send('Input.insertText', { text });
      } else if (kind === 'cmd') {
        const [, key, code, vk, mods, cmd] = op;
        await send('Input.dispatchKeyEvent', {
          type: 'rawKeyDown', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk,
          modifiers: mods, commands: [cmd],
        });
        await send('Input.dispatchKeyEvent', {
          type: 'keyUp', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk, modifiers: mods,
        });
      } else {
        throw new Error('unknown op: ' + kind);
      }
      await sleep(15);
    }

    for (const mode of ['true', 'plaintext-only']) {
      for (const c of CASES) {
        const before = await ev(
          `window.__ce.setup(${JSON.stringify(mode)}, ${JSON.stringify(c.html)}, ` +
          `${JSON.stringify(c.a[0])}, ${c.a[1]}, ${JSON.stringify(c.f[0])}, ${c.f[1]}, ${!!c.prevent})`
        );
        for (const op of c.ops) await doOp(op);
        const after = await ev('window.__ce.snapshot()');
        lines.push([
          mode,
          c.id,
          escapeField(before.html),
          before.sel,
          escapeField(after.html),
          after.sel,
          escapeField(fmtEvents(after.events)),
        ].join('\t'));
      }
    }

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
