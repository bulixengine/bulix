// 画像の load・error と動画の loadeddata・error の、届くイベントと順・その時の値を、実機の Chrome で測って表へ書く（BX-397。
// MediaLoadsChromeParityTest が読む）。
//   node scripts/chrome-recordings/media-loads.mjs [chrome の場所] [表]   … 表の既定は core/src/test/resources/chrome_comparison/activation/chrome-media-loads.txt
//
// 組は 要素 × すること の全て。足すときは、ここと MediaLoadsChromeParityTest の両方に同じ名前で書いてから走らせる。中身はこのスクリプトの中の
// サーバーが返す（どの画像も小さい。/slow- はほかが済んでから返す）。
import { createServer } from 'node:http';
import { readFileSync, writeFileSync } from 'node:fs';
import { deflateSync } from 'node:zlib';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] || 'core/src/test/resources/chrome_comparison/activation/chrome-media-loads.txt';

function crc(buf) {
  let c = ~0;
  for (const b of buf) { c ^= b; for (let k = 0; k < 8; k++) c = c & 1 ? (c >>> 1) ^ 0xEDB88320 : c >>> 1; }
  return ~c >>> 0;
}
function chunk(type, data) {
  const out = Buffer.alloc(12 + data.length);
  out.writeUInt32BE(data.length, 0); out.write(type, 4, 'latin1'); data.copy(out, 8);
  out.writeUInt32BE(crc(out.subarray(4, 8 + data.length)), 8 + data.length);
  return out;
}
/** w × h の 1 色の PNG。 */
function png(w, h, rgb) {
  const head = Buffer.alloc(13);
  head.writeUInt32BE(w, 0); head.writeUInt32BE(h, 4); head[8] = 8; head[9] = 2;
  const row = Buffer.concat([Buffer.from([0]), ...Array.from({ length: w }, () => Buffer.from(rgb))]);
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4E, 0x47, 13, 10, 26, 10]), chunk('IHDR', head), chunk('IDAT', deflateSync(Buffer.concat(Array.from({ length: h }, () => row)))), chunk('IEND', Buffer.alloc(0))]);
}
const A = png(8, 6, [255, 0, 0]), B = png(10, 4, [0, 0, 255]);
const badBody = Buffer.from(A); badBody.fill(0x55, 45, badBody.length - 20); // 頭は読めて、画素は壊れている
const SVG = body => Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" ${body}><rect width="10" height="10"/></svg>`);

