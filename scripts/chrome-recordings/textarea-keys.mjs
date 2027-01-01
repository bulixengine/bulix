// <textarea> の折り返した行の上の、点の当たり・キーの移動・スクロールを、実機の Chrome で測って表へ書く（BX-345 ⑳。TextareaChromeParityTest が読む）。
//   node scripts/chrome-recordings/textarea-keys.mjs [chrome の場所]   … 表は core/src/test/resources/chrome_comparison/contenteditable/chrome-textarea.txt
//
// 1 行は「形の名前・属性・中身（JSON）・操作・結果」。書体は 1 字が 1em 四方の Ahem。操作は、
//   hit x,y        … 欄の左上から (x, y) を押したときの選択
//   walk@s キー n  … 値の位置 s から、キーを n 回押すたびの選択（値の位置か、固定の端->動く端）
//   type@s 文字    … 位置 s へ置いて打った後の、スクロールの位置と範囲
import { readFileSync, writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const ahem = readFileSync('core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf').toString('base64');
const STYLE = 'body{margin:0}textarea{display:block;box-sizing:content-box;margin:0;border:0;padding:0;width:70px;height:60px;font:10px/10px Ahem;resize:none;scrollbar-width:none}';

const AREAS = {
  wrapped: ['', 'aaa bbb ccc ddd eee'],
  long: ['', 'aaaaaaaaaaaaaaaaa bb'],
  lines: ['', 'aaaaa\nbb\n\ncccccc\n'],
  mixed: ['', 'aa bb cc dd\nee\nff gg hh ii'],
  tab: ['style="width:140px;tab-size:4"', 'a\tbb\tc dd ee\n\tff'],
  spaces: ['', 'aaa    bbb     ccc'],
  hanging: ['', 'aaaaaaa   bbb'],
  center: ['style="text-align:center"', 'aaa bbb cc\nd'],
  end: ['style="text-align:right"', 'aaa bbb cc\nd'],
  indent: ['style="text-indent:20px"', 'aaa bbb ccc'],
  padded: ['style="padding:7px 5px 3px 9px;border:2px solid"', 'aaa bbb ccc'],
  spaced: ['style="letter-spacing:5px;line-height:20px"', 'aaa bbb ccc'],
  nowrap: ['style="white-space:pre"', 'aaa bbb ccc ddd\nee'],
  off: ['wrap=off', 'aaa bbb ccc ddd\nee'],
  small: ['style="height:20px"', 'aaa bbb ccc ddd eee fff'],
  empty: ['', ''],
  tabs: ['style="width:140px;tab-size:2"', '\t\nab\n\t\tc\td\t\ne\t'],
};
// dir=rtl の欄にラテン文字だけを置いた形は測らない（Chrome は Home も End も同じ位置へ動き、合わせる相手にならない）
const POINTS = [-5, 2, 8, 27, 33, 48, 64, 90];
const q = JSON.stringify;

const rows = [];
await chromePages(chrome, 1, async tab => {
  await tab.send('Emulation.setFocusEmulationEnabled', { enabled: true });
  await tab.js(`document.write(${q(`<!DOCTYPE html><style>@font-face{font-family:Ahem;src:url(data:font/ttf;base64,${ahem})}${STYLE}</style><div id=page></div><p style="font:10px Ahem">x</p>`)}); document.close(); document.fonts.ready.then(() => true)`);
  await tab.js(`window.now = () => { const t = document.querySelector('textarea'), a = t.selectionStart, b = t.selectionEnd; return a === b ? '' + a : t.selectionDirection === 'backward' ? b + '->' + a : a + '->' + b; }`);
  const put = async (attributes, text, at) => {
    await tab.js(`(() => { page.innerHTML = ${q(`<div style="padding:20px"><textarea ${attributes}></textarea></div>`)}; const t = document.querySelector('textarea'); t.defaultValue = ${q(text)}; t.focus(); t.setSelectionRange(${at}, ${at}); })()`);
  };
  for (const [name, [attributes, text]] of Object.entries(AREAS)) {
    const row = (op, result) => rows.push([name, attributes, q(text), op, result].join('\t'));
    for (let y = -5; y < 70; y += 10) for (const x of POINTS) {
      await put(attributes, text, 0);
      const inside = await tab.js(`(() => { const r = document.querySelector('textarea').getBoundingClientRect(); return ${x} >= 0 && ${y} >= 0 && ${x} < r.width && ${y} < r.height; })()`);
      if (!inside) continue;
      for (const type of ['mousePressed', 'mouseReleased']) await tab.send('Input.dispatchMouseEvent', { type, x: 20 + x, y: 20 + y, button: 'left', clickCount: 1 });
      row(`hit ${x},${y}`, await tab.js('now()'));
    }
    const starts = [0, 1, 4, 6, 7, 8, 11, text.length].filter((s, i, a) => s <= text.length && a.indexOf(s) === i);
    for (const s of starts) for (const [key, mods, n] of [['ArrowDown', 0, 4], ['ArrowUp', 0, 4], ['Home', 0, 2], ['End', 0, 2], ['ArrowDown', 8, 3], ['ArrowUp', 8, 3], ['End', 8, 1], ['Home', 8, 1], ['ArrowLeft', 0, 1], ['ArrowRight', 0, 1], ['Home', 2, 1], ['End', 2, 1]]) {
      await put(attributes, text, s);
      const seen = [];
      for (let i = 0; i < n; i++) { await tab.key(key, mods); seen.push(await tab.js('now()')); }
      row(`walk@${s} ${mods === 8 ? 'Shift+' : mods === 2 ? 'Control+' : ''}${key} ${n}`, seen.join(' '));
    }
    // 行の端に立ったまま上下へ（End の後の Down・Up は、行の端を目指す）
    for (const keys of [['End', 'ArrowDown', 'ArrowDown', 'ArrowUp'], ['End', 'ArrowRight', 'Home'], ['ArrowDown', 'End', 'ArrowUp', 'ArrowDown'], ['ArrowDown', 'Home', 'ArrowUp', 'End']]) {
      await put(attributes, text, 0);
      const seen = [];
      for (const k of keys) { await tab.key(k, 0); seen.push(await tab.js('now()')); }
      row(`keys ${keys.join(',')}`, seen.join(' '));
    }
    for (const s of text ? [text.length, 0] : [0]) {
      await put(attributes, text, s);
      const seen = [];
      for (const c of ['x', 'yyyy zz', 'w ww www wwww']) {
        await tab.send('Input.insertText', { text: c });
        seen.push(await tab.js(`new Promise(ok => requestAnimationFrame(() => requestAnimationFrame(() => { const t = document.querySelector('textarea'); ok([t.scrollLeft, t.scrollTop, t.scrollWidth, t.scrollHeight].join(',')); })))`));
      }
      row(`type@${s}`, seen.join(' '));
    }
  }
});
writeFileSync('core/src/test/resources/chrome_comparison/contenteditable/chrome-textarea.txt', '# 形の名前\t属性\t中身\t操作\t結果（scripts/chrome-recordings/textarea-keys.mjs が書く。手で直さない）\n' + rows.join('\n') + '\n');
console.log(rows.length + ' 行');
