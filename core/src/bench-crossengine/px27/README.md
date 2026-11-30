# 動きを含む見た目の回帰テスト: Chrome / Playwright と `:core` の比較

同じ頁（hover の遷移・回り続けるキーフレーム・クリックから 250 ms 後にタイマーで出す通知の不透明度の遷移・ホイールのスクロール・
rAF で動く棒）と同じ入力の列で、①時刻を決めて流し直したときに毎回同じ結果になるか、②見た目の回帰テストが 4 種類の変更をどう扱うかを測る。
`:core` 側は `EnderEngine.Builder#manualTime()` と `api.testing.UiDiff`（計画書 P8f-6a・P8f-8a）。

| ファイル | 内容 |
| :--- | :--- |
| `page.html` | Chrome 側の頁。`?common` はプログラムからのスムーズスクロールを除く版（`:core` の減速の曲線は Chrome と違うので、Chrome と並べて決定性を比べるときはこの版。`:core` 側の全部入りは `ReplayScenario#runFull`）。`?font` は環境変数 `PX_FONT` の書体を Web フォントにして全部の文字に使う。`?v=` で版を選ぶ: `base`・`layout`（カードを 4px 下げる）・`motion`（遷移だけ 800 ms linear）・`text`（ボタンの文字）・`refactor`（見た目を変えずに CSS を書き換える）。`:core` 側の同じ版は `testFixtures` の `ReplayScenario#variant` |
| `replay.js` + `summarize.js` | ① Chrome を CDP で駆動し（版 `commonfont` は `?common&font`。`PNG_DIR` を渡すと 1 回目の各標本の画面を PNG に書く）、入力の列を 16 ms 刻みの時刻で流して 50 ms ごとに算出スタイルと画素のハッシュを採る。方式は `realtime`・`fakeclock`（Playwright の `page.clock` 相当）・`virtual`（`Emulation.setVirtualTimePolicy`）・`beginframe`（`chrome-headless-shell --deterministic-mode` と BeginFrame 制御） |
| `vrt.spec.js` + `run-vrt.js` | ② Playwright の `toHaveScreenshot` / `toMatchSnapshot` の 3 つの書き方（`static`・`motion`・`clock`）で、base を基準に撮り、base を R 回（誤検出）・4 つの版を D 回（検出）流す |
| `vrt-result.txt`・`uidiff-result.txt` | ② の結果（2026-12-01） |
| `:core` の対 | ① `ReplayDeterminismMain`、② `VrtCompareMain`（どちらも `core/src/jmh`。`./gradlew :core:profile -Pprofile.main=… -Pprofile.args=…`） |

## 手順

```bash
cd core/src/bench-crossengine/px27
# ①: chrome-headless-shell を Chrome for Testing から取る（chs/ は追跡しない）
npx @puppeteer/browsers install chrome-headless-shell@stable --path "$(pwd)/chs"
node replay.js beginframe common 10 "$(pwd)/chs/chrome-headless-shell/<ver>/chrome-headless-shell-win64/chrome-headless-shell.exe" --deterministic-mode
# ②: ブラウザはインストール済みの Chrome（channel: 'chrome'）を使う
PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1 npm install
node run-vrt.js 20 5 6          # R=20・D=5・6 並列
```

## 結果（2026-12-01・Windows 11・24 コア・Chrome 158・Playwright 1.55.0・JDK 21。③ は WSL2 の Ubuntu も）

### ① 決まった時刻で流し直したときの一致（51 標本の算出スタイルと画素）

| 方式 | 結果 |
| :--- | :--- |
| Chrome 実時間 | 毎回違う |
| Chrome + 偽の JS 時計（`page.clock` 相当） | JS（`Date`・rAF）は一致、CSS の遷移・キーフレームは毎回違う |
| Chrome 仮想時間（`--headless=new`） | `Date` は一致、CSS・rAF・スクロールは違う |
| Chrome `--deterministic-mode` + BeginFrame | 負荷なしは一致。6 本並列で 60 回中 1 回（タイマーから始まる遷移）、12 本並列で 50 回中 6 回（キーフレームの位相・`Date`）ずれ、12 本中 2 本は応答が 60 秒返らず止まった |
| `:core` `manualTime()` | 244 回すべて 1 通り（1 JVM で 24 並列＋空回り 24 本、6 JVM の並列＋空回りを含む）。プログラムからのスムーズスクロール（`scroll-behavior: smooth`）を含む全部入りの版（`ReplayDeterminismMain full`）も 110 回すべて 1 通り（6 並列 37 回・24 並列＋空回り 24 本で 73 回） |

