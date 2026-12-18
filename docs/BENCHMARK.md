# EnderFrameLib 性能ベンチマーク

`:core`（Minecraft に依存しない描画コア）の公開する性能値と、回帰の判定の仕方、サーバー状態のパケット量の基準値。
判定の上限と最新の実測は [計画書](plan/ENGINE_REARCHITECTURE_PLAN.md) の §4（KPI）、仕組みは [ARCHITECTURE.md](ARCHITECTURE.md) を参照。

M2c で消した旧経路（`LayoutBox`・表示リスト）の時代の値（2026-10〜11 の JUnit の基準値・近道の前後・2026-11-17 の Chrome との比）は、
[plan/archive/08_benchmark_old_path.md](plan/archive/08_benchmark_old_path.md) へ原文のまま移した（2026-12-06）。記録で、公開しない。

---

## 公開している性能値（今の経路。2026-12-02・`aeb3e518`）

ここが `:core`（Minecraft に依存しない描画コア）の公開する性能値の出所。README（リポジトリ直下と `core/`）に書く性能値は、
**この節にある値だけ**にする（`DocConsistencyTest#readmePerformanceNumbersComeFromTheCurrentPathSection` が検査する。計画書 §1.8 決定 Z）。
M2c で削除した旧経路（`LayoutBox`）の 2026-11-17 の値は [plan/archive/08_benchmark_old_path.md](plan/archive/08_benchmark_old_path.md) の記録で、公開しない。その文書の JUnit の値は JIT のウォームアップが短く、ここの定常値より大きく出る。

- **道具**: `FineProfileMain`（実フレームの経路を、ウォームアップの後に 400〜1,500 フレーム回す）を `core/src/bench-crossengine/run-matrix.sh` で回し、
  `summarize-matrix.js` で表にした。ワーカー数の表は `threads` の段。
- **Chrome との比（取り下げ・2026-12-13）**: この節の Chrome の値（括弧の中・下の「同じ書体での Chrome との比較」）は、:core の 1 フレームの経過時間と
  Chrome の並列のタスクの時間の和（main + raster + draw。旧 `trace.js`）を比べていて、区間が違った（計画書 M6g-0）。記録として残すが比には使わない。
  同じ区間の比は下の「Chrome との比較（M6g-0）」。
  コールド起動は 2026-11-30 の値（`ColdStartMain`・`cold.js`・`:core:coldStartAb`。今回は測り直していない）。
- **交互に測る理由**: 2026-12-02 に :core を全部回してから Chrome を回す順（`font` → `chrome`）で測ると、Chrome の 1 フレームがトレースのどの段も一様に
  1.4〜2.1 倍遅く出て（:core は 11-30 と同じ）、比が実態より良く見えた（全面の font-size が 0.58x。交互では 0.97x）。Chrome の速さは時間帯で揺れる。
- **条件**: 開発機 1 台（Windows・JDK 21.0.12・論理 24 スレッド・800×600・ウォーム JVM）。`:core` は GL の描画器・既定のワーカー数、
  Chrome 158（headless・GPU）。両方に `* { font-family: Arial !important; }` を足す（同じ書体）。時間は実行ごとに ±10〜15% 揺れる。
  **比が 0.85x〜1.15x の行は「互角」と読む。**
- **比較の範囲**: Chrome の値はこのエンジンが扱う範囲（JavaScript なし・単一文書）での 1 フレームの CPU 時間で、「同じ文書の同じ変更にかかる時間」の比。
  エンジン全体の優劣ではない。比は記録で、合否には使わない（計画書 §1.5 決定 N。合否は `memoryAndLatencyGate` の上限と比）。

### Chrome との比較（M6g-1・2026-12-18）

`run-matrix.sh pair`（`PAIR_CPU=all`。`scripts/lowend-measure.ps1` で回した）。開発機（Windows 11・Core i9-12900K・論理 24・RTX 3070 Ti・JDK 21.0.12・
既定のワーカー数）と Chrome 159.0.8154.107（headless・トレースを取りながら）。800×600・Arial を強制・同じ文書のバイト。全 71 場面（GL 35・その CPU 描画の
写しと DPR 2 の 36）を 3 組ずつ測り、47 分 43 秒。M6g-0 の照合に加えて、時間とは別の走りで要素の矩形と 20 CSS px の升の色（k=23・47）・補間の途中・
反映した入力の数を照らし、**71 場面すべてが「同じ」**（矩形の差の最大 0.36px、varied-list は行の高さ `normal` の丸めが 300 行で積もる 3px。升の色の差が
32 を超えた升 0%）。比は組ごとの「:core / Chrome」の中央値（区間の定義は下の M6g-0 の節と同じ。`query` は `scrollTop` の設定と
`getBoundingClientRect` の 2 つの呼び出しの実時間で、Chrome は頁を隔離して 5 µs 刻みの時計で測った。query の行は 2026-12-18 に隔離して測り直した値）。

