// 文字のドラッグ＆ドロップと取り消しの操作の並びを実機の Chrome で動かし、結果を表へ書く（BX-381）。表は場合の一覧も兼ねる: 場合を足すときは、結果の無い塊を書き足して
// から走らせる。
//   node scripts/chrome-recordings/contenteditable-drags.mjs [chrome の場所] [表]   … 表の既定は core/src/test/resources/chrome_comparison/contenteditable/chrome-drags.txt
//
// 頭の page の行が頁。塊の形（空行で区切る。=> より後ろは、この道具が書く）:
//   <名前>
//   drag host 0-2 => <中身> | <フォーカスと選択> | <イベント>
// 操作（先は、頁の要素の id と、文字の番号か end）:
//   at 先 a-b（フォーカスと選択）/ drag 先 a-b（選んで、その上を押して引き始める）/ over 先 番号 / drop 先 番号 / hold Ctrl・free Ctrl（修飾キー）/ cancel（中止）/
//   type X（文字の入力）/ char X（キーとしての 1 文字）/ キー（Enter・Ctrl+z …）/ do 動き / when イベント[:種類] 動き（次の 1 回）/ on イベント 動き（毎回）
// 動き（スクリプト）:
//   select 先 a-b / put 先 番号 X / set 先 X（文字を全て替える）/ html 先 X / wrap 先（文字を <b> で包む）/ lock 先（readonly か contenteditable=false）/
//   disable 先 / free 先 / remove 先 / restore 先（元の所へ）/ last 先（文書の終わりへ）/ focus 先（欄なら先頭へ）/ blur / part 先 a-b・lock-part 先（根の中の <b>）/
//   allow 効果（effectAllowed）/ prevent
// 結果の中身は、始めと違う要素だけ（どれも同じなら =、文書に無ければ (gone)）。
import { readFileSync, writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] || 'core/src/test/resources/chrome_comparison/contenteditable/chrome-drags.txt';
const FONT = readFileSync('core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf').toString('base64');

const [head, ...blocks] = readFileSync(table, 'utf8').replaceAll('\r', '').trim().split(/\n\n+/);
const cases = blocks.map(b => { const [name, ...ops] = b.split('\n'); return { name, ops: ops.map(l => l.split(' =>', 1)[0]), results: [] }; });
const page = head.split('\n').find(l => l.startsWith('page ')).slice(5)
  .replace('<style>', `<style>@font-face{font-family:Ahem;src:url(data:font/ttf;base64,${FONT})}`);

const HELPERS = `
  window.el = Object.fromEntries([...document.querySelectorAll('[id]')].map(e => [e.id, e]));
  window.home = new Map(Object.values(el).map(e => [e, e.nextElementSibling]));
  window.text = e => 'value' in e ? e.value : e.innerHTML;
  window.start = new Map(Object.values(el).map(e => [e, text(e)]));
  window.span = r => r.split('-').map(Number);
  window.settle = () => new Promise(ok => { setTimeout(ok, 500); requestAnimationFrame(() => requestAnimationFrame(() => ok())); });
  window.log = [];
  window.act = {
    select: (id, r) => { const e = el[id], [a, b] = span(r); if (e.setSelectionRange) e.setSelectionRange(a, b); else getSelection().setBaseAndExtent(e.firstChild, a, e.firstChild, b); },
    put: (id, at, s) => { const e = el[id]; if (e.setRangeText) e.setRangeText(s, +at, +at); else e.firstChild.insertData(+at, s); },
    set: (id, s) => { const e = el[id]; if ('value' in e) e.value = s; else e.firstChild.data = s; },
    html: (id, s = '') => { el[id].innerHTML = s; },
    wrap: id => { const b = document.createElement('b'), t = el[id].firstChild; el[id].insertBefore(b, t); b.append(t); },
    lock: id => { if ('readOnly' in el[id]) el[id].readOnly = true; else el[id].contentEditable = 'false'; },
    disable: id => { el[id].disabled = true; },
    free: id => { const e = el[id]; if ('readOnly' in e) e.readOnly = e.disabled = false; else e.contentEditable = 'true'; },
    remove: id => el[id].remove(),
    restore: id => document.body.insertBefore(el[id], home.get(el[id])),
    last: id => document.body.append(el[id]),
    focus: id => { el[id].focus(); el[id].setSelectionRange?.(0, 0); },
    blur: () => document.activeElement.blur(),
    part: (id, r) => { const t = el[id].querySelector('b').firstChild, [a, b] = span(r); getSelection().setBaseAndExtent(t, a, t, b); },
    'lock-part': id => { el[id].querySelector('b').contentEditable = 'false'; },
  };
  window.run = (line, ev) => {
    const [word, ...args] = line.split(' ');
    if (word === 'prevent') ev.preventDefault(); else if (word === 'allow') ev.dataTransfer.effectAllowed = args[0]; else act[word](...args);
  };
  window.hear = (spec, line, once) => {
    const [type, input] = spec.split(':');
    document.addEventListener(type, function on(e) { if (input && e.inputType !== input) return; if (once) document.removeEventListener(type, on); run(line, e); });
  };
  for (const type of ['beforeinput', 'input', 'drop', 'dragend', 'keydown', 'keyup']) document.addEventListener(type, e => {
    if (type.startsWith('key') && !dragging) return;
    const at = e.target.closest ? e.target : e.target.parentElement;
    log.push(type + (e.inputType ? ':' + e.inputType : '') + (type === 'dragend' ? ':' + e.dataTransfer.dropEffect : '') + (type.startsWith('key') ? ':' + e.key : '') + '@' + (at?.id || at?.tagName));
  }, true);
  window.dragging = false;
  window.off = (root, n, o) => { const r = document.createRange(); r.setStart(root, 0); r.setEnd(n, o); return r.toString().length; };
  window.show = () => {
    const texts = Object.values(el).filter(e => !e.isConnected || text(e) !== start.get(e)).map(e => e.id + '=' + (e.isConnected ? text(e) : '(gone)')).join(' ') || '=';
    const a = document.activeElement, s = getSelection(), root = Object.values(el).find(e => !('value' in e) && s.anchorNode && e.contains(s.anchorNode) && e.contains(s.focusNode));
    const at = a.setSelectionRange ? a.selectionStart + '-' + a.selectionEnd : root ? (root === a ? '' : root.id + ':') + off(root, s.anchorNode, s.anchorOffset) + '-' + off(root, s.focusNode, s.focusOffset) : 'none';
    const events = log.join(' '); log = [];
    return (texts + ' | ' + (a.id || a.tagName) + ' ' + at + ' | ' + events).trimEnd();
  };`;

