// ラベル・summary・リンク・部品が入れ子になった頁の #hit を実機の Chrome で押し、どれが動いたかを表へ書く（BX-390。ClickActivationChromeParityTest が読む）。
// 表は場合の一覧も兼ねる: 場合を足すときは、頁の行だけを書き足してから走らせる。
//   node scripts/chrome-recordings/click-activation.mjs [chrome の場所] [表]   … 表の既定は core/src/test/resources/chrome_comparison/activation/chrome-clicks.txt
//
// 塊の形（空行で区切る。2 行目からは、この道具が書く）:
//   <頁の中身>
//   押す => <click の的の並び> | <チェックと開閉> | <フラグメント> | <フォーカス>     … #hit の真ん中を利用者が押す
//   click() => 同じ                                                                 … スクリプトが #hit.click() を呼ぶ
import { createServer } from 'node:http';
import { readFileSync, writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] || 'core/src/test/resources/chrome_comparison/activation/chrome-clicks.txt';
const [head, ...blocks] = readFileSync(table, 'utf8').replaceAll('\r', '').trim().split(/\n\n+/);
const cases = blocks.map(b => ({ html: b.split('\n', 1)[0], results: [] }));
const style = head.split('\n').find(l => l.startsWith('style ')).slice(6);

// 要素の名前は、印（id）があれば「名前#印」
const HELPERS = `
  window.nameOf = e => e.localName + (e.id && e.id !== 'hit' ? '#' + e.id : '');
  window.clicks = [];
  document.addEventListener('click', e => clicks.push(nameOf(e.target)));
  window.show = () => clicks.join(' ') + ' | ' + [...document.querySelectorAll('input[type=checkbox],input[type=radio],details')]
    .map(e => e.localName === 'details' ? (e.open ? 'open' : 'closed') : e.checked ? 'on' : 'off').join(' ') + ' | ' + location.hash + ' | ' + nameOf(document.activeElement);
`;

// 頁は手元の HTTP から配る（data: の頁では、Chrome がリンクの移動を封じる）
const server = createServer((q, a) => {
  a.setHeader('Content-Type', 'text/html; charset=utf-8');
  a.end(`<!DOCTYPE html><style>${style}</style><body>${cases[parseInt(q.url.slice(1))]?.html ?? ''}`);
});
await new Promise(ok => server.listen(0, '127.0.0.1', ok));

let next = 0;
await chromePages(chrome, 4, async tab => {
  const loaded = { ok: () => {} };
  tab.on('Page.loadEventFired', () => loaded.ok());
  await tab.send('Page.enable');
  while (next < cases.length) {
    const i = next++, c = cases[i];
    for (const how of ['押す', 'click()']) {
      const load = new Promise(ok => { loaded.ok = ok; });
      await tab.send('Page.navigate', { url: `http://127.0.0.1:${server.address().port}/${i}?${how === '押す' ? 0 : 1}` });
      await load;
      await tab.js(HELPERS);
      if (how === '押す') {
        const [x, y] = await tab.js(`(() => { const b = hit.getBoundingClientRect(); return [b.x + b.width / 2, b.y + b.height / 2]; })()`);
        for (const type of ['mouseMoved', 'mousePressed', 'mouseReleased']) await tab.send('Input.dispatchMouseEvent', { type, x, y, button: type === 'mouseMoved' ? 'none' : 'left', clickCount: 1 });
      } else await tab.js('hit.click()');
      c.results.push(`${how} => ${await tab.js('new Promise(ok => setTimeout(() => ok(show()), 30))')}`);
    }
  }
});
server.close();
writeFileSync(table, [head, ...cases.map(c => [c.html, ...c.results].join('\n'))].join('\n\n') + '\n');
console.log(cases.length + ' 件');