cpu の比が 1.15 倍以下 **34**・超える **32**・未判定 1（table-2000 hover の GL: Chrome が計測の走りで 300 回の hover のうち 295〜297 回しか次のフレームに
反映せず、組を外した。照合の走りでは 48 / 48）・開く 4（コールド・定常の比は下の表）。

| 場面 | cpu GL / CPU | styleLayout GL / CPU | draw GL / CPU | query GL / CPU |
| :-- | --: | --: | --: | --: |
| table-2000 child | 1.10 / 0.96 | 1.40 / 1.33 | 4.05 / 1.58 | — |
| table-2000 hover | 未判定 / 1.41 | 未判定 / 1.52 | 未判定 / 2.62 | — |
| table-2000 text | 1.83 / 1.95 | 1.42 / 1.41 | 2.42 / 2.28 | — |
| table-2000 scroll | 0.53 / 0.63 | 0.00 / 0.00 | 1.89 / 0.88 | — |
| table-2000 query | 0.72 / 0.47 | 外した / 外した | 1.87 / 0.84 | 0.26 / 0.27 |
| grid-2000 child | 0.43 / 0.64 | 0.61 / 0.63 | 2.92 / 2.00 | — |
| grid-2000 hover | 1.44 / 2.69 | 2.95 / 2.56 | 1.45 / 2.02 | — |
| grid-2000 text | 0.98 / 0.90 | 0.73 / 0.67 | 1.11 / 1.36 | — |
| grid-2000 scroll | 0.62 / 1.32 | 0.00 / 0.00 | 1.65 / 1.09 | — |
| grid-2000 query | 0.76 / 1.56 | 外した / 外した | 1.56 / 0.97 | 0.23 / 0.36 |
| flex-2000 child | 0.69 / 0.83 | 0.43 / 0.38 | 1.40 / 1.36 | — |
| flex-2000 hover | 1.76 / 1.92 | 2.28 / 1.72 | 1.38 / 1.66 | — |
| flex-2000 text | 1.61 / 1.68 | 0.41 / 0.42 | 1.34 / 1.08 | — |
| flex-2000 scroll | 0.98 / 2.08 | 0.00 / 0.00 | 1.73 / 0.87 | — |
| flex-2000 query | 0.77 / 2.23 | 外した / 外した | 1.44 / 0.81 | 0.31 / 0.33 |
| large-list-2000 child | 1.13 / 2.59 | 0.24 / 0.27 | 1.48 / 1.78 | — |
| large-list-2000 hover | 1.33 / 1.83 | 1.73 / 2.14 | 1.34 / 1.64 | — |
| large-list-2000 text | 0.83 / 0.51 | 0.13 / 0.10 | 0.35 / 0.03 | — |
| large-list-2000 scroll | 0.66 / 1.51 | 0.00 / 0.00 | 1.24 / 0.74 | — |
| large-list-2000 wheel | 1.13 / 1.46 | 2.42 / 3.57 | 4.35 / 1.92 | — |
| large-list-2000 resize | 0.33 / 0.39 | 0.45 / 0.47 | 1.34 / 0.74 | — |
| large-list-2000 fontsize | 0.39 / 0.40 | 0.47 / 0.49 | 1.96 / 1.06 | — |
| varied-list-2000 child | 0.80 / 1.28 | 0.13 / 0.13 | 2.08 / 2.29 | — |
| varied-list-2000 scroll | 0.74 / 1.29 | 0.00 / 0.00 | 1.17 / 0.72 | — |
| varied-list-2000 wheel | 1.61 / 1.83 | 108.00 / 119.43 | 7.97 / 3.78 | — |
| varied-list-2000 resize | 1.05 / 1.04 | 2.17 / 2.23 | 2.97 / 1.43 | — |
| varied-list-2000 fontsize | 0.77 / 0.79 | 1.09 / 1.10 | 3.72 / 1.97 | — |
| varied-list-2000 inherited | 0.62 / 0.68 | 0.90 / 0.89 | 1.95 / 1.37 | — |
| showcase hover | 1.00 / 2.21 | 19.44 / 24.00 | 1.34 / 1.99 | — |
| showcase text | 1.31 / 4.00 | 0.74 / 1.07 | 1.09 / 3.34 | — |
| showcase resize | 2.23 / 2.11 | 0.85 / 0.67 | 3.56 / 3.61 | — |
| showcase style | 1.68 / 3.77 | 1.02 / 1.12 | 1.23 / 2.92 | — |
| animation_test.html idle | 1.41 / 1.83 | 0.00 / 0.00 | 3.22 / 1.21 | — |
| showcase hover（CPU・DPR 2） | — / 2.54 | — / 24.86 | — / 2.41 | — |

