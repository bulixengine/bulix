# 動きを含む見た目の回帰テスト: Chrome / Playwright と `:core` の比較

同じ頁（hover の遷移・回り続けるキーフレーム・クリックから 250 ms 後にタイマーで出す通知の不透明度の遷移・ホイールのスクロール・
rAF で動く棒）と同じ入力の列で、①時刻を決めて流し直したときに毎回同じ結果になるか、②見た目の回帰テストが 4 種類の変更をどう扱うかを測る。
`:core` 側は `BulixEngine.Builder#manualTime()` と `api.testing.UiDiff`（計画書 BX-384A・BX-384B）。

| ファイル | 内容 |
| :--- | :--- |
| `page.html` | Chrome 側の頁。`?common` はプログラムからのスムーズスクロールを除く版（`:core` の減速の曲線は Chrome と違うので、Chrome と並べて決定性を比べるときはこの版。`:core` 側の全部入りは `ReplayScenario#runFull`）。`?font` は環境変数 `PX_FONT` の書体を Web フォントにして全部の文字に使う。`?v=` で版を選ぶ: `base`・`layout`（カードを 4px 下げる）・`motion`（遷移だけ 800 ms linear）・`text`（ボタンの文字）・`refactor`（見た目を変えずに CSS を書き換える）。`:core` 側の同じ版は `testFixtures` の `ReplayScenario#variant` |
| `replay.js` + `summarize.js` | ① Chrome を CDP で駆動し（版 `commonfont` は `?common&font`。`PNG_DIR` を渡すと 1 回目の各標本の画面を PNG に書く）、入力の列を 16 ms 刻みの時刻で流して 50 ms ごとに算出スタイルと画素のハッシュを採る。方式は `realtime`・`fakeclock`（Playwright の `page.clock` 相当）・`virtual`（`Emulation.setVirtualTimePolicy`）・`beginframe`（`chrome-headless-shell --deterministic-mode` と BeginFrame 制御） |
| `vrt.spec.js` + `run-vrt.js` | ② Playwright の `toHaveScreenshot` / `toMatchSnapshot` の 3 つの書き方（`static`・`motion`・`clock`）で、base を基準に撮り、base を R 回（誤検出）・4 つの版を D 回（検出）流す |
| `vrt-result.txt`・`uidiff-result.txt` | ② の結果（2026-12-01） |
| `:core` の対 | ① `ReplayDeterminismMain`、② `VrtCompareMain`（どちらも `core/src/benchmark/java` の `paper_experiments`。`./gradlew :core:profile -Pprofile.main=… -Pprofile.args=…`） |

## 手順

