// 頁の CSS を 1 枚ずつ読む規則（@import・閉じ忘れ・名前の数え方・media・disabled・CSSOM・@layer）を、実機の Chrome で測って表へ書く（BX-409）。
//   node scripts/chrome-recordings/stylesheets.mjs [chrome の場所] [表の置き場]   … 置き場の既定は core/src/test/resources/chrome_comparison/stylesheet
//
// 組は置き場の cases.txt（書き方はその頭）。答えは chrome.txt に「問い<TAB>答え」で書く。名前は頁の置き場（p/）からの相対にする。
import { createServer } from 'node:http';
import { readFileSync, writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const dir = process.argv[3] || 'core/src/test/resources/chrome_comparison/stylesheet';
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');

const cases = [];
for (const line of readFileSync(dir + '/cases.txt', 'utf8').split(/\r?\n/)) {
  if (!line || line.startsWith('#')) continue;
  if (line.startsWith('= ')) { cases.push({ name: line.slice(2), head: '', body: '<p id=t>t</p><p id=u>u</p>', files: {}, steps: [], asks: [], asked: new Set() }); continue; }
  const c = cases.at(-1), [, kind, rest] = /^(\w+) ?(.*)$/.exec(line);
  if (kind === 'head' || kind === 'body') c[kind] = rest.replaceAll('\\n', '\n');
  else if (kind === 'file') { const at = rest.indexOf(' '); c.files[rest.slice(0, at)] = rest.slice(at + 1); }
  else if (kind === 'do') c.steps.push(rest);
  else c.asks.push(line);
}

/** 頁の置き場 /番号/p/ から見た名前。/abs- で始まる名前は、書いたとおりの / からの名前。 */
const relative = (n, path) => path.startsWith('/abs-') ? path : path.startsWith(`/${n}/p/`) ? path.slice(`/${n}/p/`.length) : path.startsWith(`/${n}/`) ? '../' + path.slice(`/${n}/`.length) : path;
let last = Date.now();
const server = createServer((q, r) => {
  last = Date.now();
  const n = +(/^\/(\d+)\//.exec(q.url)?.[1] ?? /\/(\d+)\/p\//.exec(q.headers.referer ?? '')?.[1] ?? -1), c = cases[n];
  if (!c) { r.statusCode = 404; r.end(); return; }
  const name = relative(n, q.url);
  if (name === 'page.html') { r.setHeader('content-type', 'text/html; charset=utf-8'); r.end(`<!DOCTYPE html><html><head>${c.head}</head><body>${c.body}</body></html>`); return; }
  if (q.url !== '/favicon.ico') c.asked.add(name);
  const css = c.files[name.replace(/\?.*/, '')];
  if (css !== undefined) { r.setHeader('content-type', 'text/css'); r.end(css); }
  else if (/\.png(\?|$)/.test(name)) { r.setHeader('content-type', 'image/png'); r.end(PNG); }
  else { r.statusCode = 404; r.end(); }
});
await new Promise(ok => server.listen(0, '127.0.0.1', ok));
const origin = `http://127.0.0.1:${server.address().port}`;

const HELP = `
  globalThis.step = s => {
    const [, op, a, b, c] = /^(\\w+) (\\S+)(?: (\\S+))?(?: (.*))?$/.exec(s), rest = s.slice(op.length + 1 + a.length + 1), $ = x => document.querySelector(x), sheet = i => document.styleSheets[i];
    switch (op) {
      case 'text': $(a).textContent = rest; break;
      case 'attr': $(a).setAttribute(b, c); break;
      case 'noattr': $(a).removeAttribute(b); break;
      case 'remove': $(a).remove(); break;
      case 'before': $(a).insertAdjacentHTML('beforebegin', rest); break;
      case 'off': sheet(a).disabled = true; break;
      case 'on': sheet(a).disabled = false; break;
      case 'insert': sheet(a).insertRule(c, +b); break;
      case 'delete': sheet(a).deleteRule(+b); break;
      case 'adopt': { const x = new CSSStyleSheet(); x.replaceSync(s.slice(6)); document.adoptedStyleSheets = [x]; break; }
      default: throw new Error(s);
    }
  };
  globalThis.answer = q => {
    const w = q.split(' ');
    if (w[0] === 'sheets') return String(document.styleSheets.length);
    if (w[0] === 'written') return document.styleSheets[w[1]].cssRules[w[2]].style.getPropertyValue(w[3]);
    return getComputedStyle(document.querySelector(w[1])).getPropertyValue(w[2]);
  };`;
const out = [];
let next = 0;
await chromePages(chrome, 1, async tab => {
  await tab.send('Page.enable');
  await tab.send('Network.enable');
  await tab.send('Network.setCacheDisabled', { cacheDisabled: true });
  const quiet = async () => { last = Date.now(); while (Date.now() - last < 120) await new Promise(ok => setTimeout(ok, 15)); };
  while (next < cases.length) {
    const n = next++, c = cases[n];
    const loaded = new Promise(ok => tab.on('Page.loadEventFired', ok));
    await tab.send('Page.navigate', { url: `${origin}/${n}/p/page.html` });
    await loaded;
    await tab.js(HELP);
    await quiet();
    for (const s of c.steps) { await tab.js(`step(${JSON.stringify(s)})`); await quiet(); }
    await tab.js('new Promise(ok => requestAnimationFrame(() => requestAnimationFrame(() => ok(1))))');
    await quiet();
    const lines = ['= ' + c.name];
    for (const a of c.asks) {
      const v = (await tab.js(`answer(${JSON.stringify(a)})`)).replaceAll(origin + '/abs-', '/abs-').replaceAll(`${origin}/${n}/p/`, '').replaceAll(`${origin}/${n}/`, '../');
      lines.push(a + '\t' + v);
    }
    lines.push('names\t' + [...c.asked].sort().join(' '));
    out[n] = lines.join('\n');
  }
});
server.close();
writeFileSync(dir + '/chrome.txt', '# 生成物: node scripts/chrome-recordings/stylesheets.mjs（手で直さない）。組は cases.txt\n' + out.join('\n') + '\n');
console.log(out.length + ' 組');
