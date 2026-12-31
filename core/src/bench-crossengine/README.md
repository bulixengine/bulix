# 他エンジン横断ベンチマーク（ENGINE_REARCHITECTURE_PLAN.md BX-331・ENGINE_FEATURE_PLAN.md の「ほかのエンジンとの比較」）

同一 HTML（`showcase.html` と `large-list-N`）・ビューポート 800×600 で、`:core` と Chrome / Edge / Firefox / Swing / JavaFX を比べる。

Node・Chrome・JavaFX・Playwright が要るので、この場所は配布用の枝 `main` には入れない（計画書 §1.17 決定 CC）。

| ファイル | 内容 |
| :--- | :--- |
| `bench.html` + `run.js` | ブラウザ内計測。`node run.js <chrome\|edge\|firefox> <showcase\|large-list\|large-list-N>` → `res-<browser>-<doc>.json`（ページ内 `performance.now()` + 強制 style/layout の中央値） |
| `chrome-trial.js` + `CompareRunMain` | Chrome との交互の比較（計画書 BX-331）。場面の一覧（`BenchScenarios`）を `CompareRunMain export` が文書の本文と入力の列ごと書き出し、:core は `CompareRunMain core`、Chrome は `node chrome-trial.js <export> <場面> <反復> <先手>` が同じ場面を 1 回ずつ測って `TRIAL {…}` の 1 行（`TrialRecord`）を出す。`CompareRunMain summary` が組ごとに仕事を照合し、比を取れる区間だけ組ごとの比の中央値にする。下の「Chrome との比較」 |
| `CompareRunMain audit` | 計画書 §4.2・§4.5 の監査の負荷（大量の OOF の確保量・Grid の幅の変更・auto-fit の空の列・兄弟の `:has()`・GPU の作業用の層・背景効果のある差分描画・静止した画面の起床。`AuditLoads`）を :core だけで回して表にする |
| `SwingBench.java` | `java SwingBench.java`（JDK 21）。500 行の JLabel リストと JEditorPane |
| `FxBench.java` | OpenJFX 21 の jar（javafx-base/graphics/controls の win クラシファイア）を `--module-path` に置いて `java --module-path . --add-modules javafx.controls FxBench.java` |
| `summarize-fine.js` | `FineProfileMain` の `RESULT` 行を溜めたログ（`fine.log`）を表にする |
| `rss.js` + `RssProbeMain` | プロセスのメモリ（決定 BG の ④）。文書ごとに `:core`（`RssProbeMain`: GL・実書体で 120 フレーム描いて GC した後の JVM）と Chrome（同じ文書を開いて JS の GC の後の、ブラウザのプロセスと子孫の全部）を交互に、OS の性能の値（`Win32_PerfFormattedData_PerfProc_Process`）で読む。working set・固有の working set（共有の DLL を数え直さない。比はこれで見る）・固有のコミットを出す。`run-matrix.sh` の `rss` 段から回す |
| `run-matrix.sh` + `summarize-matrix.js` | ワーカー数（`threads`）・簡易書体と実書体の差（`font`）・実文書（`real`）・Chrome との交互の比較（`pair`。表は `pair.md`）・プロセスのメモリ（`rss`）をまとめて回し、反復の中央値を Markdown の表にする。Gradle を介さず、クラスパスの写しから直接 JVM を立てる（計測中に別のビルドが走っても影響を受けない） |
| `costgate-baseline.txt` | 回帰ゲート `./gradlew :core:costGate` の基準値（1 フレームの確保量・近道の経路の回数・起動で読み込むクラスの数。時間は見ない） |
| `startup-baseline.txt` | 起動の検査 `./gradlew :core:startupGate` が比べる公開版と、上限の比 |
| `px27/` | 動きを含む見た目の回帰テストの比較: Chrome の時間の扱い 4 方式の決定性（CDP）と、Playwright の `toHaveScreenshot` 3 つの書き方を、`:core` の `manualTime()`・`UiDiff` と同じ頁・同じ入力の列で比べる（手順と結果は `px27/README.md`） |

`:core` 側は `./gradlew :core:jmh -Pjmh.args="-f 1 -wi 3 -i 5 -prof gc"` と
`./gradlew :core:profile -Pprofile.main=io.github.bulixengine.bench.FineProfileMain -Pprofile.args="<scenario> <doc> <frames> <null|cpu|gl>"`
（doc は `showcase` / `large-list` / `large-list-N`。シナリオに `fontsize` を追加）。

## Chrome との比較（計画書 BX-331）

- **同じ文書**: 場面の文書は `Workloads.html` に場面の CSS と書体の強制（`* { font-family: Arial !important; }`）を足した本文
  （`BenchScenarios.documentText`）。`export` がこの本文をファイルに書き、Chrome は同じバイトを開く。両側が本文の SHA-256 の先頭 16 桁
  （`docHash`）を記録し、違えば組を外す。