```bash
cd core/src/benchmark/paper_experiments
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

## 追試（2026-12-04・同じ機械・Chrome 158.0.8127.89・Playwright 1.55.0）: Web Animations API で止めて時刻を置く書き方（seek）

WPT の補間テストと同じ手（`document.getAnimations()` を `pause()` して `currentTime` を置く）を、② に型 `seek`（`clock` ＋ seek）、① に方式 `seek`
（`fakeclock` ＋ 偽の時計の各フレームで全アニメーションを止め、最初に見えた偽の時刻からの経過に置く）として足した。

**② の不具合と直し**: `motion`・`clock` の型は `page.screenshot({ stylePath })` で回るキーフレームと rAF の棒を隠すつもりだったが、
`stylePath` は `toHaveScreenshot` にしか効かず、隠れていなかった（2026-12-01 の 20 / 20 はこの 2 つの揺れを含む）。`style` で渡すよう直して測り直した。

### ② 見た目の回帰テスト（R=20・D=5・6 並列。seek は 24 並列も）

| 書き方 | base（誤検出） | layout | motion | text | refactor |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `motion`（直した後。2 回） | 9 / 20・18 / 20 | 常に失敗 | 常に失敗 | 常に失敗 | 4 / 5 失敗 |
| `clock`（直した後。2 回） | 19 / 20・20 / 20 | 常に失敗 | 常に失敗 | 常に失敗 | 3〜5 / 5 失敗 |
| `seek`（6 並列） | **0 / 20** | 検出 5 / 5 | **検出 5 / 5** | 検出 5 / 5 | 通過 |
| `seek`（24 並列・48 回 × 5 回） | 5・0・1・2・15 / 48 | — | — | — | — |

seek の 24 並列の誤検出は 2 種: hover の途中の画面でカードが置いた時刻より進んでいる（止めた時刻がコンポジタに届く前に撮られたとみる）、
通知の途中の画面でカードの色の遷移が別の時点（ポインタが離れたことの反映が seek より後になり、新しい遷移が実時間で走ったとみる）。

### ① 決まった時刻で流し直したときの一致（`replay.js seek common`・51 標本・通常の Chrome `--headless=new`）

| 条件 | 結果 |
| :--- | :--- |
| 負荷なし 3 回 | 全項目・画素とも 1 通り |
| 6 本並列 × 10 回 | 違いはホイールの直後の 1 標本（1650 ms）の `scrollTop`（0 / 200 に割れる。ホイールのスクロールはコンポジタで非同期）と、読み込み直後の 0 ms の画面（60 回中 5 回）だけ |
| 12 本並列 × 5 回 | 1650 ms の `scrollTop` が 0:15・200:44・400:1 に割れる（400 の 1 回はその後も全標本 400）。2 回は偽の時計の状態が崩れ（`Date` が進まず rAF が先行）全標本でずれた（ハーネス側の偽の時計の頑健さの問題で、Chrome の性質と分けられていない） |

→ seek は CSS の遷移・キーフレームを負荷なしで決定的にし、動きの変更を画素で検出する（誤検出 0 / 20）。ただし、時刻はアニメーションごとの
開始から置き、タイマーは別の時計（`page.clock`）で進める。ホイールのスクロールと、入力からアニメーションの生成までの非同期は止められず、
負荷の下では誤検出が出る。報告は画素の差だけ。OS をまたいだ文字の画素（③）は変わらない。

## 瞳孔の頁（2026-12-04〜。PX/27 の中心の例と評価の頁を替えた）

`pupil.html`（:core の対は `PupilScenario`、実測は `PupilExperimentMain`）。光のボタンを押すと、反射の遅れ（タイマー 200 ms）の
後に瞳孔が素早く縮んでゆっくり戻る（`@keyframes reflex` 1000 ms `ease-out`。縮む区間 15% = 150 ms。始めと終わりは同じ）。目に乗ると瞳孔が開く
（transition 400 ms）。押すと目がボタンへ向く（rAF で毎フレーム 20% ずつ近づける）。瞼は 2 s ごとに瞬く（無限の keyframes）。ログの箱はホイールで
スクロールする。版は `base`・`layout`・`motion`（縮む区間 150 → 400 ms）・`text`・`refactor`・`latency+N`・`constrict+N`。
台本は、評価が「200 ms 目に乗る → 700 ms 光を押す → 2000 ms ホイール」（0〜2500 ms）、中心の例が「200 ms に光を押すだけ」（0〜1500 ms）。
`replay.js` は `PAGE=pupil`（`SCRIPT=central`）、`run-vrt.js` は `PAGE=pupil` で瞳孔の頁を流す。刻みごとの検知は `resolve.js`。

頁を作るときに見つけた :core の欠け（頁はこれを避けて書いた）:
- keyframe ごとの `animation-timing-function` を無視し、アニメーション全体の緩急で補間する（CSS Animations 1 の機能の欠け）。頁は全体に `ease-out` を 1 つ。
- `getComputedStyle` は動いている値を返さない（keyframes・transition の途中でも `transform` は算出値のまま。Chrome は返す）。`getBoundingClientRect` は返す。
- `animation` の省略形から展開した `animation-name` などが `getComputedStyle` に出ない（`transition` の省略形は出る）。
- 曲線の形は Chrome の seek と全標本で一致（中心の例・50 ms おき）。`--deterministic-mode` はタイマーが発火したフレームの次のフレームで始めるので 16 ms 遅れる。

### ② 見た目の回帰テスト（瞳孔の頁・評価の台本・R=20・D=5・6 並列）

| 書き方 | base（誤検出） | layout | motion（縮む区間） | text | refactor |
| :--- | :---: | :---: | :---: | :---: | :---: |
| Playwright `static` | 0 / 20 | 検出 | **取り逃し 0 / 5** | 検出 | 通過 |
| Playwright `motion` | 2 / 20 | 常に失敗 | 失敗 5 / 5 | 常に失敗 | 1 / 5 失敗 |
| Playwright `clock` | 17 / 20 | 常に失敗 | 常に失敗 | 常に失敗 | 常に失敗 |
| Playwright `seek` | 0 / 20 | 検出 | **検出 5 / 5** | 検出 | 通過 |
| Playwright `seek`（24 並列・48 回 × 3 回。2026-12-04） | 28・35・31 / 48（どれも光の途中 `light-mid` の画面。14〜58 px） | 検出 1 / 1 | 検出 1 / 1 | 検出 1 / 1 | 通過 1 / 1 |
| `:core` `UiDiff`（51 標本・4 層） | 0 / 20 | 検出（スタイル `#eye top`・位置・画素、0 ms から） | 検出（**スタイルは違いなし**。位置〔`#pupil` の矩形〕と画素が 950 ms から 19 標本。直前の入力 700 ms click） | 検出（`#light の文字`） | スタイルだけ |

