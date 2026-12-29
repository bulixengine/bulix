// 実機の Chrome を画面なしで起こし、頁を並べて開いて CDP で動かす（contenteditable-*.mjs が使う）。
import { spawn } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const KEYS = { ArrowLeft: 37, ArrowUp: 38, ArrowRight: 39, ArrowDown: 40, Home: 36, End: 35, PageUp: 33, PageDown: 34, Enter: 13, Backspace: 8, Delete: 46, Tab: 9 };

/** {@code path} の Chrome で頁を {@code pages} 枚開き、それぞれで {@code work(tab)} を並べて動かす。終われば（失敗しても）Chrome と一時の置き場を片付ける。 */
export async function chromePages(path, pages, work) {
  const profile = mkdtempSync(join(tmpdir(), 'chrome-pages-'));
  const child = spawn(path, ['--headless=new', '--disable-gpu', '--no-first-run', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
  try {
    const ws = await new Promise((ok, bad) => {
      let log = '';
      child.stderr.on('data', d => { log += d; const m = /DevTools listening on (ws:\S+)/.exec(log); if (m) ok(m[1]); });
      child.on('exit', () => bad(new Error('Chrome が終わった: ' + log)));
    });
    const browser = await connect(ws);
    await Promise.all(Array.from({ length: pages }, async () => {
      const { targetId } = await browser.send('Target.createTarget', { url: 'about:blank', newWindow: true }); // 窓を分ける（後ろのタブは描画の更新が止まる）
      const tab = await connect(ws.replace(/browser.*/, 'page/' + targetId));
      try { await work(tab); } finally { tab.close(); }
    }));
    browser.close();
  } finally {
    child.kill();
    await new Promise(ok => child.exitCode !== null ? ok() : child.on('exit', ok));
    try { rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 }); } catch { /* Chrome がまだ握っている */ }
  }
}

/** 頁 1 枚との CDP のやり取り: {@code send}（命令）・{@code js}（式の値）・{@code key}（キーの押下と解放。文字を入れるキーは {@code text} も渡す）・{@code on}（知らせ）。 */
async function connect(url) {
  const sock = new WebSocket(url);
  await new Promise((ok, bad) => { sock.addEventListener('open', ok); sock.addEventListener('error', () => bad(new Error('つながらない: ' + url))); });
  let next = 1;
  const waiting = new Map(), hearing = new Map();
  sock.addEventListener('message', e => {
    const m = JSON.parse(e.data);
    if (m.method) hearing.get(m.method)?.(m.params);
    waiting.get(m.id)?.(m);
    waiting.delete(m.id);
  });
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
  const key = async (name, modifiers, text) => {
    const code = KEYS[name] ? name : 'Key' + name.toUpperCase(), p = { key: name, code, windowsVirtualKeyCode: KEYS[name] ?? name.toUpperCase().charCodeAt(0), modifiers };
    await send('Input.dispatchKeyEvent', text === undefined ? { type: 'rawKeyDown', ...p } : { type: 'keyDown', text, ...p });
    await send('Input.dispatchKeyEvent', { type: 'keyUp', ...p });
  };
  return { send, js, key, on: (method, f) => hearing.set(method, f), close: () => sock.close() };
}
