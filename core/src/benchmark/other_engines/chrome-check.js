// Chrome 側の表示の照合の 1 回の走り（計画書 BX-353。run-matrix.sh の pair 段が時間の試行の前に呼ぶ）。本エンジン側（CoreCheck）と同じ形の記録を
// 1 行で出す。時間は測らない。
//   node chrome-check.js <export-dir> <場面> [<png の先>]   → "CHECK {...}"
//
// 入力の列を窓の始めから check.frames 回当て、check.at のフレームの後に、check.rects の要素の矩形と画面写しの升の色を記録する。
// - 時刻: 全てのアニメーション（CSS のアニメーションと遷移）を止め、currentTime をフレームの番号から決める（本エンジンのビューの時計と同じ）。
//   読み込みの前からあるものは 16 × (k + 1) ms、入力 k0 の後に現れたものは 16 × (k − k0) ms。
// - ポインタとホイールは CDP の入力が届いて反映されるまで待ってから次へ進む（時間の試行と違い、まとめられない）。
// - 開く場面は読み込みの後の 1 フレーム（アニメーションは 0 ms）。
'use strict';
const fs = require('fs'), path = require('path');
const C = require('./chrome-cdp.js');

const [, , dir, scenarioId, pngDir] = process.argv;
if (!dir || !scenarioId) { console.error('usage: node chrome-check.js <export-dir> <scenario> [<png-dir>]'); process.exit(2); }
const { catalog, S, docBytes, docHash } = C.loadScenario(dir, scenarioId);
const K = S.check;

function driverSource() {
  return `(() => {
  if (window.top !== window) return;
  ${C.pageCommon(catalog, S)}
  window.__bench = { ready: false };
  addEventListener('load', () => setTimeout(() => { window.__bench.ready = true; }, 300));
  const frames = n => new Promise(r => { const t = () => (--n <= 0 ? r() : requestAnimationFrame(t)); requestAnimationFrame(t); });
  let ackId = 0;
  const acks = new Map();
  window.__ack = id => { const f = acks.get(id); acks.delete(id); f && f(); };
  const sendAwait = p => new Promise(r => { const id = ++ackId; acks.set(id, r); window.benchInput(JSON.stringify({ ...p, id })); });
  let shotDone = null;
  window.__shotDone = () => { const f = shotDone; shotDone = null; f && f(); };
  const shot = k => new Promise(r => { shotDone = r; window.benchShot(String(k)); });
  window.__benchCheck = async () => {
    const d = makeDriver(sendAwait);
    const born = new Map();
    const sync = k => { // 全てのアニメーションを止めて、フレームの番号の時刻にする
      for (const a of d.doc.getAnimations()) {
        if (!born.has(a)) born.set(a, k);
        a.pause();
        a.currentTime = 16 * (k - born.get(a));
      }
    };
    if (S.input === 'OPEN') {
      sync(0);
      await frames(2);
      const point = { k: 0, rects: S.check.rects.map(r => rect(pick(d.doc, r))), cells: [] };
      await shot(0);
      return { ...d.viewState(), inputs: 0, reflected: -1, points: [point] };
    }
    for (const a of d.doc.getAnimations()) born.set(a, -1); // 読み込みのフレームが時刻 0
    sync(-1);
    if (d.pointer) { await d.pointer; await frames(2); } // ホイールの前のポインタ（本エンジンは読み込みのフレームの前に置く）
    let inputs = 0, reflected = 0, last = d.observe();
    const points = [];
    for (let k = 0; k < S.check.frames; k++) {
      if (d.apply(k)) inputs++;
      if (d.sent) { // ポインタ・ホイールは反映されるまで待つ
        await d.sent;
        const before = last;
        for (let n = 0; n < 20 && d.observe() === before; n++) await frames(1);
      }
      sync(k);
      await frames(1);
      const now = d.observe();
      if (now !== last) reflected++;
      last = now;
      if (S.check.at.includes(k)) {
        await frames(1);
        sync(k);
        points.push({ k, rects: S.check.rects.map(r => rect(pick(d.doc, r))), cells: [] });
        await shot(k);
      }
    }
    return { ...d.viewState(), inputs, reflected: S.input === 'IDLE' ? -1 : reflected, points };
  };
})();`;
}

C.serve(S, docBytes, async (srv, port) => {
  const c = await C.launch(S, srv, 240000);
  try {
    const shots = new Map();
    c.on('Runtime.bindingCalled', async o => {
      if (o.name === 'benchInput') {
        const p = JSON.parse(o.payload);
        await (p.type === 'move'
          ? c.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: p.x, y: p.y })
          : c.send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: p.x, y: p.y, deltaX: 0, deltaY: p.dy }));
        await c.send('Runtime.evaluate', { expression: `window.__ack(${p.id})` });
      } else if (o.name === 'benchShot') {
        const k = +o.payload;
        const png = Buffer.from((await c.send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false })).data, 'base64');
        shots.set(k, png);
        await c.send('Runtime.evaluate', { expression: 'window.__shotDone()' });
      }
    });
    await c.send('Runtime.addBinding', { name: 'benchInput' });
    await c.send('Runtime.addBinding', { name: 'benchShot' });
    await c.send('Page.addScriptToEvaluateOnNewDocument', { source: driverSource() });
    await C.navigate(c, `http://127.0.0.1:${port}/`, 'window.__bench && window.__bench.ready');
    const r = await c.ev('window.__benchCheck()');
    if (!r) throw new Error('照合の走りが値を返さない');
    const rec = { schema: catalog.schema, side: 'chrome', scenario: S.id, env: C.env(c), docHash, width: r.width, height: r.height, dpr: r.dpr,
      inputs: r.inputs, reflected: r.reflected, rects: K.rects, cellPx: K.cellPx, cols: 0, rows: 0, points: [] };
    for (const p of r.points) {
      const png = shots.get(p.k);
      if (!png) throw new Error('画面写しが無い: k=' + p.k);
      const g = C.cellsOf(C.decodePng(png), S.dpr, S.width, S.height, K.cellPx);
      rec.cols = g.cols; rec.rows = g.rows;
      rec.points.push({ k: p.k, rects: p.rects, cells: g.cells });
      if (pngDir) { fs.mkdirSync(pngDir, { recursive: true }); fs.writeFileSync(path.join(pngDir, S.docFile.replace(/\.html$/, '') + '-k' + p.k + '-chrome.png'), png); }
    }
    console.log('CHECK ' + JSON.stringify(rec));
    c.close(0);
  } catch (e) {
    console.error(e && e.stack || e);
    c.close(1);
  }
});