落とし穴（BeginFrame）: `frameTimeTicks` は `virtualTimeTicksBase` + 経過にしないと CSS のアニメーションが止まる。`Input.dispatchMouseEvent` はフレームを待つので、待たずにフレームを出す。

### ② 見た目の回帰テストが 4 種類の変更をどう扱うか

| 書き方 | base（誤検出） | layout | motion（遷移の長さ） | text | refactor（画素は同じ） |
| :--- | :---: | :---: | :---: | :---: | :---: |
| Playwright `static`（既定。`toHaveScreenshot` は animation を止めて撮る） | 0 / 20 | 検出 5 / 5 | **取り逃し 0 / 5** | 検出 5 / 5 | 通過 |
| Playwright `motion`（animation を止めずに途中を撮る） | **20 / 20** | 常に失敗 | 常に失敗 | 常に失敗 | 常に失敗 |
| Playwright `clock`（`motion` + `page.clock`） | **20 / 20** | 常に失敗 | 常に失敗 | 常に失敗 | 常に失敗 |
| `:core` `UiDiff`（51 標本・4 層） | 0 / 20 | 検出（スタイル `top`・位置・画素、0 ms から） | **検出**（スタイル `transition-duration` は 0 ms、位置〔変形を含む境界の矩形〕と画素は hover の後の 250 ms から） | 検出（`#btn の文字: "Save" → "Store"`） | 画素は同じ・スタイルの差だけ（`assertPixelsUnchanged` が通る） |

1 回の所要時間（中央値）: Playwright 0.6〜1.3 秒（版 1 つ・撮影 2〜4 回）、`UiDiff` 0.5〜0.7 秒（版 2 つ・51 標本。温まった JVM・6 並列）。条件が揃っていないので、速さの比較には使わない。

Playwright の基準の画像は OS ごとに別の名前（`*-win32.png`）になる。

### ③ OS をまたいだ一致（Windows 11 と WSL2 の Ubuntu・同じ 24 コアの機械・JDK 21・`systemFonts(false)`）

| 層 | 結果 |
| :--- | :--- |
| 決定性（OS の中） | Linux でも 1 通り（`ReplayDeterminismMain` base 37 回・fork 19 回）。軌跡の鍵は Windows `416673740a0b5e10`・Linux `cd33f7f6b6ea3e66` で違う |
| `UiDiff` の報告（DOM と文字・スタイル・位置） | 4 つの版の報告が両 OS で同じ。違うのは text の版の画素の数（245 / 269）だけ |
| 画素 | 全 51 標本で違うが、違うのは文字の領域だけ（`Save` と `row N`。1,419 画素、同じ字形で Linux が約 1 px 右・アンチエイリアスが違う）。図形・色・transform（400 ms の回転したカードを含む）・遷移・スクロールの画素は一致 |

| 同じ書体ファイルを面に渡したとき（`Builder.font("TestFont", file)` と `*{font-family:TestFont}`） | **全 51 標本の画素が両 OS で一致** |
| JDK の版（Windows・JDK 21 と JDK 25） | 同じ軌跡の鍵（base・fork とも 19 回ずつ） |
| `:core` に DejaVu Sans を渡したとき（`systemFonts(false)` ＋ `Builder.font`） | **全 51 標本の画素が両 OS で一致** |
| Chrome 158 `--deterministic-mode` に同じ DejaVu Sans を Web フォントで渡したとき（`replay.js beginframe commonfont`。Linux は `chrome-headless-shell` linux64・`libnss3` と `libnspr4` は `apt-get download` を展開して `LD_LIBRARY_PATH`） | **全 51 標本が両 OS で違う**（毎標本 1,530 画素、文字の領域だけ。どちらもサブピクセルのアンチエイリアスで、Windows〔DirectWrite〕の字は硬く、Linux〔FreeType〕は柔らかい）。Linux では 3 回中 1 回、回転・rAF・`Date` が全標本でずれた（負荷なし） |

→ 層の値は OS に依らない。文字の画素の差の原因は、`systemFonts(false)` の面でも、描画（`TextRaster#faceFor`）が面の書体に輪郭のある書体が無いと
`SystemFonts.system()`（OS の書体。Windows は Arial、Linux はその代替）へ切り替えて字を描くこと（字の送り幅は内蔵の代用の書体の幅の表で決まる）。
同じ書体を面に渡せば、画素まで OS をまたいで一致する。
