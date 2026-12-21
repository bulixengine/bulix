# docs 目次

エンジン（`:core` 系）の文書はこのディレクトリ、Minecraft の MOD（`mod/`。単独のビルド）の文書は [../mod/docs/](../mod/README.md) にある。

## 使う人向け

| 文書 | 言語 | 内容 |
|:---|:---:|:---|
| [../core/README.md](../core/README.md) | EN | 単体エンジン（`:core` 系）の導入・Gradle の設定・コンパイルできるコード例 |
| [standalone-viewer.md](standalone-viewer.md) | JA | Minecraft なしで HTML を窓／PNG に出す・デモの実行・ホストの組み込み方 |
| [migration.md](migration.md) | EN | 移行メモ・破壊的変更 |

## 開発する人向け

| 文書 | 内容 |
|:---|:---|
| [../CONTRIBUTING.md](../CONTRIBUTING.md) | 開発環境とコマンド集（ビルド・テスト・ゲート・MOD の起動・公開）・規約（言語・コメント・テスト・ゴールデンの更新）・枝（`dev` と `main`）・コミットの形 |
| [ARCHITECTURE.md](ARCHITECTURE.md) | 構造・層の責務・アーキテクチャのラチェット |
| [duplication-audit/README.md](duplication-audit/README.md) | 本番 Java の重複調査。削減候補と優先順、変更時の確認先、メソッド本体の一致一覧と再集計手順 |
| [ENGINE_ALGORITHMS.md](ENGINE_ALGORITHMS.md) | L1〜L5 の中核のデータ構造とアルゴリズムの解説（時間・空間の計算量つき） |
| [BENCHMARK.md](BENCHMARK.md) | 公開している性能値（今の経路）・回帰の判定の仕方・サーバー状態のパケット量（旧経路の記録は `plan/archive/08`） |
| [COVERAGE.md](COVERAGE.md) | 対応範囲（HTML 要素・CSS プロパティの拡充率と相互作用の分類）とブラウザとの差異の台帳（`WebFidelityTest` が読む） |
| [plan/ENGINE_REARCHITECTURE_PLAN.md](plan/ENGINE_REARCHITECTURE_PLAN.md) | **現行の計画書**（Engine v3。§0 現在地・§3 優先順位表・§4 KPI・§5 運用ルール） |
| [plan/ENGINE_FEATURE_PLAN.md](plan/ENGINE_FEATURE_PLAN.md) | **GA の後の機能拡張の計画**（独立トラック P1〜P8: 起動とメモリ・並列化・GA の後のホスト〈X11・macOS〉・リポジトリの Core 主体化・汎用ツールキット化・3D・他エンジンとの比較と WPT・開発体験。GA の前に要る段〈純 Java の書体・ホスト・動画〉は本流の M6 へ移した。§0 現在地・§2 優先順位表・§4 KPI） |
| [plan/ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md](plan/ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) | 旧計画の経緯と計測・持ち越す知見（付録 5.A）。`plan/archive/` の索引を兼ねる |

`plan/archive/` は過去の計画と記録の原文（読み物であり、指示ではない）。MOD 時代の旧計画 `REFACTORING_PLAN.md` は
`plan/archive/00_refactoring_plan_mod_era.md`、旧経路の性能の記録（旧 BENCHMARK.md の前半）は `plan/archive/08_benchmark_old_path.md` にある。原文のまま保存しているので、中のリンクは当時のパスを指す。

## 読む順の目安

- **単体の Java アプリ・ゲームエンジンで使う（Minecraft なし）**: [../core/README.md](../core/README.md) → [standalone-viewer.md](standalone-viewer.md)
- **Minecraft の MOD（NeoForge）から使う**: [../mod/README.md](../mod/README.md)（MOD の文書の目次）
- **エンジンに手を入れる**: [../CONTRIBUTING.md](../CONTRIBUTING.md) → [plan/ENGINE_REARCHITECTURE_PLAN.md](plan/ENGINE_REARCHITECTURE_PLAN.md) の §0 → [ARCHITECTURE.md](ARCHITECTURE.md)

## リポジトリの構成

```text
README.md  CONTRIBUTING.md  LICENSE  NOTICE   入口・規約・ライセンス
core/         (:core)        エンジン本体（Java 21。Minecraft・OpenGL・Vulkan・LWJGL に依存しない。純 Java の書体）
core-gl/      (:core-gl)     OpenGL 3.2 の描画器（GL の口 GlApi だけを呼ぶ。LWJGL・FFM に依らない）
core-lwjgl/   (:core-lwjgl)  LWJGL 版の GL の口・GLFW のコンテキストと窓・StandaloneViewer（仮の名前。MOD と Java 21 の利用者向け）
core-vulkan/  (:core-vulkan) Vulkan 1.1 の描画器（Java 25。Vulkan のローダを FFM で呼ぶ）
core-desktop/ (:core-desktop) Java 25 のデスクトップのモジュール（OS を FFM で呼ぶ。Win32 の窓と WGL・動画と音の OS のデコーダ）
mod/                         NeoForge 1.21.1 の MOD（エンジンの利用者の 1 つ。単独の Gradle のビルド）。文書は mod/docs/
docs/                        エンジンの文書（このディレクトリ）。計画書は docs/plan/
scripts/                     CI・計測・コード生成の補助（ci-linux.ps1・ab-gate.ps1・GenGlBindings.java ほか。CSS プロパティの生成は core/src/cssgen と Gradle）
gradle/                      wrapper と、モジュール間で共有する適用スクリプト
build/repo/                  公開物の出力先（./gradlew :core:verifyPublishedModules ほか。追跡しない）
```