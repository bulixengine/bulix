# 計測の案内

エンジンの速さ・メモリ・確保量を測る物は、全てこのフォルダーにある。公開物にも試験にも入らない。タスクの定義は
[`gradle/core-benchmarks.gradle`](../../../gradle/core-benchmarks.gradle)、数値の読み方と結果は [`docs/BENCHMARK.html`](../../../docs/BENCHMARK.html)。

## 何を知りたいか → 何を走らせるか

| 知りたいこと | タスク | 入口（`java/io/github/bulixengine/benchmark/`） |
| :--- | :--- | :--- |
| 確保量・経路の回数・読み込むクラスが増えていないか（合否） | `:core:costGate` | `regression_gates/CostGateMain` |
| 起動が公開済みの版より遅くなっていないか（合否） | `:core:startupGate` | `regression_gates/StartupGateMain` |
| 保持ヒープ・増分の効き・1 フレームの時間が上限の内か（合否） | `:core:memoryAndLatencyGate` | `regression_gates/MemoryAndLatencyGate` |
| 1 フレームのどの段が重いか | `:core:profile` | `stage_profiling/FineProfileMain`・`PipelineProfileMain` |
| デモの一覧の画面のどの段が重いか | `:core:catalogProfile` | `stage_profiling/CatalogProfileMain` |
| 保持ヒープを何が持っているか | `:core:heapBreakdown` | `java/io/github/bulixengine/core/l5_host/live_view/V3HeapBreakdownMain`（ビューの非公開の欄を読むので、そのパッケージに置く） |
| 冷えた JVM の起動と AOT キャッシュの効き | `:core:coldStartAb` | `cold_start/ColdStartAbMain` |
| 配る形の単体のアプリの、窓と中身が出るまで | `:core-desktop:packagedStartAb` | `core-desktop/src/benchmark` の `app_start/PackagedStartMain` |
| 1 段だけの速さ（JMH） | `:core:jmh` | `microbenchmarks/` |
| Chrome ほかのエンジンとの差 | [`other_engines/run-matrix.sh`](other_engines/README.md) | `engine_comparison/CompareRunMain` |
| プロセスの全体のメモリ | `other_engines/run-matrix.sh … rss` | `process_memory/RssProbeMain` |
| 古い版より速いか（交互 A/B） | `scripts/ab-gate.ps1` | `stage_profiling/FineProfileMain` |
| ゲームの画面（3D と HUD）のスレッドごとの費用 | `:core-desktop:voxelBench` | `core-desktop/src/benchmark` の `game_play/VoxelBench` |
| 論文の実験 | [`paper_experiments/`](paper_experiments/README.md) の手順 | `paper_experiments/` |

## 置き場

| フォルダー | 中身 |
| :--- | :--- |
| `java/` | Java の計測。1 つの目的が 1 つのフォルダーで、`package-info.java` に入口を書く |
| `baselines/` | 合否を出す 3 つの検査の基準の値（`cost-per-frame.txt`・`start-up.txt`・`memory-and-latency.txt`） |
| `other_engines/` | Chrome・Edge・Firefox・Swing・JavaFX の側のスクリプト（Node・Chrome が要る） |
| `paper_experiments/` | 論文の実験の頁と Playwright の側 |

## 足すとき

- 検査（合否を出すもの）は、`regression_gates` に「測る・比べる・知らせる」を呼ぶだけの取りまとめを置き、中身は下のフォルダーに置く。
- 新しい JVM で測るなら `ChildJvm`、代表の値は `Median`、文書は `workloads/Workloads`、描かない描画器は `test_support/NoPaintRenderer` を使う。
- 時間の主張は交互 A/B だけでする（絶対の値はセッションで ±40% ずれる）。