| 開く | コールド GL / CPU | 定常 GL / CPU |
| :-- | --: | --: |
| showcase | 1.06 / 10.44 | 1.00 / 1.03 |
| voidwave.html | 0.74 / 13.72 | 0.93 / 0.93 |

読み方: 表・grid・flex の行の挿入と削除・直接のスクロール・CSSOM の問いは GL で 1.15 倍以下（問いは 0.23〜0.36）。超える場面の主な根は 2 つ。
**1 要素を解く費用**（hover の styleLayout: showcase 19.4・grid 2.95・flex 2.28。解き直す要素の数は Chrome と同じ）。ホイールはスクロールの後に
`:hover` を当て直すようにした（M6g-1）ので、行がポインタの下を通るたびに解き直しが入り、varied-list の styleLayout は 0 → 108 倍（M6g-0 では
ホイールで何も解き直さなかった。cpu は 1.61）。**描く費用**（draw: table の行の挿入と削除の GL 4.05・varied-list のホイール 7.97〈1 フレーム。
入力 1 つあたり 2.99〉）。CPU 描画の写しは画素化を含む :core の全描画と Chrome の `--disable-gpu`（ソフトの合成）の比で、showcase の文字 4.00・
style 3.77 が最も重い。コールドの開く（CPU）の 10〜14 倍は、:core の CPU 描画器のプロセスで最初の 1 回の JIT と書体の読み込み（定常は 0.93〜1.03）。
これらは計画書の M9-5 が受け持つ。

### Chrome との比較（M6g-0・2026-12-14 に測り直し。記録。上の M6g-1 の表が今の値）

`run-matrix.sh pair`（`CompareRunMain`・`chrome-trial.js`。手順は `core/src/bench-crossengine/README.md`）。開発機（Windows 11・Core i9-12900K・論理 24・
JDK 21.0.12・既定のワーカー数）と Chrome 158（headless・トレースを取りながら）。800×600・Arial を強制・同じ文書のバイト（doctype 付き）。
入力の数・スクロールの終わり・終わりの状態を組ごとに照合し、全 25 場面で 3 組（先手を入れ替え）が有効。比は組ごとの「:core / Chrome」の中央値。
**cpu** は窓の 1 フレームあたりの全スレッドの CPU 時間（Chrome は描画と GPU のプロセスの最上位のタスクの和）、**styleLayout** は同期のスタイルと
レイアウト、**draw** は描く命令の生成と送出（:core は GL への送出か CPU の画素化を含む。Chrome は GPU のプロセスの `Display::DrawAndSwap` だけで、
主スレッドの描画と画素化の仕事を含まない）。フレームの始まりから描く命令を出し終えるまで（toSubmit）は、Chrome が更新を次の描く期限まで待つので
比べない。:core は窓なしで提示を取れない。計画書 §4.6 の GA の条件（全場面 ≤ 1.15 倍）の判定は M6h。

値は HEAD `1a19d2e0` の全場面の測り。showcase の hover の CPU とホイールは M9-2K ②（CPU の差分を塊に分ける・ホイールの駆動を Chrome にそろえる）の後に
その場面だけを測り直した値、全体の font-size は M8-13（成形の要らない並びを成形しない）の後に 2026-12-15 に測り直した値（括弧の中は前の値）。
hover・幅の変更・showcase の文字・直接のスクロール（GL）は M8-14（リサイズで全ての要素を解き直していたのを直した）の後に 2026-12-15 に測り直した値。
幅の変更は計測の駆動も直した後の値: 以前は本エンジンのビューの時計が実時間のままで、実時間で詰めて回すフレームの間にリサイズの間引きが掛かり、
幅の往復が打ち消し合って殆どのフレームが幅を変えなかった（showcase は 900 フレーム中 89 回）。今はビューの時計もフレームの時刻と一緒に 16 ms
ずつ進め、Chrome と同じく毎フレーム幅を変える（varied-list の幅の styleLayout が 1.21 から 2.12 になったのはこのため）。

