# 道具の案内

直下にあるのは、開発者が手で打つ 4 つだけ。ほかは役割ごとのフォルダーに置く。どれもリポジトリ直下で走らせる。

| 打つもの | いつ |
| :--- | :--- |
| `powershell -File scripts/ci-linux.ps1 [-CiGates \| -Full]` | push の前。WSL の Linux で CI と同じ手順を回す（Linux の中からは `bash scripts/ci-linux.sh`） |
| `powershell -File scripts/ab-gate.ps1` | 速くなった・遅くなったと言う前。古い版と今の版を交互に測る |
| `powershell -File scripts/install-hooks.ps1` | clone ごとに 1 回。push の前の検査を有効にする |

| フォルダー | 中身 | 使うとき |
| :--- | :--- | :--- |
| `continuous-integration/` | CI と `ci-linux.sh` が呼ぶ部品: 画面の無い X・Weston の中で回す、中断した試験を数える、失敗を 1 か所に集める | CI の手順を変えるとき |
| `chrome-recordings/` | 実機の Chrome を動かし、結果の表を `core/src/test/resources/chrome_comparison` へ書く（1 つの表に 1 つのスクリプト） | Chrome と比べる試験に場合を足すとき |
| `web-platform-tests/` | WPT の分母の選び直し・夜間の検査・GraalJS での実行（`wpt-js`）・頁ごとの画素の比較（`wpt-page-diff`） | WPT の版を上げるとき・合格の一覧を調べるとき |
| `file-generation/` | リポジトリに置く生成物（GL・Vulkan・Wayland の呼び出しの部品・行分割の表・動画の見本）を作り直す | 使う関数やプロトコルを足すとき |
| `documentation/` | 網羅率の文書（`gen-coverage.py`）と、利用ガイドのサイト（`docs-site`） | 対応する機能が増えたとき |
| `release/` | 配布候補の発行と検査（`publish-candidate.sh`・`consumer-check`）・配布用の枝の生成・Maven Central へ送る・名前の変わった公開のパッケージを利用者のコードで直す（`renamed-packages`） | 版を出すとき |
| `code-inspection/` | 本体のソースから、中身の同じメソッドを探す | 二重の表現を片付けるとき |

計測の道具は `core/src/benchmark`（[案内](../core/src/benchmark/README.md)）にある。
