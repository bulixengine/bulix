// Element.scrollIntoView の引数ごとの、着いた後のスクロールの位置を、実機の Chrome で測って表へ書く（BX-376。ScrollIntoViewChromeParityTest が読む）。
//   node scripts/chrome-recordings/scroll-into-view.mjs [chrome の場所] [表]   … 表の既定は core/src/test/resources/chrome_comparison/activation/chrome-scroll-into-view.txt
//
// 頁の形は表の「page 名前 HTML」の行に書く（道具と試験が同じ行を読む）。形を足すときは、PAGES に足してから走らせる。
import { writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[2] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const table = process.argv[3] || 'core/src/test/resources/chrome_comparison/activation/chrome-scroll-into-view.txt';

const HEAD = '<!DOCTYPE html><style>*{margin:0;padding:0;border:0}html{overflow:hidden}.s{overflow:hidden;width:200px;height:120px}.c{width:600px;height:500px;position:relative}'
  + '#t{position:absolute;left:250px;top:200px;width:40px;height:20px}</style><body>';
const page = (style, inside = '', box = '', content = '') => `<div id=s class=s style='${box}'><div class=c style='${content}'><div id=t style='${style}'>${inside}</div></div></div>`;
const PAGES = {
  small: page(''),
  framed: page('', '', 'border:4px solid;padding:6px'),
  big: page('left:150px;top:100px;width:300px;height:200px'),
  wide: page('left:150px;width:300px'),
  tall: page('top:100px;height:200px'),
  rtl: page('direction:rtl'),
  vrl: page('writing-mode:vertical-rl'),
  vlr: page('writing-mode:vertical-lr'),
  vrlrtl: page('writing-mode:vertical-rl;direction:rtl'),
  rtlbox: page('direction:ltr', '', 'direction:rtl'),
  vrlbox: page('writing-mode:horizontal-tb', '', 'writing-mode:vertical-rl'),
  nested: `<div id=o class=s style='width:300px;height:160px'><div style='width:900px;height:700px;position:relative'><div id=s class=s style='position:absolute;left:350px;top:260px'><div class=c><div id=t></div></div></div></div></div>`,
  viewport: `<div style='width:1500px;height:1200px;position:relative'><div id=t style='left:700px;top:600px'></div></div>`,
  boxed: `<div style='width:1500px;height:1200px;position:relative'><div id=s class=s style='position:absolute;left:700px;top:600px'><div class=c><div id=t></div></div></div></div>`,
  escaped: `<div id=o class=s style='width:300px;height:160px;position:relative'><div style='width:900px;height:700px'><div id=s class=s><div style='width:600px;height:500px'><div id=t></div></div></div></div></div>`,
  fixed: page('position:fixed'),
  clipped: `<div id=s class=s><div class=c><div style='overflow:clip;width:300px;height:210px;position:absolute'><div id=t></div></div></div></div>`,
  scaled: `<div id=s class=s><div class=c><div style='transform:scale(2);transform-origin:0 0;width:300px;height:250px;position:relative'><div id=t style='left:125px;top:100px;width:20px;height:10px'></div></div></div></div>`,
  self: `<div id=o class=s><div class=c><div id=t style='overflow:hidden'><div style='width:100px;height:100px'></div></div></div></div>`,
  hidden: page('display:none'),
  odd: page('width:41px;height:21px'),
  part: page('left:250.25px;top:200.75px'),
};
const STARTS = [[0, 0], [80, 90], [270, 210], [380, 370]];
const EDGES = ['start', 'center', 'end', 'nearest'];
const args = name => ['', 'true', 'false', ...['small', 'framed', 'big', 'vrl', 'nested'].includes(name) ? EDGES.flatMap(b => EDGES.map(i => `${b},${i}`))
  : ['start,start', 'center,center', 'end,end', 'nearest,nearest', 'start,end', 'nearest,center']];

const RIG = `
  globalThis.go = (x, y, how) => {
    const boxes = [...document.querySelectorAll('#o,#s'), document.scrollingElement];
    const flip = e => getComputedStyle(e).direction === 'rtl' || getComputedStyle(e).writingMode === 'vertical-rl' ? -1 : 1;
    for (const e of boxes) { e.scrollLeft = x * flip(e); e.scrollTop = y; }
    const t = document.getElementById('t');
    if (how === '') t.scrollIntoView();
    else if (how === 'true' || how === 'false') t.scrollIntoView(how === 'true');
    else { const [block, inline] = how.split(','); t.scrollIntoView({ block, inline }); }
    return boxes.map(e => (e.id || 'view') + ' ' + e.scrollLeft + ',' + e.scrollTop).join(' ');
  };
`;

await chromePages(chrome, 1, async tab => {
  await tab.send('Page.enable');
  await tab.send('Emulation.setDeviceMetricsOverride', { width: 400, height: 300, deviceScaleFactor: 1, mobile: false });
  const rows = [];
  for (const [name, html] of Object.entries(PAGES)) {
    await tab.js(`document.open(); document.write(${JSON.stringify(HEAD + html)}); document.close(); (() => { ${RIG} })()`);
    rows.push(`page ${name} ${HEAD + html}`);
    for (const [x, y] of STARTS) for (const how of args(name)) rows.push(`${name} ${x},${y} (${how}) => ${await tab.js(`go(${x}, ${y}, ${JSON.stringify(how)})`)}`);
  }
  const version = (await tab.js('navigator.userAgent')).match(/Chrome\/(\d+)/)[1];
  writeFileSync(table, `# Element.scrollIntoView(引数) の後のスクロールの位置の、Chrome ${version} の結果（BX-376。400×300 の窓）。生成物（node scripts/chrome-recordings/scroll-into-view.mjs）。\n`
    + '# 行: 形 始めの位置 (block,inline か true・false か引数なし) => 箱ごとの scrollLeft,scrollTop（view は文書）。page の行は形の HTML\n' + rows.join('\n') + '\n');
  console.log(rows.length + ' 行');
});
