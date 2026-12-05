# 枝の形（2026-12-05。計画書 §1.17 決定 CC）

| 枝 | 役割 |
| :--- | :--- |
| `dev` | **既定の枝。** 開発・テスト・計測・計画書の全て。依存の要る検証（他エンジンとの比較〔Node・Chrome・Firefox・JavaFX・Playwright〕・`docs/COVERAGE.md` の生成〔Python〕・これから足すファズ〔Jazzer〕・JS が要る WPT〔GraalJS〕・macOS の CI・見本の動画）もここに置く。コミットと push はこの枝へ |
| `main` | **配布用の枝。** テストと道具を外し、エンジンと MOD の源・ビルドの設定・LICENSE・利用者向けの文書だけを持つ。M6a の alpha から、`dev` の全件緑のコミットを許す一覧で写して JDK だけのスクリプトで生成する（生成したコミットに元のコミットを記す）。直接コミットしない。それまでは `33a84756` で止める |

配布物（Maven Central と MOD の jar・POM）に依存を出さないことは、枝の形ではなくビルドの設定で守る（`verifyPublishedPoms`）。