| 場面 | cpu | styleLayout | draw |
| :-- | --: | --: | --: |
| showcase hover（GL） | 1.41 | 20.67 | 1.87 |
| showcase hover（CPU / CPU・DPR 2） | 2.14 / 3.01 | 18.67 / 19.63 | 3.30 / 3.78 |
| showcase 文字 / style 属性 / 幅の変更 | 1.23 / 2.35 / 2.61 | 0.84 / 0.94 / 0.83 | 1.20 / 1.72 / 4.10 |
| large-list-2000 hover / 直接のスクロール（GL・CPU） | 1.34 / 1.03・1.43 | 1.89 / 2.07・1.90 | 1.48 / 1.10・0.59 |
| large-list-2000 ホイール（入力 1 つあたり） / 行の挿入と削除 / 幅の変更 | 1.30（1.59） / 1.22 / 0.35 | 0.00 / 0.24 / 0.48 | 2.70 / 1.61 / 1.10 |
| large-list-2000 画面外の行の文字 | 0.74 | 0.13 | 0.26 |
| large-list-2000 全体の font-size | 0.37（1.84） | 0.45（2.77） | 1.52（2.74） |
| varied-list-2000 直接のスクロール（GL・CPU） / ホイール（入力 1 つあたり） | 0.84・1.39 / 1.31（1.71） | 1.97・1.75 / 0.00 | 0.94・0.58 / 2.51 |
| varied-list-2000 継承する色 / 行の挿入と削除 / 幅の変更 | 0.62 / 0.81 / 0.99 | 0.88 / 0.13 / 2.12 | 1.78 / 2.25 / 2.61 |
| varied-list-2000 全体の font-size（GL・CPU） | 0.74・0.77（4.46・4.54） | 1.04・1.07（6.79・6.87） | 3.03・1.67（6.89・2.51） |
| animation_test.html 静止（アニメーションだけ） | 1.70 | 0.00 | 3.70 |
| 開く（コールド / 定常）showcase・voidwave | 1.04・0.76 / 1.00・0.93 | — | — |

仕事の量（M8-14。`pair.md` の「仕事の量」）: 解き直した要素（:core は解き直した節、Chrome は `UpdateLayoutTree` の elementCount）は
hover 2 / 2・幅の変更 1 / 1・文字と直接のスクロール 0 / 0 で両側が同じ。showcase の hover の styleLayout の差（:core 0.14 ms・Chrome 0.007 ms）は
2 要素を解く費用で、計測の窓では JIT の途中の段で動く（20 万フレームの後は 13〜14 µs）。varied-list の幅の変更の差は、文字と書体が同じでも
幅が変わるたびにやり直す行の前処理（Chrome は幅に依らず持つ）。どちらも計画書 §1.6 の未割り当て。

ホイール: headless の Chrome の CDP のホイールは減速せず、届いた約 2 フレーム後に 1 目盛り 40px を 1 度に動かす。:core の計測の駆動も 1 目盛りずつ
すぐ動かす（`ScrollInput#wheel`。以前は製品の減速で、窓の中の移動量が :core 1,796px・Chrome 2,000px と違った。今は両側 2,000px）。両側の描く
フレームの数が違う（:core 50・Chrome 150。Chrome は動かないフレームも描く）ので、1 フレームの比は違う仕事のフレームを比べる。表の値は
`pair.md` の「入力 1 つあたりの和」（平均 × 回数 ÷ 入力の数の組ごとの比）。1 フレームの p50 の比では draw 4.45・4.32 になる。

全体の font-size の draw の比は、:core の GL の 0.36 ms（varied-list）・0.16 ms（large-list）と Chrome の `Display::DrawAndSwap` の 0.12・0.10 ms
の比で、1 フレームの 1% 余り（styleLayout は :core 27.4 ms・Chrome 26.1 ms）。

照合で分かった仕事の違い（比には入れたまま印だけ）: varied-list-2000 の 300 行目の縦位置は :core が 39px 上（原因は未特定）。Chrome は 15px の
古典的なスクロールバーで内側の幅が 15px 狭い。画面外の行の文字の変更で Chrome は 300 フレームとも描かず（提示なし）、:core は毎フレーム描く。

### README に引用している値

README（直下と `core/`）はここから引く（測り直したら両方を同じ値に直す）。どれも GL・Arial・ウォーム JVM。

- `:hover` の切り替え（showcase）: `0.753 ms`（Chrome `1.14 ms`。0.66x）。2,000 行のリスト: `0.385 ms`（Chrome `0.620 ms`）
- 文字の書き換え（showcase）: `0.665 ms`（Chrome `0.978 ms`）。2,000 行のリスト: `0.399 ms`（Chrome `1.20 ms`。0.33x）
- スクロール 1 段（2,000 行のリスト）: `0.214 ms`（Chrome `0.455 ms`。0.47x）。行ごとにデザインが違う 2,000 行: `0.271 ms`（Chrome `0.543 ms`）
- 2,000 行のリストへの 1 行の挿入と削除: `0.586 ms`（Chrome `1.37 ms`。0.43x）
- 文書を開く（showcase・ウォーム JVM）: `3.63 ms`（Chrome `5.10 ms`。0.71x）。常時アニメーションのある `voidwave.html`: `7.76 ms`（Chrome `12.40 ms`。0.63x）
- 行ごとにデザインが違う 2,000 行の全面の `font-size` 変更（2026-12-15。M8-13 の後。`pair` 3 組の toSubmit の p50 の中央値）: `28.92 ms`（1 フレームの全スレッドの
  CPU 時間は Chrome の 0.74 倍）。2,000 行のリスト: `4.20 ms`（0.37 倍）。M8-13 の前（`3fd7dad7`。1 スレッド）は 1 フレーム約 170 ms で、
  その 8 割が 12-09 に足した OpenType の成形だった（12-02 の記録は 38.67 ms）
  **ワーカー数に依らない**（下の表。今の経路は再スタイルを並列に解かない。並列の再スタイルは機能拡張の P2）
