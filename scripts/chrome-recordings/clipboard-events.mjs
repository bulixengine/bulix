// copy・cut・paste のイベントと、その受け手がしたことの後の結果を、実機の Chrome で測って表へ書く（BX-376。ClipboardEventsChromeParityTest が読む）。
//   node scripts/chrome-recordings/clipboard-events.mjs [chrome の場所] [表]   … 表の既定は core/src/test/resources/chrome_comparison/activation/chrome-clipboard.txt
//
// 組は 所（フォーカスと選択）× キー × 受け手のすること の全て。足すときは、ここと ClipboardEventsChromeParityTest の両方に同じ名前で書いてから走らせる。
// 画面なしの Chrome は、窓のクリップボードではなく自分の中のものを使う。
import { writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] || 'core/src/test/resources/chrome_comparison/activation/chrome-clipboard.txt';

const PAGE = `<div id=host contenteditable>abcdef</div><div id=plain contenteditable=plaintext-only>abcdef</div><p id=p>paragraph</p><input id=line value=abcdef>`
  + `<textarea id=area>abcdef</textarea><input id=pw type=password value=abcdef><input id=ro readonly value=abcdef><button id=b>b</button><textarea id=seed></textarea>`;

const RIG = `
  document.body.innerHTML = ${JSON.stringify(PAGE)};
  const $ = id => document.getElementById(id);
  const PLACES = {
    'host 1-4': () => { $('host').focus(); getSelection().setBaseAndExtent($('host').firstChild, 1, $('host').firstChild, 4); },
    'host 2': () => { $('host').focus(); getSelection().collapse($('host').firstChild, 2); },
    'plain 1-4': () => { $('plain').focus(); getSelection().setBaseAndExtent($('plain').firstChild, 1, $('plain').firstChild, 4); },
    'line 1-4': () => { $('line').focus(); $('line').setSelectionRange(1, 4); },
    'line 2': () => { $('line').focus(); $('line').setSelectionRange(2, 2); },
    'area 1-4': () => { $('area').focus(); $('area').setSelectionRange(1, 4); },
    'pw 1-4': () => { $('pw').focus(); $('pw').setSelectionRange(1, 4); },
    'ro 1-4': () => { $('ro').focus(); $('ro').setSelectionRange(1, 4); },
    'p 1-4': () => { getSelection().setBaseAndExtent($('p').firstChild, 1, $('p').firstChild, 4); },
    'b': () => { $('b').focus(); },
    'b+p 1-4': () => { $('b').focus(); getSelection().setBaseAndExtent($('p').firstChild, 1, $('p').firstChild, 4); },
    'none': () => { },
  };
  const HANDLERS = {
    'none': () => {},
    'prevent': e => e.preventDefault(),
    'set': e => e.clipboardData.setData('text/plain', 'SET'),
    'set+prevent': e => { e.clipboardData.setData('text/plain', 'SET'); e.preventDefault(); },
    'own+prevent': e => { e.clipboardData.setData('application/x-own', 'OWN'); e.preventDefault(); },
    'html+prevent': e => { e.clipboardData.setData('text/html', '<b>H</b>'); e.clipboardData.setData('text/plain', 'H'); e.clipboardData.setData('application/x-own', 'OWN'); e.preventDefault(); },
    'clear': e => e.clipboardData.clearData(),
    'focusLine': () => $('line').focus(),
    'throw': () => { throw new Error('page'); },
  };
  addEventListener('error', e => e.preventDefault());
  const data = t => t === null ? 'null' : '{' + [...t.types].filter(x => x !== 'text/html').map(x => x + '=' + t.getData(x)).join(',') + (t.types.includes('text/html') ? ' +html' : '') + '}';
  let log = [], handler = null, on = '', kept = null;
  for (const type of ['copy', 'cut', 'paste', 'beforeinput', 'input', 'select']) document.addEventListener(type, e => {
    const at = '@' + (e.target.id || e.target.nodeName);
    if (e instanceof ClipboardEvent) {
      const before = data(e.clipboardData);
      const flags = (e.bubbles ? 'b' : '') + (e.cancelable ? 'c' : '') + (e.composed ? 'o' : '');
      kept = e.clipboardData;
      const at2 = log.push(type + at + ':' + flags + before) - 1;
      if (type === on) { const was = data(e.clipboardData); try { HANDLERS[handler](e); } finally { const now = data(e.clipboardData); if (now !== was) log[at2] += '>' + now; } }
    } else if (type !== 'select') log.push(type + ':' + e.inputType + at + ' data=' + JSON.stringify(e.data) + ' transfer=' + data(e.dataTransfer));
  }, true);
  const value = id => 'value' in $(id) ? $(id).value : $(id).innerHTML;
  globalThis.start = (place, type, how) => {
    document.activeElement.blur();
    getSelection().removeAllRanges();
    $('host').textContent = $('plain').textContent = 'abcdef';
    for (const id of ['line', 'area', 'pw', 'ro']) $(id).value = 'abcdef';
    $('seed').value = '';
    $('line').setSelectionRange(6, 6); // 前の組のキャレットを残さない
    PLACES[place]();
    log = []; handler = how; on = type; kept = null;
  };
  globalThis.end = () => {
    const values = ['host', 'plain', 'line', 'area', 'pw', 'ro'].filter(id => value(id) !== 'abcdef').map(id => id + '=' + value(id)).join(' ');
    const a = document.activeElement, s = getSelection();
    const sel = a.value !== undefined && a.selectionStart !== undefined && a.selectionStart !== null ? a.selectionStart + '-' + a.selectionEnd
      : s.rangeCount ? s.anchorOffset + '-' + s.focusOffset : '-';
    const out = log.join('; ') + ' | ' + (values || '=') + ' | ' + (a.id || a.nodeName) + ' ' + sel + (kept ? ' | after ' + data(kept) : ' | -');
    on = ''; log = [];
    return out;
  };
  // 今のクリップボードの中身を、素の貼り付けで読む
  globalThis.look = () => { $('seed').value = ''; $('seed').focus(); log = []; on = ''; };
  globalThis.looked = () => log[0].replace(/^paste@seed:bco?/, '');
  globalThis.seed = () => { $('seed').focus(); log = []; on = 'copy'; handler = 'html+prevent'; };
  globalThis.names = () => [Object.keys(PLACES), Object.keys(HANDLERS)];
  globalThis.made = () => {
    const out = [], show = (n, f) => { let r; try { r = f(); } catch (e) { r = e.name; } out.push('new ' + n + ' => ' + r); };
    const flags = e => e.type + ' ' + (e.bubbles ? 'b' : '') + (e.cancelable ? 'c' : '') + (e.composed ? 'o' : '') + ' ' + data(e.clipboardData);
    show('type', () => flags(new ClipboardEvent('copy')));
    show('init', () => { const t = new DataTransfer(); t.setData('text/plain', 'T'); return flags(new ClipboardEvent('paste', { clipboardData: t, bubbles: true, cancelable: true })); });
    show('dispatch paste', () => { $('line').value = 'abcdef'; $('line').focus(); const t = new DataTransfer(); t.setData('text/plain', 'T'); $('line').dispatchEvent(new ClipboardEvent('paste', { clipboardData: t, bubbles: true, cancelable: true })); return $('line').value + ' ' + data(t); });
    show('dispatch cut', () => { $('line').value = 'abcdef'; $('line').focus(); $('line').select(); const t = new DataTransfer(); $('line').dispatchEvent(new ClipboardEvent('cut', { clipboardData: t, bubbles: true, cancelable: true })); return $('line').value + ' ' + data(t); });
    return out;
  };
`;