`motion` の誤検出が少ないのは、動く物（瞳孔 60 px）が小さく、撮る時刻の数 ms のずれがアンチエイリアスの差（Playwright は数えない）に収まることが多いため。
`UiDiff` のスタイルの層に差が出ないのは、変更が `@keyframes` の中にあり、要素の算出値に現れないため（原因の宣言を名指しできない）。
2026-12-04 に規則の層（`RULES`。BX-384E）を足してからは、motion の版は `RULES@0ms×51 GEOMETRY@950ms×19 PIXELS@950ms×19` と出て、規則の層が `@keyframes reflex { 15% { transform: scale(.5) } → 40% { transform: scale(.5) } }` を名指しする（layout・refactor も規則の層に差が出る。text は出ない。base どうしは 20 回とも差なし）。

### ③ 刻みごとの検知（中心の例の台本・0〜1500 ms。:core。24 並列＋空回り 24 本）

| 刻み | 標本 | 軌跡（同じ版を流し直す） | 反射の遅れ +1・+2・+4・+8 ms | +16 ms | 縮む区間 +1〜+16 ms |
| :--- | ---: | :--- | :--- | :--- | :--- |
| 50 ms | 31 | 240 回で 1 通り（評価の台本・51 標本） | 検出（最初は 450 ms） | 検出（450 ms） | 検出（450 ms） |
| 16 ms | 94 | 96 回で 1 通り | **差なし**（フレームが 16 ms おきで、タイマーが同じフレームで発火する。画面の動きも同じ） | 検出（432 ms） | 検出（432 ms） |
| 4 ms | 376 | 96 回で 1 通り | 検出（404 ms） | 検出（404 ms） | 検出（404 ms） |
| 1 ms | 1501 | 48 回で 1 通り | 検出（401 ms） | 検出（401 ms） | 検出（401 ms） |

刻みが 16 ms 未満のときは標本ごとに 1 フレーム（`Sampling(step, end, min(16, step))`）。反射は 400 ms（押した 200 ms ＋ 200 ms）に始まり、最初の差は
その後の最初の標本で見つかる。