- 同じ 2,000 行の body の継承する色（`color`）の変更（2026-12-03。M3d-2 の後。`pair` の段をこの行だけ 5 回回した中央値）: `1.93 ms`（Chrome `4.73 ms`。0.41x）。
  12-02 は `13.29 ms`（Chrome `3.80 ms`。3.50x）で、見えない層までシーンを組み直していた分を M3d-2 で消した（計画書 §1.12 決定 BF・§4）
- **Chrome より遅い場面**（受け持つ段は計画書 §1.10）: 下のコールド起動だけ（JDK 25 + AOT キャッシュでは速い）
- コールド起動（2026-11-30。プロセスの起動 → 最初のフレーム。JDK 21・7 回の中央値）: 書体なし（`FontResolver.FALLBACK`）で showcase `438 ms`・
  2,000 行のリスト `616 ms`、OS の書体（目録あり）で `543 ms`・`739 ms`。Chrome は `290 ms`・`285 ms`
- AOT キャッシュ（2026-11-30。JEP 483。`:core:coldStartAb`・7 回の交互の中央値・書体なし）: showcase は JDK 21 / JDK 25 / JDK 25 + キャッシュで
  開く＋最初のフレーム `371 / 318 / 151 ms`、プロセスの起動から `443 / 385 / 219 ms`。JDK 25 + キャッシュの showcase はプロセスの起動から `219 ms`。2,000 行のリストはプロセスの起動から `630 / 496 / 303 ms`。
  OS の書体の showcase は開く＋最初のフレーム `477 / 421 / 202 ms`（0.42x）
- 幅の変更（2026-12-04。`pair` 5 回の中央値。Chrome は文書を iframe に入れて幅を 800 / 799px で往復させ、描画まで含む 1 フレーム）: showcase `1.10 ms`
  （Chrome `1.38 ms`。0.80x）・2,000 行のリスト `1.99 ms`（Chrome `5.67 ms`。0.35x）・行ごとにデザインが違う 2,000 行 `15.88 ms`（Chrome `16.69 ms`。0.95x）
- 保持ヒープ（`memoryAndLatencyGate`。ビューが保持する分・書体なし・1 スレッド）: `varied-list-2000` 19.69 MB・`large-list-2000` 6.78 MB
  （2026-12-02）。Chrome のヒープは今の経路で測り直していない（機能拡張の P7a）
- プロセスのメモリ（2026-12-04。`rss.js` 5 回の中央値。`:core` は JDK 25 の既定の JVM の 1 プロセス〈GL・Arial〉、Chrome は headless の全 13 プロセスの合計。
  固有の working set〈共有の DLL を数え直さない〉）: showcase `132 MB`（Chrome `191 MB`。0.69x）・2,000 行のリスト `139 MB`（Chrome `188 MB`）・
  行ごとにデザインが違う 2,000 行 `186 MB`（Chrome `213 MB`。0.87x）。`:core` の大半は文書に依らない JVM の土台（ヒープは 12〜23 MB）

### ワーカー数への依存（`font-size` の変更・GL・内蔵の簡易書体・3 回の中央値。2026-12-02 の記録）

ワーカー数を変えても時間は変わらない（旧経路は再スタイルを並列に解いたので 1 本 16.65 ms → 既定 5.61 ms だった。旧経路の記録は plan/archive/08）。
ゲームなど他の処理とコアを分け合うホストでも、この値はそのまま当てはまる。

| 文書 | ワーカー | mean ms（範囲） | p50 ms | 確保 KB/フレーム | 144Hz（6.94 ms） |
| :-- | :--: | :--: | :--: | :--: | :--: |
| varied-list-2000 | 1 | 38.87（36.45–39.11） | 38.04 | 47083 | ❌ |
| varied-list-2000 | 2 | 39.23（33.47–39.47） | 38.49 | 47083 | ❌ |
| varied-list-2000 | 4 | 39.21（37.45–39.46） | 38.29 | 47119 | ❌ |
| varied-list-2000 | 8 | 39.83（38.63–40.15） | 39.37 | 47083 | ❌ |
| varied-list-2000 | default | 40.89（37.96–41.37） | 39.02 | 47119 | ❌ |
| large-list-2000 | 1 | 9.51（8.91–9.92） | 9.06 | 13116 | ❌ |
| large-list-2000 | 2 | 9.84（9.49–9.94） | 9.46 | 13116 | ❌ |
| large-list-2000 | 4 | 9.88（9.62–9.93） | 9.40 | 13116 | ❌ |
| large-list-2000 | 8 | 9.35（8.35–9.84） | 8.88 | 13163 | ❌ |
| large-list-2000 | default | 9.79（9.42–9.88） | 9.33 | 13116 | ❌ |

