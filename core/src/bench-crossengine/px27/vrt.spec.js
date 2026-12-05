// Playwright の利用者が書く見た目の回帰テストの 3 つの型（MODE）を、page.html の版（V）に対して流す。
//   static: 既定。toHaveScreenshot（animations: 'disabled'。有限の遷移は終わりまで進め、無限は止める）で節目ごとに撮る
//   motion: 動きを確かめたい書き方。animation を止めずに、hover の 150 ms 後と通知のフェードの途中を page.screenshot で撮る
//   clock:  motion に page.clock（JS の時計: setTimeout・rAF・Date を止めて進める）を足した書き方
//   seek:   clock に Web Animations API（document.getAnimations() を pause して currentTime を置く）を足した書き方。
//           WPT の補間テストと同じ手で、CSS の遷移・キーフレームを決まった時刻に止める（時刻はアニメーションごとの開始から）
// 基準は V=base を --update-snapshots で撮る。撮る名前は版に依らない（どの版も base の基準と比べる）。
const { test, expect } = require('@playwright/test');
const path = require('path');
const fs = require('fs');
const { pathToFileURL } = require('url');

const MODE = process.env.MODE || 'static';
const V = process.env.V || 'base';
const PUPIL = process.env.PAGE === 'pupil'; // 瞳孔の頁（pupil.html。2026-12-04）
const URL = PUPIL ? pathToFileURL(path.join(__dirname, 'pupil.html')).href + '?v=' + encodeURIComponent(V)
                  : pathToFileURL(path.join(__dirname, 'page.html')).href + '?common&v=' + V;

// 瞳孔の頁: 目に乗る（瞳孔が開く遷移 400 ms）→ 光を押す（200 ms 後に瞳孔が縮んで戻るキーフレーム 1000 ms）→ ログの箱でホイール
async function pupil(page) {
  const opts = { stylePath: path.join(__dirname, 'hide-pupil.css') };
  if (MODE === 'clock' || MODE === 'seek') await page.clock.install({ time: 0 });
  await page.goto(URL);
  if (MODE === 'static') {
    await expect(page).toHaveScreenshot('load.png', opts);
    await page.mouse.move(200, 130);
    await expect(page).toHaveScreenshot('hover.png', opts);
    await page.mouse.click(120, 270);
    await expect(page.locator('#pupil')).toHaveClass(/react/);
    await expect(page).toHaveScreenshot('light.png', opts);
    await page.mouse.move(570, 140);
    await page.mouse.wheel(0, 200);
    await expect(page).toHaveScreenshot('scrolled.png', opts);
    return;
  }
  const HIDE = fs.readFileSync(opts.stylePath, 'utf8');
  const shot = async (name) => expect(await page.screenshot({ animations: 'allow', style: HIDE })).toMatchSnapshot(MODE + '-' + name);
  if (MODE === 'seek') {
    const seek = (ms) => page.evaluate((ms) => { for (const a of document.getAnimations()) { a.pause(); a.currentTime = ms; } }, ms);
    await page.mouse.move(200, 130);
    await seek(150);              // 瞳孔が開く遷移を開始から 150 ms に置く
    await shot('hover-mid.png');
    await page.evaluate(() => { for (const a of document.getAnimations()) if (a.effect.getComputedTiming().iterations !== Infinity) a.finish(); });
    await page.mouse.click(120, 270);
    await page.clock.runFor(200); // 反射の遅れのタイマー
    await expect(page.locator('#pupil')).toHaveClass(/react/);
    await seek(100);              // 瞳孔の反射を開始から 100 ms に置く（縮む途中）
    await shot('light-mid.png');
    return;
  }
  const wait = async (ms) => (MODE === 'clock' ? page.clock.runFor(ms) : page.waitForTimeout(ms));
  await page.mouse.move(200, 130);
  await wait(150);
  await shot('hover-mid.png');
  await wait(350);
  await page.mouse.click(120, 270);
  await wait(300); // 反射は 200 ms 後に始まる: その 100 ms 後（縮む途中）
  await shot('light-mid.png');
}

test(`vrt-${MODE}`, async ({ page }) => {
  if (PUPIL) return pupil(page);
  // rAF で動き続ける棒は、撮るときだけ CSS で隠す（mask は覆いが棒と一緒に動き、toHaveScreenshot が止まった画面を得られない）
  const opts = { stylePath: path.join(__dirname, 'hide-moving.css') };
  if (MODE === 'clock' || MODE === 'seek') await page.clock.install({ time: 0 });
  await page.goto(URL);
  if (MODE === 'static') {
    await expect(page).toHaveScreenshot('load.png', opts);
    await page.mouse.move(140, 100);
    await expect(page).toHaveScreenshot('hover.png', opts);
    await page.mouse.click(100, 240);
    await expect(page.locator('#toast')).toHaveClass(/show/);
    await expect(page).toHaveScreenshot('toast.png', opts);
    await page.mouse.move(190, 400);
    await page.mouse.wheel(0, 200);
    await expect(page).toHaveScreenshot('scrolled.png', opts);
    return;
  }
  // motion / clock: 動きの途中を撮る（toHaveScreenshot は画面が止まるまで待つので、途中は page.screenshot で撮る）
  // page.screenshot は stylePath を受けない（toHaveScreenshot だけ）。隠す CSS は style で渡す（2026-12-04 に直した。前は隠れていなかった）
  const HIDE = fs.readFileSync(path.join(__dirname, process.env.HIDE || 'hide-moving-all.css'), 'utf8');
  const shot = async (name) => expect(await page.screenshot({ animations: 'allow', style: HIDE })).toMatchSnapshot(MODE + '-' + name);
  if (MODE === 'seek') {
    // seek: clock に、Web Animations API で止めて時刻を置く手（WPT の補間テストと同じ手）を足した書き方。
    // 各アニメーションは「自分の開始からの時刻」で置く。タイマーは page.clock で進める
    const seek = (ms) => page.evaluate((ms) => { for (const a of document.getAnimations()) { a.pause(); a.currentTime = ms; } }, ms);
    await page.mouse.move(140, 100);
    await seek(150);              // hover の遷移を開始から 150 ms に置く
    await shot('hover-mid.png');
    await page.evaluate(() => { for (const a of document.getAnimations()) if (a.effect.getComputedTiming().iterations !== Infinity) a.finish(); });
    await page.mouse.click(100, 240);
    await page.clock.runFor(250); // 通知を出すタイマー
    await expect(page.locator('#toast')).toHaveClass(/show/);
    await seek(100);              // 通知のフェードを開始から 100 ms に置く
    await shot('toast-mid.png');
    return;
  }
  const wait = async (ms) => (MODE === 'clock' ? page.clock.runFor(ms) : page.waitForTimeout(ms));
  await page.mouse.move(140, 100);
  await wait(150);
  await shot('hover-mid.png');
  await wait(450);
  await page.mouse.click(100, 240);
  await wait(350); // 通知は 250 ms 後に出て、200 ms かけて現れる: その途中
  await shot('toast-mid.png');
});