Chrome 158 の対（`resolve.js <seek|beginframe> 50,16,4 5 6 5`: base を無負荷 5 回・6 本並列 × 5 回、小さな変更 6 種を 1 回ずつ。状態〔瞳孔・開き・
目の向き・瞼・スクロール・`Date`〕と画素を分けて見る）:

| 方式・刻み | base の状態の軌跡 | base の画素 | 小さな変更の最初の差（状態） |
| :--- | :--- | :--- | :--- |
| seek 50 ms | 35 回で 1 通り | 6 並列の 6 回が押した後（300 ms〜）の画素だけ違う | 遅れ +1・+4・+16 → 400 ms、縮む区間 +1〜+16 → 450 ms |
| seek 16 ms | 35 回で 1 通り | 6 並列の 6 回が画素だけ違う | 遅れ +1・+4 → **差なし**（同じフレーム）、+16 → 416 ms、縮む区間 → 432 ms |
| seek 4 ms | 35 回で 1 通り | 全回同じ | 遅れ → 400 ms、縮む区間 → 404 ms |
| seek 1 ms（無負荷 3 回・6 並列 × 2 回） | 15 回で 1 通り | 6 並列の 2 回が 1 標本だけ違う（522・525 ms） | 遅れ +1〜+16 → 400 ms、縮む区間 +1〜+16 → 401 ms |
| `--deterministic-mode` 50 ms | **無負荷 5 回で 2 通り**（押した入力が効くフレームが 1 つずれ、目の向きが 250 ms から違う） | 状態と同じ | 6 種のうち 5 種が 250 ms（入力のずれと区別できない） |
| `--deterministic-mode` 16 ms | 無負荷で 2 通り（224 ms から） | 状態と同じ | 遅れ +1 → 224 ms（揺れ）、+4 → 差なし、+16 → 224 ms、縮む区間 → 448 ms |
| `--deterministic-mode` 4 ms | 無負荷で 2 通り（204 ms から） | 状態と同じ | 6 種とも 204 ms（入力のずれと区別できない） |
| `--deterministic-mode` 1 ms（同上） | 無負荷 3 回は 1 通り、6 並列の 4 回が別の軌跡（201 ms から） | 状態と同じ | 遅れ → 401 ms、縮む区間 → 402 ms（多数派の軌跡と比べて） |

`--deterministic-mode` は 6 並列のうち 1〜2 本が応答しなくなり（50 ms・4 ms で 30 回中 20 回だけ取れた）、取れた回の 3〜4 割が別の軌跡。
seek の画素だけの違いは色の値で 1〜6（目の縁・ボタンの角）。状態は同じで、Chrome が層を描く時機による（Playwright の比較はアンチエイリアスの差として数えない）。
seek の状態の決定性は、偽の JS 時計の各フレームで全アニメーションを止めて時刻を置き直すから（時刻はハーネスが決めた各アニメーションの開始から。
ブラウザ自身の開始〔タイマーが発火したフレームの次〕ではない）。

### ① 方式ごとの再生の一致（瞳孔の頁・評価の台本・51 標本。`matrix.js <方式> <P> <L>`。2026-12-04）

P 本並列 × L 回。数は「回の間で食い違った標本の数」（瞳孔・開き・目の向き・瞼・スクロール・`Date`・画素）と状態の軌跡の分かれ方。