let browser = '';
const left = [...cases];
await chromePages(chrome, 4, async tab => {
  const { send, js, key } = tab, q = JSON.stringify;
  let dragged = null;
  tab.on('Input.dragIntercepted', p => dragged?.(p.data));
  await send('Emulation.setFocusEmulationEnabled', { enabled: true });
  await send('Emulation.setDeviceMetricsOverride', { width: 400, height: 300, deviceScaleFactor: 1, mobile: false });
  await send('Input.setInterceptDrags', { enabled: true });
  browser = (await send('Browser.getVersion')).product;
  // 文字の番号の少し右（end なら文字の無い所）。字は 16px 四方
  const point = (id, at) => js(`(() => { const b = el[${q(id)}].getBoundingClientRect(); return [b.x + ${at === 'end' ? 200 : 16 * at + 1}, b.y + 8]; })()`);
  for (let c; (c = left.shift());) {
    try {
      await js(`document.open(); document.write(${q(page)}); document.close(); document.fonts.load('16px Ahem').then(() => 1)`);
      await js(HELPERS + '1');
      let held = null, inside = false, mods = 0;
      const drag = async (type, [x, y]) => send('Input.dispatchDragEvent', { type, x, y, data: held, modifiers: mods });
      const over = async p => {
        if (!inside) await drag('dragEnter', p);
        inside = true;
        for (let i = 0; i < 2; i++) await drag('dragOver', p);
      };
      const end = async () => { held = null; await js('dragging = false; 1'); }; // 解放は送らない（窓のドラッグでは頁に届かない）
      for (const op of c.ops) {
        const [word, ...args] = op.split(' '), rest = op.slice(word.length + 1);
        if (word === 'at' || word === 'drag') await js(`el[${q(args[0])}].focus(); act.select(${args.map(a => q(a))}); 1`);
        if (word === 'drag') {
          const [a, b] = args[1].split('-').map(Number), [x, y] = await point(args[0], (a + b) / 2);
          const got = new Promise(ok => { dragged = ok; setTimeout(() => ok(null), 1500); });
          await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 });
          for (const d of [3, 8, 14]) await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: x + d, y, button: 'left', buttons: 1 });
          held = await got;
          dragged = null;
          inside = false;
          await js(`dragging = ${held !== null}; 1`);
        } else if (word === 'over' || word === 'drop') {
          const p = await point(...args);
          if (held) {
            await over(p);
            if (word === 'drop') { await drag('drop', p); await end(); }
          }
        } else if (word === 'cancel') {
          if (held) { await drag('dragCancel', [0, 0]); await end(); }
        } else if (word === 'hold' || word === 'free') mods = word === 'hold' ? 2 : 0;
        else if (word === 'type') await send('Input.insertText', { text: rest });
        else if (word === 'char') await key(rest, 0, rest);
        else if (word === 'do') await js(`run(${q(rest)}); 1`);
        else if (word === 'when' || word === 'on') await js(`hear(${q(args[0])}, ${q(args.slice(1).join(' '))}, ${word === 'when'}); 1`);
        else if (word !== 'at') await key(op.split('+').at(-1), op.startsWith('Ctrl+') ? 2 : 0, op === 'Enter' ? '\r' : undefined);
        await js('settle()'); // フォーカスの手直しは描画の更新で起きる
        c.results.push((word === 'drag' && !held ? '(no drag) ' : '') + await js('show()'));
      }
    } catch (e) {
      throw new Error(c.name + ': ' + e.message);
    }
  }
});
writeFileSync(table, [head.replace(/^# Browser: .*$/m, '# Browser: ' + browser), ...cases.map(c => [c.name, ...c.ops.map((op, i) => `${op} => ${c.results[i]}`)].join('\n'))].join('\n\n') + '\n');
console.log(`${cases.length} 件 ${browser}`);