await chromePages(chrome, 1, async tab => {
  await tab.send('Page.enable');
  await tab.send('Emulation.setFocusEmulationEnabled', { enabled: true });
  await tab.js(`document.open(); document.write('<!DOCTYPE html><style>*{margin:0}</style><body>'); document.close(); (() => { ${RIG} })()`);
  const rows = [], KEY = { copy: 'c', cut: 'x', paste: 'v' };
  const [places, handlers] = await tab.js('names()');
  for (const type of Object.keys(KEY)) for (const place of places) for (const how of handlers) {
    await tab.js('seed()');
    await tab.key('c', 2);
    await tab.js(`start(${JSON.stringify(place)}, ${JSON.stringify(type)}, ${JSON.stringify(how)})`);
    await tab.key(KEY[type], 2);
    const got = await tab.js('end()');
    await tab.js('look()');
    await tab.key('v', 2);
    rows.push(`${type} ${place} ${how} => ${got} | board ${await tab.js('looked()')}`);
  }
  rows.push(...await tab.js('made()'));
  const version = (await tab.js('navigator.userAgent')).match(/Chrome\/(\d+)/)[1];
  writeFileSync(table, `# copy・cut・paste のイベントと、受け手がしたことの後の、Chrome ${version} の結果（BX-376）。生成物（node scripts/chrome-recordings/clipboard-events.mjs）。\n`
    + '# 行: キー 所（フォーカスと選択） 受け手のすること => 起きたイベント（旗 b=伝わる c=止められる o=境界を越える・中身。受け手が変えたら > の後） | 変わった値 | フォーカスと選択 | 終わった後の clipboardData | クリップボードの中身\n'
    + rows.join('\n') + '\n');
  console.log(rows.length + ' 件');
});