| 方式 | 条件 | 瞳孔 | 開き | 目の向き | 瞼 | スクロール | `Date` | 画素 | 状態の軌跡 |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | :--- |
| 実時計 | 無負荷 5 回 | 20 | 16 | 6 | 3 | 0 | 51 | （撮らない） | 5 通り |
| 偽の JS の時計 | 無負荷 5 回 | 23 | 19 | 0 | 3 | 0 | 0 | 34 | 5 通り |
| 偽の JS の時計 | 6 並列 × 5 | 21 | 16 | 0 | 9 | 1 | 0 | 33 | 30 通り |
| 仮想時間（`--headless=new`） | 無負荷 5 回 | 20 | 16 | 7 | 3 | 0 | 0 | 31 | 5 通り |
| 仮想時間 | 6 並列 × 5 | 20 | 15 | 8 | 8 | 1 | 0 | 33 | 30 通り |
| `--deterministic-mode` | 無負荷 5 回 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 通り |
| `--deterministic-mode` | 6 並列 × 5 | 0 | 0 | 9 | 3 | 0 | 0 | 12 | 23・5・2 |
| `--deterministic-mode` | 12 並列 × 5 | 0 | 0 | 9 | 3 | 0 | 31 | 12 | 53・5・1・1 |
| seek | 無負荷 5 回 | 0 | 0 | 0 | 0 | 1 | 0 | 13 | 3・2（ホイールの直後 2050 ms の `scrollTop`） |
| seek | 6 並列 × 5 | 0 | 0 | 0 | 0 | 1 | 0 | 13 | 19・11（同上） |
| seek | 12 並列 × 5 | 0 | 0 | 0 | 0 | 1 | 0 | 13 | 43・17（同上） |
| seek | 24 並列 × 5（1 組 5 回は 600 s で打ち切り。115 回） | 22 | 16 | 12 | 5 | 11 | 50 | 44 | 77・31（同上）・1 × 7 |

- `performance.now` は実時計・仮想時間・`--deterministic-mode` で全標本ずれる（偽の時計と seek は置き換える）。
- seek の画素の食い違いは、状態が同じでも動く縁の色の値が 1〜6 ずれる（`resolve.js` の調べ。層を描く時機）。
- seek の 24 並列の外れ 7 回のうち 6 回は偽の時計が効かず（`Date` が 0 のまま）全標本でずれた（ハーネス側の崩れで、Chrome の性質と分けられていない）。
  残る 1 回は目に乗ったときの開きの遷移が 750 ms から 8 標本ずれた（ホバーの反映が seek とずれて遷移が別の時刻に始まった）。
- `--deterministic-mode` は無負荷 5 回で 1 通り。中心の例の台本（`resolve.js`）では無負荷でも 2 通りに割れた（押した入力が効くフレームが 1 つずれる）。

### ④ 算出値が補間の途中の値を返すようにした後の測り直し（2026-12-04。BX-384F）

`:core` の `getComputedStyle` が `transform`・`opacity`・`color`・`background-color` の補間の途中の値と `animation-*` を返すようにした
（上の「見つけた欠け」の 2 つ目と 3 つ目を閉じた。1 つ目〔keyframe ごとの `animation-timing-function`〕は残る）。

- 中心の例（base と motion・50 ms おき）: `RULES@0ms×31 STYLE@450ms×19 GEOMETRY@450ms×19 PIXELS@450ms×19`。算出値の層は
  `#pupil transform: matrix(0.755825, 0, 0, 0.755825, 0, 0) → matrix(0.90071, 0, 0, 0.90071, 0, 0)` を名指しする。1 ms おきは算出値と位置が 401〜1399 ms（999 標本）、画素が 401 ms から 997 標本。
- 評価の台本（motion）: `RULES@0ms×51 STYLE@950ms×19 GEOMETRY@950ms×19 PIXELS@950ms×19`（layout・text・refactor は前と同じ）。base どうしは 20 回とも差なし。1 回 1.0〜1.2 秒（6 並列）。
- 刻みごとの最初の差（`resolve 50,16,4,1 motion,latency+1,latency+16,constrict+1`。算出値 / 位置と画素）:

| 刻み | 反射の遅れ +1 ms | 反射の遅れ +16 ms | 縮む区間 +1 ms |
| :--- | :--- | :--- | :--- |
| 50 ms | 400 / 450 ms | 400 / 450 ms | 450 / 450 ms |
| 16 ms | 差なし | 416 / 432 ms | 432 / 432 ms |
| 4 ms | 400 / 404 ms | 400 / 404 ms | 404 / 404 ms |
| 1 ms | 400 / 401 ms | 400 / 401 ms | 401 / 401 ms |

  Chrome の seek の状態（算出値）と同じ標本で見つかる（上の表の「小さな変更の最初の差」）。
