// Playwright の利用者が書く見た目の回帰テストの 3 つの型（MODE）を、page.html の版（V）に対して流す。
//   static: 既定。toHaveScreenshot（animations: 'disabled'。有限の遷移は終わりまで進め、無限は止める）で節目ごとに撮る
//   motion: 動きを確かめたい書き方。animation を止めずに、hover の 150 ms 後と通知のフェードの途中を page.screenshot で撮る
//   clock:  motion に page.clock（JS の時計: setTimeout・rAF・Date を止めて進める）を足した、Playwright でいちばん決定的な書き方
// 基準は V=base を --update-snapshots で撮る。撮る名前は版に依らない（どの版も base の基準と比べる）。
const { test, expect } = require('@playwright/test');
const path = require('path');
const { pathToFileURL } = require('url');

const MODE = process.env.MODE || 'static';
const V = process.env.V || 'base';
const URL = pathToFileURL(path.join(__dirname, 'page.html')).href + '?common&v=' + V;

test(`vrt-${MODE}`, async ({ page }) => {
  // rAF で動き続ける棒は、撮るときだけ CSS で隠す（mask は覆いが棒と一緒に動き、toHaveScreenshot が止まった画面を得られない）
  const opts = { stylePath: path.join(__dirname, 'hide-moving.css') };
  if (MODE === 'clock') await page.clock.install({ time: 0 });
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
  const shot = async (name) => expect(await page.screenshot({ animations: 'allow', stylePath: path.join(__dirname, 'hide-moving-all.css') })).toMatchSnapshot(MODE + '-' + name);
  const wait = async (ms) => (MODE === 'clock' ? page.clock.runFor(ms) : page.waitForTimeout(ms));
  await page.mouse.move(140, 100);
  await wait(150);
  await shot('hover-mid.png');
  await wait(450);
  await page.mouse.click(100, 240);
  await wait(350); // 通知は 250 ms 後に出て、200 ms かけて現れる: その途中
  await shot('toast-mid.png');
});
