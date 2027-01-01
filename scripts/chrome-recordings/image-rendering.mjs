// image-rendering の画素の取り方（どの画素が、画像のどの画素になるか）を実機の Chrome で測り、表に書く（BX-397）。ImageRenderingChromeParityTest が読む。
// 使い方: node scripts/chrome-recordings/image-rendering.mjs [chrome の場所] [表の場所]
import { writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] ?? 'core/src/test/resources/chrome_comparison/activation/chrome-image-rendering.txt';
const CELL = 64, COLS = 10, NW = 5, NH = 4;

// 1 組 = 64 × 64 の枠の中の要素 1 つ。IMG は画像（幅 5・高さ 4。画素 (x, y) の色は赤 = 40x + 20・緑 = 40y + 20）の URL
const CASES = [];
const add = (name, html) => CASES.push([name, html]);
for (const v of ['pixelated', 'crisp-edges']) {
  for (const w of [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13, 15, 20, 23, 31, 50, 60]) add(`img ${v} ${w}`, `<img src="IMG" style="image-rendering:${v};width:${w}px;height:${Math.max(1, Math.round(w * 0.9))}px">`);
}
for (const at of [0.25, 0.5, 0.75]) for (const w of [10, 13, 23, 3]) add(`img at ${at} ${w}`, `<img src="IMG" style="image-rendering:pixelated;margin-left:${at}px;margin-top:${at}px;width:${w}px;height:${w}px">`);
for (const w of [7.5, 12.5, 22.4]) add(`img size ${w}`, `<img src="IMG" style="image-rendering:pixelated;width:${w}px;height:${w}px">`);
add('img cover', `<img src="IMG" style="image-rendering:pixelated;width:31px;height:50px;object-fit:cover">`);
add('img contain', `<img src="IMG" style="image-rendering:pixelated;width:50px;height:50px;object-fit:contain">`);
add('img scaled', `<img src="IMG" style="image-rendering:pixelated;transform:scale(5.3);transform-origin:0 0">`);
add('img inherited', `<div style="image-rendering:pixelated"><img src="IMG" style="width:23px;height:23px"></div>`);
add('background', `<div style="image-rendering:pixelated;width:40px;height:40px;background:url(IMG) 0 0/40px 40px no-repeat"></div>`);
add('background tiled', `<div style="image-rendering:pixelated;width:50px;height:50px;background:url(IMG) 0 0/13px 13px"></div>`);
add('background tiled at 3', `<div style="image-rendering:pixelated;width:50px;height:50px;background:url(IMG) 3px 2px/20px 16px"></div>`);
add('border image', `<div style="image-rendering:pixelated;box-sizing:border-box;width:50px;height:50px;border:12px solid;border-image:url(IMG) 1 fill / 12px stretch"></div>`);
add('canvas', `<canvas width=5 height=4 style="image-rendering:pixelated;width:31px;height:31px"></canvas>`);
add('canvas crisp', `<canvas width=5 height=4 style="image-rendering:crisp-edges;width:12px;height:50px"></canvas>`);

const VALUES = ['auto', 'smooth', 'high-quality', 'crisp-edges', 'pixelated', 'optimizeSpeed', 'optimizeQuality', '-webkit-optimize-contrast', '-moz-crisp-edges', 'nearest'];
const out = [];
let version = '';
await chromePages(chrome, 1, async tab => {
  await tab.send('Page.enable');
  version = (await tab.js('navigator.userAgent')).match(/Chrome\/(\d+)/)[1];
  for (const dpr of [1, 1.5]) {
    const W = CELL * COLS, H = CELL * Math.ceil(CASES.length / COLS);
    await tab.send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: dpr, mobile: false });
    await tab.js(`(async () => {
      const c = document.createElement('canvas'); c.width = ${NW}; c.height = ${NH};
      const paint = g => { for (let y = 0; y < ${NH}; y++) for (let x = 0; x < ${NW}; x++) { g.fillStyle = 'rgb(' + (40 * x + 20) + ',' + (40 * y + 20) + ',255)'; g.fillRect(x, y, 1, 1); } };
      paint(c.getContext('2d'));
      const url = c.toDataURL();
      document.head.innerHTML = '<style>body{margin:0;background:#000}img,canvas{display:block}.c{position:absolute;overflow:hidden;width:${CELL}px;height:${CELL}px}</style>';
      document.body.innerHTML = ${JSON.stringify(CASES.map(([, h], i) => `<div class=c style="left:${(i % COLS) * CELL}px;top:${Math.floor(i / COLS) * CELL}px">${h}</div>`).join(''))}.replaceAll('IMG', url);
      for (const k of document.querySelectorAll('canvas')) paint(k.getContext('2d'));
      await Promise.all([...document.images].map(i => i.decode()));
      await new Promise(ok => requestAnimationFrame(() => requestAnimationFrame(ok)));
    })()`);
    const shot = (await tab.send('Page.captureScreenshot', { format: 'png' })).data;
    const maps = await tab.js(`(async () => {
      const i = new Image(); i.src = 'data:image/png;base64,${shot}'; await i.decode();
      const c = new OffscreenCanvas(i.width, i.height), g = c.getContext('2d'); g.drawImage(i, 0, 0);
      const size = Math.round(${CELL} * ${dpr}), out = [];
      for (let n = 0; n < ${CASES.length}; n++) {
        const d = g.getImageData((n % ${COLS}) * size, Math.floor(n / ${COLS}) * size, size, size).data;
        const at = (x, y) => { const p = (y * size + x) * 4; return d[p + 2] === 0 ? '.' : (d[p] - 20) % 40 || (d[p + 1] - 20) % 40 || d[p + 2] !== 255 ? '?' : [(d[p] - 20) / 40, (d[p + 1] - 20) / 40]; };
        let cx = 0, cy = 0;
        while (cx < size && !Array.from({ length: size }, (_, y) => at(cx, y)).some(v => Array.isArray(v))) cx++;
        while (cy < size && !Array.isArray(at(cx, cy))) cy++;
        const pick = (v, k) => Array.isArray(v) ? v[k] : v;
        out.push(Array.from({ length: size }, (_, x) => pick(at(x, cy), 0)).join('').replace(/\\.+$/, '') + ' ' + Array.from({ length: size }, (_, y) => pick(at(cx, y), 1)).join('').replace(/\\.+$/, ''));
      }
      return out;
    })()`);
    CASES.forEach(([name, html], i) => out.push([name, dpr, html, maps[i]].join('\t')));
  }
  for (const v of VALUES) out.push(['value', v, await tab.js(`(() => { const d = document.createElement('div'); d.style.imageRendering = ${JSON.stringify(v)}; document.body.append(d); return (d.style.imageRendering || '-') + ' ' + getComputedStyle(d).imageRendering; })()`)].join('\t'));
});
writeFileSync(table, `# image-rendering の画素の取り方の、Chrome ${version} の結果（BX-397）。生成物（node scripts/chrome-recordings/image-rendering.mjs）。
# 名前 <TAB> 画面の細かさ <TAB> 64 × 64 の枠の中の要素（IMG は 5 × 4 の画像）<TAB> 左から右への画素が取った画像の列・上から下への画素が取った行（. は絵が無い・? は混ざった色）
# value の行: 値 <TAB> 書いた後の style の値と算出値
` + out.join('\n') + '\n');
console.log(out.length + ' 行');