- 同じ版を流し直した軌跡（24 並列＋空回り 24 本）: 評価の台本 240 回・中心の例 50 ms 240 回・16 ms 96 回・4 ms 96 回・1 ms 48 回、どれも 1 通り。
- Chrome の seek を `:core` と同じ 24 本並列で流した（`resolve.js seek 50 5 24 5`。中心の例・50 ms おき）: 無負荷 5 回＋ 24 並列 × 5 回のうち、
  24 本中 3 本（15 回）は 10 分たっても終わらず、取れた 110 回の状態の軌跡は 104・1 × 6（4 回は 50 ms の標本から全部〔偽の時計が効かない崩れ〕、
  2 回は 700 ms・850 ms から瞳孔・目の向き・`Date`）。画素まで入れると 85・17・1 × 8。16 ms・4 ms は測っていない（1 刻みで 10 分を超える）。
- 監視モードは Java の配線を受け取る（台本の `wire <クラス>`。見本 `core-demo/src/main/resources/uiwatch/eye/`。2026-12-05 から配線 `EyeWiring.java` もフォルダに置き、保存のたびにコンパイルし直す〔BX-384I〕。反射の遅れ 200 → 300 ms の保存は 0.8 秒〔最初は 1.4 秒〕で `STYLE@400ms×22 GEOMETRY@450ms×21 PIXELS@450ms×21`）。縮む区間 15% → 40% を保存してから
  0.6〜0.7 秒で `RULES@0ms×31 STYLE@450ms×19 GEOMETRY@450ms×19 PIXELS@450ms×19`（起動時は 0.8 秒で差なし。3 回）。

### ⑤ 入力の時刻の掃引（2026-12-04。BX-384G。`UiSweep` と `sweep.js`）

瞳孔の頁の光のボタンを「押すたびに点く・消える」にし（消すと待っている反射を取り消す）、取り消し忘れる版 `race` を足した。台本は
目に乗る（200 ms）→ 点ける（700 ms）→ **消す（掃引する時刻）** → ホイール（2000 ms）、標本は 0〜2500 ms・50 ms おき（51 標本）。

- `:core`（`PupilExperimentMain sweep race <from> <to> <step> 50`。24 スレッド）:

| 消す時刻 | base と race が違う時刻 | base どうしが違う時刻 | 時間 |
| :--- | :--- | :--- | :--- |
| 701〜1700 ms・1 ms おき（1000 通り） | 701〜898 ms（198 通り。算出値は 900 ms から、位置と画素は 950〜1850 ms） | 0 / 1000 | 115 秒 |
| 710〜1700 ms・10 ms おき（100 通り） | 710〜890 ms（19 通り） | 0 / 100 | 12 秒 |

  窓の端が 898 ms なのは、899 ms の入力が 900 ms のフレーム（反射のタイマーが鳴るフレーム）の後に渡るため。
- Chrome 158 の seek（`node sweep.js 710 1700 10 6`。消す時刻ごとに base 2 回・race 1 回、6 本並列。状態 = 算出値・目の向き・スクロール・時計）:

| 台本 | base と race の状態が違う時刻 | base どうしの状態が違う時刻 | 終わらない | 時間 |
| :--- | :--- | :--- | :--- | :--- |
| ホイールあり | 710〜900 ms のほか、窓の外の 33 通り（計 53 通り） | 48 / 100（どれも 2000 ms 以後のスクロール位置） | 0 | 128 秒 |
| ホイールなし（`NOWHEEL=1`） | 710〜890 ms のほか、窓の外の 3 通り（970・1030・1070 ms） | 2 / 97（970・1030 ms。瞳孔・目の向き・時計） | 3 / 100（180 秒で打ち切り） | 227 秒 |

  画素のハッシュは、ホイールなしでも base どうしが 97 通り中 85 通りほどで違う（動く縁の数階調。上の「画素」の注と同じ）。