### 同じ書体での Chrome との比較（`pair` の段。交互に 3 回の中央値。**取り下げ**: 区間が違う。上の M6g-0 の表を使う）

| 文書 | シナリオ | :core mean（p50・確保 KB） | Chrome | 比 | 2026-11-30 の比（順に測った値） |
| :-- | :-- | :--: | :--: | :--: | :--: |
| varied-list-2000 | inherited（gl） | 13.29（13.10・20596.0） | 3.80 | 3.50x（M3d-2 の後の 12-03 は 0.41x。上の箇条） | 12.92x |
| varied-list-2000 | child（gl） | 0.675（0.611・78.8） | 2.39 | 0.28x | 0.36x |
| varied-list-2000 | fontsize（gl） | 38.67（38.53・46611.7） | 39.81 | 0.97x | 1.86x |
| varied-list-2000 | scroll（gl） | 0.271（0.237・21.1） | 0.543 | 0.50x | 0.90x |
| large-list | hover（gl） | 0.348（0.320・62.8） | 0.449 | 0.78x | 0.99x |
| large-list | style（gl） | 0.334（0.305・52.0） | 0.407 | 0.82x | 1.07x |
| large-list-2000 | text（gl） | 0.399（0.347・69.9） | 1.20 | 0.33x | 0.40x |
| large-list-2000 | hover（gl） | 0.385（0.344・69.1） | 0.620 | 0.62x | 0.84x |
| large-list-2000 | scroll（gl） | 0.214（0.180・20.3） | 0.455 | 0.47x | 0.59x |
| large-list-2000 | child（gl） | 0.586（0.530・77.6） | 1.37 | 0.43x | 0.52x |
| large-list-2000 | fontsize（gl） | 9.41（9.32・13814.3） | 11.73 | 0.80x | 1.87x |
| showcase | scroll（gl） | 0.013（0.0099・0.7）（描画なし） | 0.176 | 0.07x | 0.09x |
| showcase | hover（gl） | 0.753（0.695・174.8） | 1.14 | 0.66x | 0.79x |
| showcase | text（gl） | 0.665（0.609・160.7） | 0.978 | 0.68x | 0.79x |
| showcase | style（gl） | 0.670（0.617・144.2） | 0.861 | 0.78x | 1.02x |
| showcase | open（gl） | 3.63（3.61・3938.6） | 5.10 | 0.71x | 0.84x |
| voidwave.html | open（gl） | 7.76（7.61・10551.4） | 12.40 | 0.63x | 0.78x |
| showcase | hover（cpu） | 0.980（0.944・241.6） | 1.65 | 0.59x | 0.68x |

- 「描画なし」は、変えたものが画面に何も起こさなかった行（showcase の `scroll` は画面の外のコンテナ）。比較に使わない。
- 2026-11-30 の比は `font` → `chrome` の順に測った値で、Chrome の揺れを含む。この日の Chrome は同じ仕事で 11-30 より 5〜20% 遅く、変更の小さい場面
  （hover・style・scroll）の比の改善の一部はその分。:core 自身は全面の font-size で 1.8 倍、継承する色の変更で 3.4 倍速くなった（M5-8・M5-10・M5-4 ④）。
- `open` の Chrome は run.js（`srcdoc` の設定 → load → レイアウトの強制）の値。幅変更（`resizeexact`）の :core は `threads`・`font` の段と同じ日の 1.30 ms。

### 実文書（同梱のデモ・テスト用の文書 5 本。GL・実書体・3 回の中央値。2026-11-30 の記録で、交互には測っていない）