- **同じ仕事**: 入力の値は窓のフレーム番号 k の周期の表（暖機は負の k）。暖機の長さが違っても窓の列は同じ。直接のスクロール
  （`scrollTop` を三角波で）とホイール（40px の刻みを 6 フレームごと。Chrome は CDP のホイールの入力、:core は `ScrollInput#wheel`）は別の場面。headless の Chrome は
  CDP のホイールを減速せずに届いてから 2 フレーム後に 1 度で動かすので、:core も 1 目盛り 40px をすぐに動かす（BX-313K ①。窓のホイールの減速
  `ScrollInput#glide` で比べると :core だけが減速の途中のフレームを描き、移動量も 1,796px と 2,000px に違った）。それでも Chrome は動かない
  フレームも描く（:core 50・Chrome 150）ので、描いたフレームの数が両側で違う場面は `pair.md` に入力 1 つあたりの和（平均 × 回数 ÷ 入力の数）の
  比の表も出す（`PairSummary`）。
  :core のビューの時計（`Clock.Manual`）はフレームの時刻と一緒に 16 ms ずつ進める（BX-349。実時計のままだと、実時間で詰めて回すフレームの間に
  リサイズの間引きが掛かり、幅の往復が打ち消し合って殆どのフレームが幅を変えなかった）。
  各側が入力の数・スクロールの終わりと移動量・終わりの状態（hover・子の数・幅・style・文字）・見本の要素の矩形を記録し、`summary` が
  照合する（見本の矩形の 1px を越える差は印だけ。Chrome の 15px の古典的なスクロールバーと :core の重ねるスクロールバーの差が出る）。
- **仕事の量**（BX-349）: 両側が描いたフレームあたりの解き直した数（:core は解き直した節、Chrome は `UpdateLayoutTree` の `elementCount`）と
  組み直した数（:core は整形の記憶が外れた箱、Chrome は `Layout` の `dirtyObjects`。組み直しの印が付いた数で、制約の変化で組み直した子は
  数えない）の中央値を記録し（`work.styleNodes`・`work.layoutBoxes`）、`pair.md` の「仕事の量」に並べる。styleLayout の比を読む前に、解き直した
  数が同じ操作で揃うかを照らす。
- **同じ区間**: 区間に定義の文字列（`kind`）を付け、両側で名前と定義が同じ区間だけ比を取る。比べるのは `cpu`（窓の 1 フレームあたりの
  全スレッドの CPU 時間。Chrome は描画のプロセスと GPU のプロセスの最上位のタスクの和）・`styleLayout`（同期のスタイルとレイアウト）・
  `draw`（描く命令の生成と送出。範囲は両側で少し違う）。`toSubmit`（フレームの始まりから描く命令を出し終えるまで）は Chrome が主スレッドの
  更新を次の描く期限（vsync）まで待つので定義を分けて比べず、分布だけ出す。提示の完了（`toPresent`・`inputToPresent`）は窓なしの :core に
  無いので欠測として書く。並列のタスクの時間の和を経過時間と比べない。
- **集計**: 反復ごとに先手を入れ替え（奇数の反復は :core が先）、`REPS` は 3 以上。比は組ごとの「:core / Chrome」の中央値（中央値どうしの比
  ではない）。有効な組が 3 未満か先手の入れ替えが無い場面は「未判定」、記録の無い場面は「未実行」に並ぶ。コールド（プロセスで最初に開く）と
  定常は別の行。各試行の p50・p95・p99・最大・落ち（16.7 ms 超・Chrome は落としたフレーム）・GC・確保量（:core）を残す。
- Chrome のトレースは計測の間ずっと取るので、Chrome 側の時間にはトレースの費用が少し入る。
- **実効の条件**（BX-353）: :core はビューに DPR を渡し（`StandaloneHost` の倍率）、両側がページから見える `devicePixelRatio`
  （:core は `Document#getDevicePixelRatio`）と `innerWidth`・`innerHeight` を記録する。指定と違えば組を外す。記録の形は schema 2
  （`TrialRecord.SCHEMA`。前の版の記録は「古い記録」として比べない）。