- 読み方: 掃引は比較の和なので、1 回の比較が稀に揺れるだけで地図が読めなくなる。seek はスクロールを含む台本では半分の入力の時刻で
  「変えていないのに違う」を出し、窓（710〜890 ms）を地図から読み取れない。スクロールを外せば窓はほぼ読める（揺れ 2〜3 通り）。
  速さは条件が違うので比べない（Chrome は 1 つの時刻に 3 回・6 並列、`:core` は 2 面を 1 回・24 スレッド）。

### ⑥ 頁が自分で動きを止める（2026-12-04。BX-384H。`animation-play-state`）

瞳孔の頁に動きを止めるボタン（WCAG 2.2.2）を足した版 `hold`: 押すと目に `held` が付き、`#eye.held #pupil,#eye.held #lid{animation-play-state:paused}`
で反射と瞬きが止まる。もう一度押すと続きから動く。変更の版 `holdbug` は止める規則から瞳孔が抜けた版（`#eye.held #lid` だけ）。
台本 `SCRIPT=hold`（`PupilScenario.holdScript`）: 200 ms に光を押す → 500 ms に止める → 1000 ms に続ける。0〜2500 ms。

- `:core`（`PupilExperimentMain hold 50,16,1`・`det hold …`）:

| 刻み | hold と holdbug（算出値 / 位置と画素の最初の差） | hold どうし | 同じ版の軌跡（24 スレッド＋空回り 24 本） |
| :--- | :--- | :--- | :--- |
| 50 ms | 550 / 550 ms（27 標本） | 差なし | 240 回で 1 通り |
| 16 ms | 528 / 544 ms | 差なし | — |
| 1 ms | 501 / 502 ms（1399 標本） | 差なし | 48 回で 1 通り |

  報告は `#pupil animation-play-state: paused → running` と `#pupil transform: matrix(0.539134, …) → matrix(0.5, …)`、規則の層は止める規則の書き換えを名指しする。
  瞳孔は 516 ms のフレーム（止めた後の最初のフレーム）から 1000 ms まで 0.539 に止まり、1900 ms に戻る（holdbug は 1400 ms）。
- Chrome 158（`SCRIPT=hold END=2500 BASE=hold node resolve.js <seek|beginframe> 50 3 6 3 holdbug`。無負荷 3 回＋ 6 並列 × 3 回 = 21 回）:

| 方式 | 瞳孔 | hold と holdbug の状態 | hold どうしの状態の軌跡 |
| :--- | :--- | :--- | :--- |
| seek | **止まらない**（1400 ms に戻る。瞬きもずれない） | **差なし**（画素も差なし。1 回目の試しでは 550 ms の 1 標本だけ画素が違った） | 19・1・1（外れ 2 回は 50 ms から全部〔偽の時計が効かない崩れ〕） |
| `--deterministic-mode` | 止まる（600〜1000 ms は 0.578。1950 ms に戻る。瞬きは 2100 ms へ） | 多数派と 250 ms から違う（揺れと区別できない。無負荷 3 回だけの試しでは 550 ms） | 8・8・3・1・1（250 ms の目の向き、1050 ms の再開のクリックが 1 フレームずれる） |

- 読み方: seek は各アニメーションの時刻を偽の時計の毎フレームで外から置くので、頁の `animation-play-state` が効かない。止めるボタンを壊した変更は状態にも画素にも現れず、
  検査はブラウザ自身の動き（`--deterministic-mode` では止まる）と違う動きを確かめている。`:core` は頁と検査が同じ時計を読むので、止める・
  続けるも台本どおりに再生され、変更は止めた後の最初の標本で名指しされる。