| 文書 | シナリオ | :core mean ms（範囲） | p50 ms | 確保 KB/フレーム | 描いたフレーム | Chrome ms | 比 | 144Hz |
| :-- | :-- | :--: | :--: | :--: | :--: | :--: | :--: | :--: |
| surface_test.html | hover | 1.18（1.17–1.23） | 1.13 | 406.6 | 1500 | 2.32 | 0.51x | ✅ |
| surface_test.html | scroll | 0.548（0.543–0.558） | 0.517 | 98.2 | 1500 | 0.681 | 0.80x | ✅ |
| surface_test.html | text | 0.723（0.723–0.725） | 0.675 | 146.9 | 1500 | 0.755 | 0.96x | ✅ |
| surface_test.html | open | 4.59（4.47–4.89） | 4.48 | 4126.1 | 400 | 5.20 | 0.88x | ✅ |
| voidwave.html | hover | 1.38（1.37–1.59） | 1.26 | 476.8 | 1500 | 2.51 | 0.55x | ✅ |
| voidwave.html | scroll | 0.976（0.969–0.988） | 0.928 | 383.0 | 1500 | 1.81 | 0.54x | ✅ |
| voidwave.html | text | 1.09（1.07–1.10） | 0.992 | 362.1 | 1500 | 2.10 | 0.52x | ✅ |
| voidwave.html | open | 10.76（10.63–11.89） | 10.60 | 12108.6 | 400 | 13.80 | 0.78x | ❌ |
| animation_test.html | hover | 1.12（1.12–1.13） | 1.07 | 282.3 | 1500 | 2.23 | 0.50x | ✅ |
| animation_test.html | scroll | 0.616（0.613–0.624） | 0.572 | 144.8 | 1500 | 0.974 | 0.63x | ✅ |
| animation_test.html | text | 0.856（0.826–0.860） | 0.790 | 189.2 | 1500 | 1.14 | 0.75x | ✅ |
| animation_test.html | open | 5.51（5.48–5.61） | 5.37 | 6122.9 | 400 | 6.20 | 0.89x | ✅ |
| media_test.html | hover | 0.0017（0.002–0.002） | 0.0014 | 0.1 | 0（変化なし） | 0.172 | — | ✅ |
| media_test.html | scroll | 0.0099（0.009–0.011） | 0.0078 | 0.6 | 0（変化なし） | 0.157 | — | ✅ |
| media_test.html | text | 0.722（0.694–0.730） | 0.685 | 167.3 | 1500 | 0.877 | 0.82x | ✅ |
| media_test.html | open | 7.35（7.34–7.48） | 7.24 | 8329.5 | 400 | — | — | ❌ |
| machine_ui.html | hover | 0.0016（0.002–0.002） | 0.0011 | 0.1 | 0（変化なし） | 0.148 | — | ✅ |
| machine_ui.html | scroll | 0.011（0.011–0.012） | 0.0080 | 0.6 | 0（変化なし） | 0.143 | — | ✅ |
| machine_ui.html | text | 0.219（0.214–0.228） | 0.192 | 49.2 | 1500 | 0.423 | 0.52x | ✅ |
| machine_ui.html | open | 1.67（1.66–1.74） | 1.60 | 761.1 | 400 | 3.00 | 0.56x | ✅ |

- 「変化なし」の行は比較から外す。`media_test.html` の Chrome の `open`（1,817 ms）は解決できない画像・動画の読み込み待ちを含むので比べない。
- Chrome の幅変更（run.js。スタイル＋レイアウト）: showcase 0.086・surface_test 0.017・voidwave 0.342・animation_test 0.539・media_test 0.253・machine_ui 0.016 ms。

---

## 回帰の判定（内部カウンタを使わずヒープ・確保量・交互 A/B で見る）

時間は機械と負荷で揺れるため、`:core` の回帰は以下の 2 つの独立ゲートで判定する（どちらも毎回の CI で回る）。

1. **`./gradlew :core:costGate`**: 新しい JVM・ワーカー 1 本・内蔵の簡易書体・描画なし（`cpu` の行のみソフトウェア描画）で代表シナリオを測り、基準値（`core/src/bench-crossengine/costgate-baseline.txt`）と 1 フレームの確保量（±5%）と描画経路の回数（完全一致）を比べる（旧 `memo*` / `memoCeil` 判定は Phase M0 で撤去）。
   - 近道を 1 つ無効にすると赤になる（M2c より前の記録。これらの近道と切り替えの表は M2c〜M3b-4.31 で消した）: `-Pcostgate.jvmArgs=-Denderframe.ui.nochildpatch=true` で `child` の確保量が +141%・+178%、`-Denderframe.layout.notentative=true` で showcase の `text` が +1,753%、`-Denderframe.css.noshare=true` で `style` が +46%。
   - **見ていないもの**: 描画バックエンドの中（GPU の差分再生・ソフトウェアの損傷範囲）。そこは画素の一致テスト（`GlDamageParityTest` ほか）が番をする。