const FILES = {
  'a.png': ['image/png', A], 'b.png': ['image/png', B], 'cut.png': ['image/png', A.subarray(0, A.length - 24)], 'body.png': ['image/png', badBody],
  'broken.png': ['image/png', Buffer.from('not an image at all, really')], 'empty.png': ['image/png', Buffer.alloc(0)],
  'sized.svg': ['image/svg+xml', SVG('width="30" height="20"')], 'ratio.svg': ['image/svg+xml', SVG('viewBox="0 0 10 20"')],
  'wide.svg': ['image/svg+xml', SVG('viewBox="0 0 80 20"')], 'width.svg': ['image/svg+xml', SVG('width="40" viewBox="0 0 10 20"')],
  'only.svg': ['image/svg+xml', SVG('width="40"')],
  'bare.svg': ['image/svg+xml', SVG('')], 'broken.svg': ['image/svg+xml', Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"><rect')],
  'a.mp4': ['video/mp4', null], 'broken.mp4': ['video/mp4', Buffer.from('not a video at all, really')],
};
FILES['a.mp4'][1] = readFileSync('core/src/test/resources/media/h264_aac.mp4');
FILES['b.webm'] = ['video/webm', readFileSync('core/src/test/resources/media/vp9_opus.webm')];
FILES['a.mp3'] = ['audio/mpeg', readFileSync('core/src/test/resources/media/cbr.mp3')];

const PAGE = '<!DOCTYPE html><title>loads</title><div id=host></div><div id=other></div>';
const server = createServer((q, r) => {
  const name = new URL(q.url, 'http://x').pathname.slice(1);
  if (name === '') { r.setHeader('content-type', 'text/html'); r.end(PAGE); return; }
  const slow = name.startsWith('slow-'), file = name.replace(/^slow-/, '').replace(/^gone-/, '');
  const [type, body] = FILES[file] ?? ['text/plain', Buffer.from('missing')];
  setTimeout(() => {
    r.statusCode = name.startsWith('gone-') || !FILES[file] ? 404 : 200;
    r.setHeader('content-type', type);
    const range = /bytes=(\d+)-(\d*)/.exec(q.headers.range ?? '');
    if (range && r.statusCode === 200 && !type.startsWith('image')) {
      const from = +range[1], to = range[2] ? Math.min(+range[2], body.length - 1) : body.length - 1;
      r.statusCode = 206;
      r.setHeader('content-range', `bytes ${from}-${to}/${body.length}`);
      r.setHeader('accept-ranges', 'bytes');
      r.end(body.subarray(from, to + 1));
    } else r.end(body);
  }, slow ? 120 : 15);
});
await new Promise(ok => server.listen(0, '127.0.0.1', ok));
const base = `http://127.0.0.1:${server.address().port}/`;

// 画像: i は <img id=i>（受け手は付けてある）、u(名前) はこの組だけの URL、host・other は頁の箱、tick は次のタスク、quiet は静かになるまで待つ
const IMAGES = {
  'attached': `host.append(i); i.src = u('a.png');`,
  'detached': `i.src = u('a.png');`,
  'hidden': `i.style.display = 'none'; host.append(i); i.src = u('a.png');`,
  'src then attached': `i.src = u('a.png'); host.append(i);`,
  'parsed': `host.innerHTML = '<img id=i src="' + u('a.png') + '">'; watch(host.firstChild);`,
  'parsed detached': `const d = document.createElement('div'); d.innerHTML = '<img id=i src="' + u('a.png') + '">'; watch(d.firstChild);`,
  'missing': `host.append(i); i.src = u('no.png');`,
  'missing with a picture': `host.append(i); i.src = u('gone-a.png');`,
  'broken': `host.append(i); i.src = u('broken.png');`,
  'broken detached': `i.src = u('broken.png');`,
  'no bytes': `host.append(i); i.src = u('empty.png');`,
  'cut short': `host.append(i); i.src = u('cut.png');`,
  'broken pixels': `host.append(i); i.src = u('body.png');`,
  'svg with a size': `host.append(i); i.src = u('sized.svg');`,
  'svg with a ratio': `host.append(i); i.src = u('ratio.svg');`,
  'svg with a wide ratio': `host.append(i); i.src = u('wide.svg');`,
  'svg with a width and a ratio': `host.append(i); i.src = u('width.svg');`,
  'svg with a width': `host.append(i); i.src = u('only.svg');`,
  'svg with nothing': `host.append(i); i.src = u('bare.svg');`,
  'broken svg': `host.append(i); i.src = u('broken.svg');`,
  'data': `host.append(i); i.src = DATA;`,
  'broken data': `host.append(i); i.src = 'data:image/png;base64,AAAA';`,
  'nothing': `host.append(i);`,
  'empty src': `host.append(i); i.src = '';`,
  'src removed at once': `host.append(i); i.src = u('a.png'); i.removeAttribute('src');`,
  'src removed while loading': `host.append(i); i.src = u('slow-a.png'); await tick(); i.removeAttribute('src');`,
  'src removed after load': `host.append(i); i.src = u('a.png'); await quiet(); i.removeAttribute('src');`,
  'src emptied after load': `host.append(i); i.src = u('a.png'); await quiet(); i.src = '';`,
  'replaced at once': `host.append(i); i.src = u('a.png'); i.src = u('b.png');`,
  'replaced while loading': `host.append(i); i.src = u('slow-a.png'); await tick(); i.src = u('b.png');`,
  'replaced by broken while loading': `host.append(i); i.src = u('slow-a.png'); await tick(); i.src = u('broken.png');`,
  'broken replaced while loading': `host.append(i); i.src = u('slow-broken.png'); await tick(); i.src = u('b.png');`,
  'replaced after load': `host.append(i); i.src = u('a.png'); await quiet(); i.src = u('slow-b.png'); mark(); await tick(); mark();`,
  'replaced by broken after load': `host.append(i); i.src = u('a.png'); await quiet(); i.src = u('broken.png');`,
  'broken replaced': `host.append(i); i.src = u('broken.png'); await quiet(); i.src = u('b.png');`,
  'same src at once': `host.append(i); i.src = u('a.png'); i.src = u('a.png');`,
  'same src while loading': `host.append(i); i.src = u('slow-a.png'); await tick(); i.src = u('slow-a.png');`,
  'same src after load': `host.append(i); i.src = u('a.png'); await quiet(); i.src = u('a.png');`,
  'same broken src again': `host.append(i); i.src = u('broken.png'); await quiet(); i.src = u('broken.png');`,
  'back to the first': `host.append(i); i.src = u('a.png'); await quiet(); i.src = u('b.png'); await quiet(); i.src = u('a.png');`,
  'moved while loading': `host.append(i); i.src = u('slow-a.png'); await tick(); other.append(i);`,
  'moved after load': `host.append(i); i.src = u('a.png'); await quiet(); other.append(i);`,
  'removed while loading': `host.append(i); i.src = u('slow-a.png'); await tick(); i.remove();`,
  'broken removed while loading': `host.append(i); i.src = u('slow-broken.png'); await tick(); i.remove();`,
  'removed after load': `host.append(i); i.src = u('a.png'); await quiet(); i.remove();`,
  'shown after load': `i.style.display = 'none'; host.append(i); i.src = u('a.png'); await quiet(); i.style.display = '';`,
  'next in load': `i.addEventListener('load', () => { i.src = u('b.png'); }, { once: true }); host.append(i); i.src = u('a.png');`,
  'fallback in error': `i.addEventListener('error', () => { i.src = u('b.png'); }, { once: true }); host.append(i); i.src = u('broken.png');`,
  'removed in load': `i.addEventListener('load', () => i.remove(), { once: true }); host.append(i); i.src = u('a.png');`,
  'srcset': `host.append(i); i.srcset = u('a.png') + ' 1x';`,
  'srcset over src': `host.append(i); i.srcset = u('a.png') + ' 1x'; i.src = u('b.png');`,
  'srcset 2x': `host.append(i); i.srcset = u('a.png') + ' 2x';`,
  'srcset with widths': `host.append(i); i.sizes = '4px'; i.srcset = u('a.png') + ' 8w';`,
  'srcset added after load': `host.append(i); i.src = u('b.png'); await quiet(); i.srcset = u('a.png') + ' 1x';`,
  'srcset removed after load': `host.append(i); i.srcset = u('a.png') + ' 1x'; i.src = u('b.png'); await quiet(); i.removeAttribute('srcset');`,
  'sizes changed after load': `host.append(i); i.sizes = '4px'; i.srcset = u('a.png') + ' 8w'; await quiet(); i.sizes = '8px';`,
  'alt changed after load': `host.append(i); i.src = u('a.png'); await quiet(); i.alt = 'x'; i.width = 20;`,
  'cloned after load': `host.append(i); i.src = u('a.png'); await quiet(); watch(i.cloneNode()).id = 'c';`,
  'cloned while loading': `host.append(i); i.src = u('slow-a.png'); await tick(); watch(i.cloneNode()).id = 'c';`,
  'two of the same': `host.append(i); i.src = u('a.png'); const c = watch(document.createElement('img')); c.id = 'c'; host.append(c); c.src = u('a.png');`,
  'second after the first': `host.append(i); i.src = u('a.png'); await quiet(); const c = watch(document.createElement('img')); c.id = 'c'; host.append(c); c.src = u('a.png'); mark(c); await tick(); mark(c);`,
  'in an inert document': `const d = new DOMParser().parseFromString('<img id=i src="' + u('a.png') + '">', 'text/html'); watch(d.querySelector('img'));`,
  'adopted from an inert document': `const d = new DOMParser().parseFromString('<img id=i src="' + u('a.png') + '">', 'text/html'); host.append(watch(d.querySelector('img')));`,
  'in a template': `host.innerHTML = '<template><img id=i src="' + u('a.png') + '"></template>'; watch(host.firstChild.content.firstChild);`,
  'template cloned': `host.innerHTML = '<template><img id=i src="' + u('a.png') + '"></template>'; watch(host.firstChild.content.firstChild.cloneNode()).id = 'c';`,
  'document ends while loading': `const f = document.createElement('iframe'); host.append(f); const d = f.contentDocument; const x = watch(d.createElement('img')); x.id = 'i'; d.body.append(x); x.src = u('slow-a.png'); await tick(); f.remove();`,
  'path': `const seen = (n, name) => { for (const t of ['load', 'error']) for (const c of [true, false]) n.addEventListener(t, e => { if (e.target === i) log.push(name + (c ? '>' : '<')); }, c); }; seen(document, 'document'); seen(window, 'window'); seen(host, 'host'); host.append(i); i.src = u('a.png');`,
};
// 動画と音: i は <video id=i>、a は <audio id=a>
const MEDIA = {
  'video': `host.append(i); i.src = u('a.mp4');`,
  'video webm': `host.append(i); i.src = u('b.webm');`,
  'video detached': `i.src = u('a.mp4');`,
  'video hidden': `i.style.display = 'none'; host.append(i); i.src = u('a.mp4');`,
  'audio': `host.append(a); a.src = u('a.mp3');`,
  'video missing': `host.append(i); i.src = u('no.mp4');`,
  'video broken': `host.append(i); i.src = u('broken.mp4');`,
  'audio missing': `host.append(a); a.src = u('no.mp3');`,
  'video without src': `host.append(i);`,
  'video empty src': `host.append(i); i.src = '';`,
  'video replaced while loading': `host.append(i); i.src = u('slow-a.mp4'); await tick(); i.src = u('b.webm');`,
  'video broken replaced while loading': `host.append(i); i.src = u('slow-broken.mp4'); await tick(); i.src = u('b.webm');`,
  'video replaced after load': `host.append(i); i.src = u('a.mp4'); await quiet(); i.src = u('b.webm');`,
  'video replaced by broken after load': `host.append(i); i.src = u('a.mp4'); await quiet(); i.src = u('broken.mp4');`,
  'video broken replaced': `host.append(i); i.src = u('broken.mp4'); await quiet(); i.src = u('a.mp4'); mark();`,
  'video same src after load': `host.append(i); i.src = u('a.mp4'); await quiet(); i.src = u('a.mp4');`,
  'video same broken src again': `host.append(i); i.src = u('broken.mp4'); await quiet(); i.src = u('broken.mp4'); mark();`,
  'video src removed after load': `host.append(i); i.src = u('a.mp4'); await quiet(); i.removeAttribute('src');`,
  'video src removed after an error': `host.append(i); i.src = u('broken.mp4'); await quiet(); i.removeAttribute('src'); mark();`,
  'video moved while loading': `host.append(i); i.src = u('slow-a.mp4'); await tick(); other.append(i);`,
  'video moved after load': `host.append(i); i.src = u('a.mp4'); await quiet(); other.append(i);`,
  'video removed while loading': `host.append(i); i.src = u('slow-a.mp4'); await tick(); i.remove();`,
  'video fallback in error': `i.addEventListener('error', () => { i.src = u('a.mp4'); }, { once: true }); host.append(i); i.src = u('broken.mp4');`,
  'video document ends while loading': `const f = document.createElement('iframe'); host.append(f); const d = f.contentDocument; const x = watch(d.createElement('video')); x.id = 'i'; d.body.append(x); x.src = u('slow-a.mp4'); await tick(); f.remove();`,
};

const RIG = data => `
  globalThis.run = async (name, body, n) => {
    const host = document.getElementById('host'), other = document.getElementById('other');
    host.replaceChildren(); other.replaceChildren();
    const DATA = ${JSON.stringify(data)};
    const log = [];
    let last = performance.now();
    const short = s => s === '' ? '-' : s.startsWith('data:') ? 'data' : new URL(s).pathname.slice(1).replace(/^slow-/, '');
    const state = e => e instanceof HTMLMediaElement || !('naturalWidth' in e) ? (e.error ? 'E' + e.error.code : 'ok')
      : (e.complete ? 'done ' : 'wait ') + e.naturalWidth + 'x' + e.naturalHeight + ' ' + short(e.currentSrc);
    const watch = el => {
      for (const t of ['load', 'error', 'loadstart', 'loadedmetadata', 'loadeddata', 'emptied', 'abort']) el.addEventListener(t, e => {
        last = performance.now();
        log.push(t + '@' + el.id + ':' + (e.bubbles ? 'b' : '') + (e.cancelable ? 'c' : '') + (e.isTrusted ? 't' : '') + e.constructor.name.replace(/Event$/, '') + '[' + state(el) + ']');
      });
      return el;
    };
    const u = f => ${JSON.stringify(base)} + f + '?' + n;
    const tick = () => new Promise(ok => setTimeout(ok, 40));
    const quiet = async () => { last = performance.now(); while (performance.now() - last < 260) await new Promise(ok => setTimeout(ok, 20)); log.push('~'); };
    const i = watch(document.createElement(name.startsWith('video') ? 'video' : 'img')), a = watch(document.createElement('audio'));
    i.id = 'i'; a.id = 'a';
    const mark = e => log.push('(' + state(e ?? i) + ')');
    const main = name.startsWith('audio') ? a : i;
    await new Function('i', 'a', 'u', 'host', 'other', 'tick', 'quiet', 'mark', 'watch', 'log', 'DATA', 'return (async () => {' + body + '})()')(i, a, u, host, other, tick, quiet, mark, watch, log, DATA);
    log.push('|');
    await quiet(); log.pop();
    log.push('| ' + state(main));
    return log.join(' ');
  };`;

const names = [...Object.entries(IMAGES), ...Object.entries(MEDIA)];
const rows = new Map();
let next = 0, version = '';
const dataUrl = 'data:image/png;base64,' + A.toString('base64');
await chromePages(chrome, 6, async tab => {
  await tab.send('Page.enable');
  const loaded = new Promise(ok => tab.on('Page.loadEventFired', ok));
  await tab.send('Page.navigate', { url: base });
  await loaded;
  version ||= (await tab.js('navigator.userAgent')).match(/Chrome\/(\d+)/)[1];
  await tab.js(RIG(dataUrl));
  while (next < names.length) {
    const n = next++, [name, body] = names[n];
    rows.set(name, await tab.js(`run(${JSON.stringify(name)}, ${JSON.stringify(body)}, ${n})`));
  }
});
server.close();
server.closeAllConnections();
writeFileSync(table, `# 画像の load・error と動画の loadeddata・error の、Chrome ${version} の結果（BX-397）。生成物（node scripts/chrome-recordings/media-loads.mjs）。
# 行: すること => 起きたイベント（旗 b=伝わる c=止められる t=本物・型・その時の値） ・~ は静かになるまで待った所・( ) は途中の値・| はすることの終わり | 終わりの値
# 値: 画像は complete（done・wait）と naturalWidth × naturalHeight と currentSrc、動画と音は error の code（E1〜E4。無ければ ok）
` + names.map(([name]) => name + ' => ' + rows.get(name)).join('\n') + '\n');
console.log(rows.size + ' 組');