- **同じ表示**（BX-353）: 時間の走りとは別に、場面ごとに 1 度だけ時間を測らない照合の走りをする（:core は `CompareRunMain check`、
  Chrome は `chrome-check.js`）。48 フレームの列の k=23 と k=47 で、照合の要素（`BenchScenario.Check` の id。表・行・項目の代表）の矩形と、
  画面を 20 CSS px の升に割った各升の平均の色（`0xRRGGBB`）を両側で記録する。:core は手で進める時計で 1 フレーム 16 ms、Chrome は全ての
  アニメーションを止めて同じ時刻へ送る。入力は CDP の応答とページへの反映を待ってから次へ進み、ホイールの前にポインタをホイールの点へ
  動かす（:core の `mouseMove` と同じ。ホイールで行がポインタの下を通ると `:hover` が替わる）。Chrome は `--enable-features=OverlayScrollbar`
  で :core と同じ重ねるスクロールバーにする。許す差は場面ごと（`BenchScenarios.check`）: 矩形 1px（行の高さ `normal` の丸めが 300 行で
  積もる `varied-list-*` は 4px）、升の色の差が 32 を超えた升が 1% 以下。違えば `pair.md` の「表示の照合」に「違う」と出し、その場面の比を
  取らない。代表のフレームの画面写しは `pair-png/`（`<文書>_<操作>_<描画>-k<k>-{core,chrome}.png`）。`PAIR_CHECK=0` で照合を飛ばす
  （その場面は「未判定」）。
- **場面**（BX-353）: 大きな表・grid・flex（`table-N`・`grid-N`・`flex-N`）の 1 件の変更・hover・行の挿入と削除・スクロールと、
  `setScrollTop` と `getBoundingClientRect`（`query`。区間 `query` に両側の問いの時間を記録する）を足した。一覧は `CompareRunMain list`。
- **暖機の長さ**（BX-355）: 既定の 600 フレームは詰めて回すと約 1 秒で、小さな場面ではまだ JIT がコンパイルしている。`cpu` は全スレッドの合計なので、
  コンパイラのスレッドの時間が 1 フレームに 1〜4 ms 乗る。落ち着いた後の値は `CORE_JVM="-Dpair.warmup=8000"` で測り、既定の値と並べて書く。
- **CPU 描画の写し**: `PAIR_CPU=all` で GL の全場面に CPU 描画の写し（`…/cpu`。Chrome は `--disable-gpu`）を足す。低性能 PC の
  計測（`scripts/lowend-measure.ps1`。手順は [低性能 PC での計測の手順](../../../docs/LOW_END_PC_MEASUREMENT.html)）が使う。

```bash
./gradlew :core:profileClasspath
REPS=3 core/src/bench-crossengine/run-matrix.sh build/bench-pair pair          # build/bench-pair/pair.md（照合のあとに時間）
PAIR_SCENARIOS="large-list-2000/scroll/gl showcase/hover/gl" REPS=3 core/src/bench-crossengine/run-matrix.sh build/bench-pair pair
PAIR_CPU=all REPS=3 core/src/bench-crossengine/run-matrix.sh build/bench-pair pair   # GL の全場面に CPU 描画の写しを足す
CORE_JVM="-Dpair.warmup=8000" REPS=3 core/src/bench-crossengine/run-matrix.sh build/bench-warm pair   # :core の暖機を 600 → 8,000 フレームに延ばす
java -cp "$(tr '\n' ';' < core/build/profile-classpath.txt)" io.github.bulixengine.bench.CompareRunMain check showcase/hover/gl build/png  # 照合の走りを 1 場面
java -cp "$(tr '\n' ';' < core/build/profile-classpath.txt)" io.github.bulixengine.bench.CompareRunMain audit build/audit.md
```

## 条件を揃える

- **書体**: `:core` の `FineProfileMain` は既定で内蔵の簡易書体（`FontResolver.FALLBACK`。文字幅の表だけ）で測る。Chrome は OS の書体で
  整形するので、そのままでは文字の測定のぶん仕事量が違う。エンジン間の比較は両方に同じ書体を強制して行う:
  `:core` は `-Pprofile.font=Arial`（`java` 直呼びなら `-Dprofile.font=Arial`）。Chrome との比較の場面は全部 Arial を強制する。
  文書の最初の `<style>` の先頭に `* { font-family: Arial !important; }` を足す（`Workloads.withFont`）。
- **ワーカー数**: `-Pthreads=N`（`-Dbulix.threads=N`）。既定は論理コア数 − 1。少ないコアのホストでの値を見るときに使う。
- **実文書**: 文書名に `voidwave.html` のようなファイル名を渡すと、`core/src/testFixtures/resources/documents/`（`TestDocuments`。
  MOD の同梱の文書の写し）から読む。`:core` の `FineProfileMain` は次の要素を触る（最初の 2 つの `button`、無ければ
  `class="btn"` の要素 2 つ。文字は `button` / `label` の外の最初の文字）。変化が起きない組み合わせ（スクロールできない文書の
  `scroll` など）は `drawn=0` になるので、比較から外す。

```bash
./gradlew :core:profileClasspath
REPS=3 core/src/bench-crossengine/run-matrix.sh build/bench threads font real
node core/src/bench-crossengine/summarize-matrix.js build/bench
# プロセスのメモリ（決定 BG）。JAVA_BIN は rss の :core の JVM（単体アプリの推奨の JDK 25）
REPS=5 JAVA_BIN=<JDK 25 の java> core/src/bench-crossengine/run-matrix.sh build/bench-bg rss
```