2. **`./gradlew :core:memoryAndLatencyGate`**: Phase M0 で新設。全再計算・差分シナリオの保持ヒープ量（MB）と同時交互 A/B 実行時間（ms および増分/全面比）のみを監視し、基準値（`core/src/test/resources/memory-latency-baseline.txt`、更新は `-Pgate.update`）の上限を超えていないかを判定する。
   - **デモの診断（ゲートではない）**: `./gradlew :core:catalogProfile -Pcatalog.args="scroll 600 [gl]"`（M3b-4.27a）がデモの `CatalogApp`（3,000 枚・1280×800・実書体）を窓なしでビューの時計（1 フレーム 16 ms）で回し、段ごとの時間とフレームの種類（静か・補間中・作り直し）ごとの平均を出す。`open 6` で開く時間、`-Pcatalog.jfr=…` で JFR。ゲートの `card-grid-3000:scrolllive` はこの場面をゲートの文書に移したもの。
   - **単体検査**: `./gradlew :core:test --tests '*ArchitectureHealthTest'` がクラス行数上限（新規 ≤ 600 行、1,000 行超クラスの増加禁止）・mutable static 上限・SCC・`:core` 純度と、プロセス共有の切り替えの表 `Shortcut`/`EngineFlags`（M0 で凍結し、M3b-4.31 で型ごと消した）が戻らないことを監視する。

---

## サーバー状態とパケット帯域（H0 → H1）

- **測定日**: 2026-10-23（H0）/ 2026-10-24（H1・番号化）
- **測定対象**: 代表的な機械 UI `Electric Crusher`（`core/src/testFixtures/resources/documents/machine_ui.html`。スロット 2 個、進捗バー、
  エネルギーバー、状態表示、電源ボタン）
- **H0（互換モード）**: サーバーの `WebSession` が DOM を持ち、初回に DOM を直列化して送り（`dom_sync`）、以後は
  `DomMutationRecord` を送る。値は `mod/src/test/resources/benchmark/server_baseline.txt` に固定し、
  `PacketBandwidthTest` が完全一致で確かめる（100 セッションのヒープを測っていた `StateMemoryBenchmarkTest` は、判定が「非負」だけだったので 2026-11-30 に消した）。
- **H1（Headless State）**: サーバーは `UIState` の Key-Value だけを持ち、初回はテンプレート ID と初期状態
  （`OpenUiS2CPacket`）、以後は変わったキーだけ（`StateDeltaS2CPacket`）を送る。`HeadlessStateBandwidthAndMemoryTest` が
  H0 との比と当初の目標（初回 400 bytes 未満・単一更新 30 bytes 未満・100 回の累計 3,000 bytes 未満）、保持 DOM ノード 0、
  100 セッションで 10MB 未満を確かめる。パケットは手で組まず、`UIStateImpl` が実際に送るものを測る。
  結果は `build/reports/headless-state-bandwidth-result.txt`。

### パケット帯域

| 項目 | H0（互換モード） | H1（Headless State） | 削減 | 当初の目標 |
| :--- | :---: | :---: | :---: | :---: |
| 初回オープン | 4,548 bytes | 101 bytes | 97.8% | < 400 bytes（達成） |
| 単一更新（2 項目） | 166 bytes | 20 bytes | 88.0% | < 30 bytes（達成） |
| 100 回の進捗更新の累計 | 16,584 bytes | 1,992 bytes | 88.0% | < 3,000 bytes（達成） |

番号化の前は単一更新 59 bytes・累計 5,892 bytes だった。インスタンス ID（`block:x,y,z`）とキー名を毎回文字列で送り、
値を `CompoundTag` で包んでいた（キーごとに名前と型、末尾に終端が付く）ため。いまは:

- インスタンスは状態ごとの番号（`wireId`、VarInt）。キーは状態ごとの辞書（`StateNbtConverter.KeyTable`、追記だけで番号を使い回さない）の番号。
  開くパケットが辞書の全体を 1 回送り、差分は前回の差分以降に増えたキーの名前だけを添える。
- 値は `VarInt 番号 + NBT の型 1 byte + 中身` を並べる（Compound で包まない）。削除は番号の一覧。
- 受信側はデコード時に番号を名前に戻すので、クライアントのハンドラとテストはキー名の `CompoundTag` のまま扱う
  （統合サーバーのメモリ接続はエンコードを通らず、送信側の値がそのまま渡る）。

単一更新 20 bytes の内訳: wireId 1 + flags 1 + 件数 1 + `progress`（番号 1 + 型 1 + double 8）+ `progress_text`（番号 1 + 型 1 + 文字列 2 + 3）。
数字はペイロードだけで、カスタムパケットの ID（`enderframelib:state_delta`）は H0 と同じく含めていない。

### サーバーのヒープと保持オブジェクト（100 セッション）

| 項目 | H0（互換モード） | H1（Headless State） |
| :--- | :---: | :---: |
| ヒープ消費量 | 約 35.6 MB（1 セッションあたり約 350 KB） | 約 0.1 MB（102,400 bytes） |
| 保持 DOM ノード数 | 3,000（1 セッション 30） | 0 |

ヒープは GC の前後の使用量の差で測るので、実行ごとに数十 KB 揺れる（H0 は 35.63〜35.66 MB を観測）。

