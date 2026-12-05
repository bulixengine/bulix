# 計測の道具（本筋に残すもの）

エンジンは依存 0 を目指すので（[機能拡張の計画書](../../../docs/plan/ENGINE_FEATURE_PLAN.md) §5 の 9）、Node・Chrome・JavaFX が要る他エンジンとの比較の道具
（`run-matrix.sh`・`trace.js`・`rss.js`・`run.js`・`FxBench.java` ほか）と、その結果の表を作るスクリプトは、本筋へ合流させない検証だけの枝 `verify` に置いた
（2026-12-05）。枝は本筋を取り込んで同じ版の `:core` を測り、値は [`docs/BENCHMARK.md`](../../../docs/BENCHMARK.md) に記録だけする（Chrome との比の GA の
判定〔本流の決定 BG〕も枝で測った値で行う）。本筋に置くのは JDK だけで動くもの。

| ファイル | 内容 |
| :--- | :--- |
| `costgate-baseline.txt` | 回帰ゲート `./gradlew :core:costGate` の基準値（1 フレームの確保量と近道の経路の回数。時間は見ない） |
| `SwingBench.java` | `java SwingBench.java`（JDK 21）。500 行の JLabel リストと JEditorPane |
| `run-fine.sh` | `FineProfileMain` を文書 × シナリオ × 描画器で `REPS` 回ずつ回し、`RESULT` 行をログに溜める（表にする `summarize-fine.js` は枝） |
| `px27/` | 作者の論文の比較の道具（Playwright が要る。扱いは作者が決める） |

`:core` 側は `./gradlew :core:jmh -Pjmh.args="-f 1 -wi 3 -i 5 -prof gc"` と
`./gradlew :core:profile -Pprofile.main=com.nishiyu.enderframelib.bench.FineProfileMain -Pprofile.args="<scenario> <doc> <frames> <null|cpu|gl>"`
（doc は `showcase` / `large-list` / `large-list-N`）。同じ書体で比べるときは `-Pprofile.font=Arial`、ワーカー数は `-Pthreads=N`。
プロセスのメモリの `:core` の側は `RssProbeMain`（`core/src/jmh`）。
