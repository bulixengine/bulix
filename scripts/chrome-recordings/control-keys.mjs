// つまみ・ラジオボタン・数の欄の、値の読み書き・キー・ドラッグ・Tab を、実機の Chrome で測って表へ書く（BX-402。ControlKeysChromeParityTest が読む）。
//   node scripts/chrome-recordings/control-keys.mjs [chrome の場所]   … 表は core/src/test/resources/chrome_comparison/controls/chrome-keys.txt
//
// 1 行は「中身の HTML・操作・結果」（タブ区切り）。中身の前後に <button id=p> と <button id=q> を置く。操作は、
//   read             … #t の value
//   set 値           … #t の value に書いてから読んだ値
//   valid 値         … #t の value に書いた後の、値と、真になった validity の名前
//   keys 要素 キー,… … 要素にフォーカスを置いて、キーを押すたびの「フォーカスのある要素:全ての部品の値〔起きたイベント〕」
//   drag x,x,…       … #t の縦の中央を、左端から x で押し、残りの x へ動かし、放した後までの、動きごとの「値〔イベント〕」（class=v は縦のつまみで、上端から）
import { mkdirSync, writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const STYLE = 'body{margin:0;user-select:none;font:16px sans-serif}input{margin:0}input[type=range]{display:block;width:216px;height:20px}input.v{width:20px;height:216px}';
const MODS = { Alt: 1, Control: 2, Shift: 8 };
const ARROWS = ['ArrowRight', 'ArrowLeft', 'ArrowUp', 'ArrowDown'];

const cases = [];
const range = a => `<input id=t type=range ${a}>`, number = a => `<input id=t type=number ${a}>`;
const twice = k => `${k},${k}`;

// ---- つまみ
const RANGES = ['', 'value=50', 'value=50 step=5', 'value=52 step=5', 'min=0 max=1 step=0.1 value=0.5', 'min=0 max=1 value=0.5', 'step=any value=50', 'min=0 max=1 step=any value=0.5', 'min=0 max=10',
  'min=0.5 max=2 step=0.25 value=1', 'min=10 max=5', 'min=-5 max=5 step=0.5 value=0', 'max=10 step=3 value=3', 'step=40 value=40', 'max=1000 value=500', 'max=5 value=2', 'min=3 max=14 step=4 value=6',
  'value=0', 'value=100', 'max=1 step=0.01 value=0.29', 'min=1e3 max=2e3 step=1e2 value=1500', 'value=abc', "value=' 40px'", 'min=-1 max=1 step=0.001 value=0.1', 'step=0 value=33.3', 'step=-1 value=33.3',
  'min=0.1 max=0.9 step=0.2', 'max=7', 'min=-10 max=-1', 'max=0.5', 'min=5 max=5 value=9', 'max=1e21 step=1e20 value=3e20', 'max=1e-6 step=1e-7 value=3e-7', 'value=50 readonly',
  'max=55', 'max=33 step=2 value=0', 'max=" 20 "', 'max=20px', 'min=+5', 'step=5px value=0', 'step=" 5" value=0', 'step=ANY value=0.5', 'value=.25e2', 'value=1e999', 'value=5e1', 'min=-0 max=0.0', 'max=3 step=0.7 value=0'];
for (const a of RANGES) {
  cases.push([range(a), 'read'], [range(a), 'keys t ' + [...ARROWS, 'End', 'ArrowRight', 'Home', 'ArrowLeft', 'PageUp', 'PageUp', 'PageDown'].join(',')]);
  for (const v of ['37', '0.33', 'abc', '', '1e2', '-3', ' 12 ', '+7', '.5']) cases.push([range(a), 'set ' + v]);
  cases.push([range(a), 'drag 82,94,300,2'], [range(a), 'drag 108,108.5,109'], [range(a), 'drag 150,150']);
}
for (const a of ['dir=rtl', 'style="writing-mode:vertical-lr"', 'style="writing-mode:vertical-rl"', 'style="writing-mode:vertical-lr;direction:rtl"', 'style="writing-mode:vertical-rl;direction:rtl"', 'style="writing-mode:sideways-lr"', 'style="writing-mode:sideways-lr;direction:rtl"', 'style="writing-mode:sideways-rl"', 'disabled'])
  cases.push([range('value=50 step=5 ' + a), 'keys t ' + [...ARROWS, 'PageUp', 'PageDown', 'Home', 'End'].join(',')]);
for (const s of ['vertical-lr', 'vertical-rl', 'vertical-lr;direction:rtl', 'sideways-lr', 'sideways-lr;direction:rtl', 'sideways-rl;direction:rtl']) for (const xs of ['82,94,300,2', '40,40'])
  cases.push([range(`class=v value=20 style="writing-mode:${s}"`), 'drag ' + xs]);
cases.push([range('value=50 step=5 dir=rtl'), 'drag 82,94,300,2'], [range('value=50 step=5 disabled'), 'drag 82,94']);
for (const m of ['Shift', 'Control', 'Alt', 'Shift+Control']) cases.push([range('value=50'), 'keys t ' + [...ARROWS, 'Home', 'End', 'PageUp', 'PageDown'].map(k => m + '+' + k).join(',')]);
for (const xs of ['112,113', '103,103', '103,102', '99,100', '117,116', '108,300,108']) cases.push([range('value=50'), 'drag ' + xs]); // つまみの上を押す
cases.push([range('value=50') + range('value=20').replace('id=t', 'id=u'), 'keys p Tab,ArrowRight,Tab,ArrowRight,Tab,Shift+Tab']);

// ---- ラジオボタン
const radio = (id, name = 'g', more = '') => `<input id=${id} type=radio ${name ? 'name=' + name : ''} ${more}>`.replace(/ +>/, '>');
const RADIOS = {
  checked: radio('a', 'g', 'checked') + radio('b') + radio('c'),
  middle: radio('a') + radio('b', 'g', 'checked') + radio('c'),
  none: radio('a') + radio('b') + radio('c'),
  disabled: radio('a', 'g', 'checked') + radio('b', 'g', 'disabled') + radio('c'),
  disabledChecked: radio('a') + radio('b', 'g', 'checked disabled') + radio('c'),
  onlyOne: radio('a', 'g', 'checked') + radio('b', 'g', 'disabled'),
  hidden: radio('a', 'g', 'checked') + radio('b', 'g', 'style="display:none"') + radio('c'),
  invisible: radio('a', 'g', 'checked') + radio('b', 'g', 'style="visibility:hidden"') + radio('c'),
  hiddenChecked: radio('a') + radio('b', 'g', 'checked style="display:none"') + radio('c'),
  nameless: radio('a', '') + radio('b', '') + radio('c', ''),
  mixed: radio('a') + radio('x', 'h') + radio('b') + radio('y', 'h') + radio('c'),
  forms: `<form>${radio('a')}${radio('b')}</form><form>${radio('c')}${radio('d', 'g', 'checked')}</form>${radio('e')}`,
  between: radio('a') + '<button id=m>m</button>' + radio('b', 'g', 'checked') + '<button id=n>n</button>' + radio('c'),
  tabindex: radio('a', 'g', 'tabindex=2') + radio('b', 'g', 'checked') + radio('c', 'g', 'tabindex=1'),
  negative: radio('a', 'g', 'tabindex=-1') + radio('b') + radio('c'),
  negativeChecked: radio('a') + radio('b', 'g', 'checked tabindex=-1') + radio('c'),
  fieldset: radio('a', 'g', 'checked') + `<fieldset disabled>${radio('b')}</fieldset>` + radio('c'),
  inert: radio('a', 'g', 'checked') + `<div inert>${radio('b')}</div>` + radio('c'),
  rtl: `<div dir=rtl>${radio('a')}${radio('b', 'g', 'checked')}${radio('c')}</div>`,
  vertical: `<div style="writing-mode:vertical-rl">${radio('a')}${radio('b', 'g', 'checked')}${radio('c')}</div>`,
};
for (const html of Object.values(RADIOS)) {
  const ids = [...html.matchAll(/<input id=(\w+)/g)].map(m => m[1]);
  for (const id of ids.slice(0, 4)) for (const k of ARROWS) cases.push([html, `keys ${id} ${twice(k)}`]);
  cases.push([html, 'keys p Tab,Tab,Tab,Tab,Tab,Tab'], [html, 'keys q Shift+Tab,Shift+Tab,Shift+Tab,Shift+Tab,Shift+Tab,Shift+Tab'], [html, `keys ${ids[0]} Tab`], [html, `keys ${ids.at(-1)} Shift+Tab`], [html, `keys ${ids[1]} Tab`]);
}
cases.push([RADIOS.none, 'keys q Shift+Tab,Shift+Tab,Tab,Tab'], [RADIOS.none, 'keys b Shift+Tab'], [RADIOS.mixed, 'keys x Tab,Shift+Tab,Shift+Tab'], [RADIOS.mixed, 'keys b Tab,Shift+Tab,Shift+Tab'],
  [RADIOS.mixed, 'keys y Shift+Tab,Shift+Tab,Shift+Tab'], [RADIOS.negativeChecked, 'keys b Shift+Tab'], [RADIOS.nameless, 'keys b Shift+Tab,Tab,Tab,Tab']);
for (const m of ['Shift', 'Control', 'Alt']) cases.push([RADIOS.middle, 'keys b ' + ARROWS.map(k => m + '+' + k).join(',')]);
for (const k of ['Home', 'End', 'PageDown']) cases.push([RADIOS.middle, 'keys b ' + k]);

// ---- 数の欄
for (const a of ['value=5', '', 'value=5 min=0 max=6', 'value=5 step=3', 'value=4 step=3 min=1', 'value=5 step=3 min=1', 'value=0.1 step=0.1', 'value=0.3 step=0.1', 'step=any value=1.5', 'value=9 max=6', 'value=-9 min=0', 'min=10', 'min=10 max=20',
  'max=-5', 'value=5 readonly', 'value=5 disabled', 'min=5 max=1 value=3', 'value=5.5', 'step=10 value=7', 'step=10 value=-7', 'value=1e3', 'max=10 step=3 value=8', 'max=10 step=3 value=9', 'step=0.01 value=1.005', 'min=0.5 value=2',
  'min=1 step=3', 'step=10', 'min=0 max=10 step=3', 'min=0 max=10 step=3 value=20', 'min=2 step=3 value=-5', 'step=any', 'step=any min=0 max=1 value=0.5', 'value=1e21', 'value=0.0000001 step=0.0000001', 'min=0 max=10 step=20 value=3', 'value=abc', 'step=0 value=3'])
  cases.push([number(a), 'keys t ' + twice('ArrowUp') + ',' + 'ArrowDown,ArrowDown,ArrowDown'], [number(a), 'keys t ArrowDown']);
for (const m of ['Shift', 'Control', 'Alt']) cases.push([number('value=5'), 'keys t ' + ['ArrowUp', 'ArrowDown'].map(k => m + '+' + k).join(',')]);
for (const a of ['', 'value=5', 'value=5.5', 'step=1', 'step=0.5', 'step=any', 'min=0.5', 'min=1 step=3', 'value=2 step=3', 'max=4', 'min=6', 'step=0', 'min=5 max=1'])
  for (const v of ['5', '5.5', '4', '0.1', '-1', '1e1', '']) cases.push([number(a), 'valid ' + v]);
cases.push([number('value=5'), 'keys t PageUp,PageDown'], [`<input id=t type=text value=5>`, 'keys t ArrowUp,ArrowDown'], [number('value=5'), 'keys t ArrowUp,Tab'], [number('value=5'), 'keys t ArrowUp,ArrowDown,Tab']);

const out = new Array(cases.length);
let next = 0;
const q = JSON.stringify;
await chromePages(chrome, 6, async tab => {
  await tab.send('Emulation.setFocusEmulationEnabled', { enabled: true });
  while (next < cases.length) {
    const i = next++, [html, op] = cases[i];
    if (op.startsWith('drag')) await tab.send('Page.navigate', { url: 'about:blank?' + i }); // 同じ頁で 2 度目に引くと、大きな動きが届かない
    await tab.js(`document.open();document.write(${q(`<!DOCTYPE html><style>${STYLE}</style><button id=p>p</button>${html}<button id=q>q</button>`)});document.close();
      getSelection().removeAllRanges(); window.log = []; for (const e of ['click', 'input', 'change']) document.addEventListener(e, x => log.push(x.target.id + '.' + e), true);
      window.now = () => { const v = [...document.querySelectorAll('input')].map(n => n.type === 'radio' ? (n.checked ? 'on' : 'off') : n.value).join(' '), l = log.splice(0).join(' ');
        return (document.activeElement === document.body ? 'body' : document.activeElement.id) + ':' + v + (l ? ' [' + l + ']' : ''); }; document.body.offsetWidth`);
    const [, name, rest] = /^(\w+) ?(.*)$/s.exec(op);
    if (name === 'read') out[i] = await tab.js('t.value');
    else if (name === 'set') out[i] = await tab.js(`(t.value = ${q(rest)}, t.value)`);
    else if (name === 'valid') out[i] = await tab.js(`(t.value = ${q(rest)}, t.value + ' ' + ['badInput', 'rangeOverflow', 'rangeUnderflow', 'stepMismatch'].filter(k => t.validity[k]).join(' '))`);
    else if (name === 'keys') {
      const [id, keys] = rest.split(' '), seen = [];
      await tab.js(`document.getElementById(${q(id)}).focus()`);
      const list = keys.split(',');
      for (const k of list) {
        const parts = k.split('+'), key = parts.pop();
        const from = await tab.js('document.activeElement.id'); // Tab が頁の外へ出る所で終える（その先はブラウザの枠しだいで、測るたびに変わる）
        if (key === 'Tab' && from === (parts.length ? 'p' : 'q')) break;
        await tab.key(key, parts.reduce((m, p) => m | MODS[p], 0));
        seen.push(await tab.js('now()'));
        if (key === 'Tab' && !await tab.js('document.activeElement.id')) { seen.pop(); break; }
      }
      cases[i][1] = `keys ${id} ${list.slice(0, seen.length)}`; // 測った所まで
      out[i] = seen.join(' / ');
    } else {
      const seen = [], xs = rest.split(',').map(Number), [left, top, w, h] = await tab.js('(r => [r.x, r.y, r.width, r.height])(t.getBoundingClientRect())'), tall = h > w;
      const mouse = (type, at, buttons) => tab.send('Input.dispatchMouseEvent', { type, x: tall ? left + w / 2 : at, y: tall ? top + at : top + h / 2, button: 'left', buttons, clickCount: 1 });
      await mouse('mousePressed', xs[0], 1); seen.push(await tab.js('now()'));
      for (const x of xs.slice(1)) { await mouse('mouseMoved', x, 1); seen.push(await tab.js('now()')); }
      await mouse('mouseReleased', xs.at(-1), 0); seen.push(await tab.js('now()'));
      out[i] = seen.join(' / ');
    }
  }
});
mkdirSync('core/src/test/resources/chrome_comparison/controls', { recursive: true });
writeFileSync('core/src/test/resources/chrome_comparison/controls/chrome-keys.txt', '# 中身\t操作\t結果（scripts/chrome-recordings/control-keys.mjs が書く。手で直さない）\n' + cases.map(([h, o], i) => [h, o, out[i]]).filter(([, o, r]) => r || o.startsWith('valid') || o === 'read').map(r => r.join('\t')).join('\n') + '\n');
console.log(out.filter(Boolean).length + ' 行');
