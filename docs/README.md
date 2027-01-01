# docs 目次

エンジン（`:core` 系）の文書。Minecraft の MOD（EnderFrameLib）の文書は [MOD のサイト](https://nishiyu24.github.io/EnderFrameLib/) にある。

## 使う人向け

[GitHub Pages でガイドを読む・検索する](https://bulixengine.github.io/bulix/) · [手元でプレビューする](../scripts/documentation/docs-site/README.md)

HTML はブラウザーで直接開けます。Java のコード例は `core/README.md` で検査します。

| 文書 | 言語 | 内容 |
|:---|:---:|:---|
| [../core/README.md](../core/README.md) | EN | 単体エンジン（`:core` 系）の導入・Gradle の設定・コンパイルできるコード例 |
| [standalone-viewer.html](standalone-viewer.html) | JA | Minecraft なしで HTML を窓／PNG に出す・デモの実行・ホストの組み込み方 |
| [migration.html](migration.html) | EN | 移行メモ・破壊的変更 |
| [HTML・CSS 対応表](COVERAGE.html) | JA | プロパティ、要素、ブラウザと異なる挙動を検索 |
| [Minecraft MOD の導入](https://nishiyu24.github.io/EnderFrameLib/minecraft.html) | EN | NeoForge 1.21.1 で最初の画面を開く |
| [ゲーム内コマンド](https://nishiyu24.github.io/EnderFrameLib/commands.html) | JA | 画面、HUD、データパックの操作 |

## 開発する人向け

| 文書 | 内容 |
|:---|:---|
| [../CONTRIBUTING.md](../CONTRIBUTING.md) | 開発環境とコマンド集（ビルド・テスト・ゲート・公開）・規約（言語・コメント・テスト・ゴールデンの更新）・枝（`dev` と `main`）・コミットの形 |
| [ARCHITECTURE.html](ARCHITECTURE.html) | 構造・層の責務・アーキテクチャのラチェット |
| [ENGINE_ALGORITHMS.html](ENGINE_ALGORITHMS.html) | L1〜L5 の中核のデータ構造とアルゴリズムの解説（時間・空間の計算量つき） |
| [BENCHMARK.html](BENCHMARK.html) | 公開している性能値（今の経路）・回帰の判定の仕方・サーバー状態のパケット量（旧経路の記録は `plan/archive/08`） |
| [低性能 PC での測定](LOW_END_PC_MEASUREMENT.html) | 準備、測定条件、結果の保存 |
| [COVERAGE.html](COVERAGE.html) | 対応範囲（HTML 要素・CSS プロパティの拡充率と相互作用の分類）とブラウザとの差異の台帳（`WebFidelityTest` が読む） |
| [plan/ENGINE_REARCHITECTURE_PLAN.md](plan/ENGINE_REARCHITECTURE_PLAN.md) | **現行の計画書**（v2.0.0 GA まで。§0 現在地・§1.2 直す不具合・§2.5 公開 API の契約・§3.1 優先順位・§4 検証と KPI・§5 運用ルール） |
| [plan/ENGINE_FEATURE_PLAN.md](plan/ENGINE_FEATURE_PLAN.md) | **GA の後の機能の候補**。番号を付けず、優先順位だけを持つ（起動と並列化・X11 と macOS のホスト・部品とアクセシビリティ・開発ツール・他エンジンとの比較と WPT）。行うと決めたら再設計計画へ移す |
| [plan/stages/README.md](plan/stages/README.md) | **段の一覧と、変更の記録**。何をどう変えたか、なぜか、何と引き換えにしたかを段ごとに読む |
| [plan/ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md](plan/ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) | 旧計画の経緯と計測・持ち越す知見（付録 5.A）。`plan/archive/` の索引を兼ねる |

`plan/archive/` は過去の計画と記録の原文（読み物であり、指示ではない）。MOD 時代の旧計画 `REFACTORING_PLAN.md` は
`plan/archive/00_mod_refactoring_plan_2026-11-27.md`、旧経路の性能の記録（旧 BENCHMARK.md の前半）は `plan/archive/08_old_path_benchmark_2026-12-06.md` にある。原文のまま保存しているので、中のリンクは当時のパスを指す。

## 読む順の目安

- **単体の Java アプリ・ゲームエンジンで使う（Minecraft なし）**: [../core/README.md](../core/README.md) → [standalone-viewer.html](standalone-viewer.html)
- **Minecraft の MOD（NeoForge）から使う**: [MOD のサイト](https://nishiyu24.github.io/EnderFrameLib/)
- **エンジンに手を入れる**: [../CONTRIBUTING.md](../CONTRIBUTING.md) → [plan/ENGINE_REARCHITECTURE_PLAN.md](plan/ENGINE_REARCHITECTURE_PLAN.md) の §0 → [ARCHITECTURE.html](ARCHITECTURE.html)

## リポジトリの構成

```text
README.md  CONTRIBUTING.md  LICENSE  NOTICE  THIRD_PARTY_LICENSES.txt   入口・規約・ライセンス
core/         (:core)        エンジン本体（Java 21。Minecraft・OpenGL・Vulkan・LWJGL に依存しない。純 Java の書体）
core-gl/      (:core-gl)     OpenGL 3.2 の描画器（GL の口 GlApi だけを呼ぶ。LWJGL・FFM に依らない）
core-lwjgl/   (:core-lwjgl)  LWJGL 版の GL の口・GLFW のコンテキストと窓・StandaloneViewer（仮の名前。MOD と Java 21 の利用者向け）
core-vulkan/  (:core-vulkan) Vulkan 1.1 の描画器（Java 25。Vulkan のローダを FFM で呼ぶ）
core-desktop/ (:core-desktop) Java 25 のデスクトップのモジュール（OS を FFM で呼ぶ。Win32 の窓と WGL・動画と音の OS のデコーダ）
docs/                        エンジンの文書（このディレクトリ）。計画書は docs/plan/
scripts/                     CI・計測・コード生成の補助（ci-linux.ps1・ab-gate.ps1・GenGlBindings.java ほか。CSS プロパティの生成は core/src/main/generators/css_properties と Gradle）と、配布用の枝・公開の道具（MakeDistribution.java・CentralBundle.java・distribution/）
gradle/                      wrapper と、モジュール間で共有する適用スクリプト
build/repo/                  公開物の出力先（./gradlew :core:verifyPublishedModules ほか。追跡しない）
```
