// パスワードの欄の、伏せ字の数・キー・押下・ドラッグ・変換・種類の切り替えを、実機の Chrome で測って表へ書く（BX-410。PasswordFieldChromeParityTest が読む）。
//   node scripts/chrome-recordings/password-field.mjs [chrome の場所]   … 表は core/src/test/resources/chrome_comparison/controls/chrome-password.txt
//
// 1 行は「欄の種類・値（JSON の文字列）・操作・結果」（タブ区切り）。欄は #t、下に文字の欄 #u。操作は、
//   marks          … 見えている伏せ字の数
//   keys 位置 キー,… … キャレットを位置に置き、キーを押すたびの「値 始め,終わり」
//   press u,u,…    … 伏せ字 1 つの幅を 1 として、字の頭から u の所を 1 回押すたびの「始め,終わり」
//   click n        … 初めの伏せ字の上を続けて n 回押した後の「始め,終わり」
//   type 位置 文字  … 位置に打った後の「値 始め,終わり」と、伏せ字の数
//   compose 位置 文字 … 位置で変換を始め、未確定の文字を出している間の伏せ字の数と、確定した後の「値 始め,終わり」
//   drag           … 全て選んで #u へ引いた後の「値 始め,終わり」と #u の値、起きたドラッグのイベント
//   drop           … #u の文字 XY を全て選んで、初めの伏せ字の頭へ落とした後の「値 始め,終わり」と #u の値
//   switch 種類    … 位置 1〜3 を選んで type を替えた後の「値 始め,終わり」と、フォーカスのある要素
import { mkdirSync, writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const STYLE = 'body{margin:0}input{display:block;box-sizing:border-box;width:300px;height:30px;margin:0;padding:4px;border:1px solid;font:16px Arial}';
const MODS = { Alt: 1, Control: 2, Shift: 8 };
const VALUES = ['', 'abc', 'ab cd,ef', '  x', 'a\u{1F600}b', 'e\u0301xe\u0301', '\u{1F468}\u200D\u{1F469}\u200D\u{1F467}y', '\u{1F1EF}\u{1F1F5}\u{1F1FA}\u{1F1F8}z', '\u{1F44D}\u{1F3FD}!', '\u6F22\u5B57\u304B\u3099', '\u0645\u0631\u062D', '1\uFE0F\u20E32', '\u1112\u1161\u11AB'];

const cases = [];
for (const v of VALUES) {
  cases.push(['password', v, 'marks']);
  const n = v.length;
  for (const k of ['ArrowRight', 'Shift+ArrowRight', 'Control+ArrowRight', 'Control+Shift+ArrowRight', 'Delete', 'Control+Delete', 'Home', 'End']) cases.push(['password', v, `keys 0 ${k},${k},${k}`]);
  for (const k of ['ArrowLeft', 'Shift+ArrowLeft', 'Control+ArrowLeft', 'Control+Shift+ArrowLeft', 'Backspace', 'Control+Backspace', 'ArrowUp', 'ArrowDown']) cases.push(['password', v, `keys ${n} ${k},${k},${k}`]);
  for (const at of new Set([0, n])) cases.push(['password', v, `type ${at} Q`], ['password', v, `compose ${at} \u304B\u306A`]);
  if (!n) continue;
  cases.push(['password', v, 'press 0,0.3,0.7,1.2,1.8,2.4,2.6,9'], ['password', v, 'click 2'], ['password', v, 'click 3'], ['password', v, 'drag'], ['password', v, 'drop']);
}
for (const [a, b] of [['password', 'text'], ['text', 'password'], ['search', 'password']]) cases.push([a, 'abcdef', 'switch ' + b]);

const rows = new Array(cases.length);
let next = 0;
await chromePages(chrome, 4, async ({ send, js, key }) => {
  await send('DOM.enable');
  const mouse = (type, x, y, clickCount = 1) => send('Input.dispatchMouseEvent', { type, x, y, button: 'left', buttons: type === 'mouseReleased' ? 0 : 1, clickCount });
  const click = async (x, y, n) => { for (let i = 1; i <= n; i++) { await mouse('mousePressed', x, y, i); await mouse('mouseReleased', x, y, i); } };
  const settle = () => js('new Promise(r => setTimeout(r, 40))');
  const range = () => js('t.selectionStart + "," + t.selectionEnd'), state = async () => JSON.stringify(await js('t.value')) + ' ' + await range();
  // 影の木の中の字の、位置ごとの x（重なる位置は 1 つに）
  const edges = async () => {
    const { root } = await send('DOM.getDocument', { depth: -1, pierce: true });
    const { nodeId } = await send('DOM.querySelector', { nodeId: root.nodeId, selector: '#t' });
    const { node } = await send('DOM.describeNode', { nodeId, depth: -1, pierce: true });
    const { object } = await send('DOM.resolveNode', { backendNodeId: node.shadowRoots[0].backendNodeId });
    const r = await send('Runtime.callFunctionOn', { objectId: object.objectId, returnByValue: true, functionDeclaration: `function() {
      const w = document.createTreeWalker(this, NodeFilter.SHOW_TEXT), out = [];
      for (let t; t = w.nextNode();) for (let i = 0; i <= t.data.length; i++) { const g = document.createRange(); g.setStart(t, i); g.setEnd(t, i); out.push(+g.getBoundingClientRect().x.toFixed(1)); }
      return out;
    }` });
    return [...new Set(r.result.value)];
  };
  const marks = async () => Math.max(0, (await edges()).length - 1);
  while (next < cases.length) {
    const at = next++, [type, value, op] = cases[at], [name, ...args] = op.split(' ');
    const { frameTree } = await send('Page.getFrameTree');
    await send('Page.setDocumentContent', { frameId: frameTree.frame.id, html: `<!DOCTYPE html><style>${STYLE}</style><input id=t type=${type}><input id=u value=XY>` });
    await js(`t.value = ${JSON.stringify(value)}; window.seen = []; for (const e of ['dragstart', 'drop', 'dragend']) document.addEventListener(e, x => seen.push(e + ':' + x.dataTransfer.getData('text/plain'))); 0`);
    let out;
    if (name === 'marks') out = await marks();
    else if (name === 'keys') {
      await js(`t.focus(); t.setSelectionRange(${args[0]}, ${args[0]})`);
      const seen = [];
      for (const k of args[1].split(',')) { const parts = k.split('+'); await key(parts.at(-1), parts.slice(0, -1).reduce((m, p) => m | MODS[p], 0)); seen.push(await state()); }
      out = seen.join(' / ');
    } else if (name === 'press' || name === 'click' || name === 'drop') {
      const e = await edges(), w = e[1] - e[0];
      if (name === 'click') { await click(e[0] + w / 2, 15, +args[0]); out = await range(); }
      else if (name === 'press') { const seen = []; for (const u of args[0].split(',')) { await click(e[0] + u * w, 15, 1); seen.push(await range()); } out = seen.join(' / '); }
      else {
        await js('u.focus(); u.select()');
        await mouse('mousePressed', 9, 45); await mouse('mouseMoved', 14, 40); await settle(); await mouse('mouseMoved', e[0], 16); await mouse('mouseMoved', e[0], 15); await settle(); await mouse('mouseReleased', e[0], 15); await settle();
        out = await state() + ' ' + await js('u.value');
      }
    } else if (name === 'type') { await js(`t.focus(); t.setSelectionRange(${args[0]}, ${args[0]})`); await send('Input.insertText', { text: args[1] }); out = await state() + ' ' + await marks(); }
    else if (name === 'compose') {
      await js(`t.focus(); t.setSelectionRange(${args[0]}, ${args[0]})`);
      await send('Input.imeSetComposition', { text: args[1], selectionStart: args[1].length, selectionEnd: args[1].length });
      const during = await marks();
      await send('Input.insertText', { text: args[1] });
      out = during + ' ' + await state();
    } else if (name === 'drag') {
      await js('t.focus(); t.select()');
      const e = await edges();
      await mouse('mousePressed', e[0] + 2, 15); await mouse('mouseMoved', e[0] + 8, 17); await settle(); await mouse('mouseMoved', 100, 40); await mouse('mouseMoved', 101, 45); await settle(); await mouse('mouseReleased', 101, 45); await settle();
      out = await state() + ' ' + await js('u.value + " " + seen.join()');
    } else { await js(`t.focus(); t.setSelectionRange(1, 3); t.type = '${args[0]}'; 0`); out = await state() + ' ' + await js('document.activeElement.id'); }
    rows[at] = [type, JSON.stringify(value), op, out].join('\t');
  }
});
mkdirSync('core/src/test/resources/chrome_comparison/controls', { recursive: true });
writeFileSync('core/src/test/resources/chrome_comparison/controls/chrome-password.txt', '# scripts/chrome-recordings/password-field.mjs が書く（Chrome で測った値。手で直さない）\n# 欄の種類\t値\t操作\t結果\n' + rows.join('\n') + '\n');
console.log(rows.length + ' 行');
