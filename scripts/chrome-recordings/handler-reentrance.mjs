// 頁のコードから始めた操作の途中で、イベントの受け手が頁を変えたときの続きを、実機の Chrome で測って表へ書く（BX-391。HandlerReentranceChromeParityTest が読む）。
//   node scripts/chrome-recordings/handler-reentrance.mjs [chrome の場所] [表]   … 表の既定は core/src/test/resources/chrome_comparison/activation/chrome-handlers.txt
//
// 組は 操作 × その操作で起きるイベント × 変化 の全て。操作と変化を足すときは、ここと HandlerReentranceChromeParityTest の両方に同じ名前で書いてから走らせる。
import { writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] || 'core/src/test/resources/chrome_comparison/activation/chrome-handlers.txt';

const PAGE = `<form id=f><input id=a name=a value=A><input id=x type=checkbox><label id=l for=x>label</label><button id=go name=go>go</button>`
  + `<button id=undo type=reset>undo</button></form><form id=g></form><input id=s><input id=n><button id=b type=button>b</button>`
  + `<dialog id=dlg><input id=in><input id=af autofocus></dialog>`;

const RIG = `
  const TYPES = ['click','input','change','submit','formdata','reset','invalid','focus','blur'];
  const $ = id => el[id];
  let el;
  const click = e => e.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
  // 操作: 名前 → [主役の要素, 前にすること, すること]
  const OPS = {
    'go.click': ['go', () => {}, () => $('go').click()],
    'go.dispatch': ['go', () => {}, () => click($('go'))],
    'undo.click': ['undo', () => { $('a').value = 'typed'; }, () => $('undo').click()],
    'x.click': ['x', () => {}, () => $('x').click()],
    'x.dispatch': ['x', () => {}, () => click($('x'))],
    'l.click': ['l', () => {}, () => $('l').click()],
    'l.click/x': ['x', () => {}, () => $('l').click()],
    'f.requestSubmit': ['f', () => {}, () => $('f').requestSubmit()],
    'f.requestSubmit(go)': ['go', () => {}, () => $('f').requestSubmit($('go'))],
    'f.requestSubmit/invalid': ['a', () => { $('a').required = true; $('a').value = ''; }, () => $('f').requestSubmit()],
    'f.reset': ['f', () => { $('a').value = 'typed'; }, () => $('f').reset()],
    'a.focus': ['a', () => $('s').focus(), () => $('a').focus()],
    's.blur': ['s', () => $('s').focus(), () => $('s').blur()],
    'dlg.showModal': ['dlg', () => $('s').focus(), () => $('dlg').showModal()],
    'dlg.showModal/af': ['af', () => $('s').focus(), () => $('dlg').showModal()],
    'f.reportValidity': ['a', () => { $('a').required = true; $('a').value = ''; }, () => $('f').reportValidity()],
  };
  // 変化: 名前 → (主役の要素, イベント, 操作)
  const CHANGES = {
    'none': () => {},
    'prevent': (e, ev) => ev.preventDefault(),
    'throw': () => { throw new Error('page'); },
    'remove': e => e.remove(),
    'putBack': e => { const up = e.parentNode, next = e.nextSibling; e.remove(); up.insertBefore(e, next); },
    'toG': e => { if (e.id !== 'f') $('g').appendChild(e); },
    'moveForm': () => document.body.appendChild($('f')),
    'formAttr': e => e.setAttribute('form', 'g'),
    'disable': e => { e.disabled = true; },
    'readonly': e => { e.readOnly = true; },
    'inert': e => { e.inert = true; },
    'focusN': () => $('n').focus(),
    'again': (e, ev, again) => again(),
    'clickB': () => $('b').click(),
    'resetF': () => $('f').reset(),
    'submitF': () => $('f').requestSubmit(),
    'openDialog': () => { if (!$('dlg').open) $('dlg').showModal(); },
    'closeDialog': () => $('dlg').close(),
    'redispatch': (e, ev) => $('b').dispatchEvent(ev),
  };
  addEventListener('error', e => e.preventDefault());
  function run(op, at, change) {
    for (const d of document.querySelectorAll('dialog[open]')) d.close();
    document.body.innerHTML = ${JSON.stringify(PAGE)} + '<iframe name=sink hidden></iframe>';
    el = {};
    for (const e of document.querySelectorAll('[id]')) el[e.id] = e;
    for (const f of [$('f'), $('g')]) { f.target = 'sink'; f.action = 'about:blank'; }
    const [star, before, act] = OPS[op];
    before();
    const log = [];
    let changed = false;
    for (const e of Object.values(el)) for (const type of TYPES) e.addEventListener(type, ev => {
      if (ev.target !== e) return;
      const name = type + '@' + e.id;
      log.push(name);
      if (changed || name !== at) return;
      changed = true;
      CHANGES[change]($(star), ev, act);
    });
    act();
    return log.join(' ') + ' | ' + $('a').value + ' ' + ($('x').checked ? 'on' : 'off') + ' ' + ($('dlg').open ? 'open' : 'closed') + ' ' + (document.activeElement?.id || '-');
  }
  globalThis.all = () => {
    const out = [];
    for (const op of Object.keys(OPS)) {
      const base = run(op, '', 'none');
      out.push(op + ' => ' + base);
      for (const at of new Set(base.split(' | ')[0].split(' ').filter(s => s))) for (const change of Object.keys(CHANGES)) {
        if (change !== 'none') out.push(op + ' ' + at + ' ' + change + ' => ' + run(op, at, change));
      }
    }
    return out;
  };
`;

await chromePages(chrome, 1, async tab => {
  await tab.send('Page.enable');
  await tab.send('Emulation.setFocusEmulationEnabled', { enabled: true });
  await tab.js(`document.open(); document.write('<!DOCTYPE html><body>'); document.close(); (() => { ${RIG} })()`);
  const rows = await tab.js('all()');
  const version = (await tab.js('navigator.userAgent')).match(/Chrome\/(\d+)/)[1];
  writeFileSync(table, `# 頁のコードから始めた操作の途中で受け手が頁を変えたときの、Chrome ${version} の結果（BX-391）。生成物（node scripts/chrome-recordings/handler-reentrance.mjs）。\n`
    + '# 行: 操作 受け手のイベント@的 変化 => 操作の呼び出しの間に起きたイベント | 戻った時の、欄 a の値・x のチェック・dialog・フォーカス\n' + rows.join('\n') + '\n');
  console.log(rows.length + ' 件');
});
