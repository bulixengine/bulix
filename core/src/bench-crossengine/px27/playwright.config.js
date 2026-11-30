// Playwright の見た目の回帰テストの実証（README の「Playwright」）。ブラウザはインストール済みの Chrome（channel: 'chrome'）を使う。
const { defineConfig } = require('@playwright/test');

module.exports = defineConfig({
  testDir: '.',
  testMatch: 'vrt.spec.js',
  retries: 0,
  reporter: [['json', { outputFile: process.env.PW_JSON || 'pw-result.json' }]],
  use: {
    channel: 'chrome',
    headless: true,
    viewport: { width: 800, height: 600 },
    deviceScaleFactor: 1,
  },
  expect: { toHaveScreenshot: { maxDiffPixels: 0 }, toMatchSnapshot: { maxDiffPixels: 0 } },
});
