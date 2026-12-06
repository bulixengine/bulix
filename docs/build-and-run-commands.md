# ビルド・テスト・実行コマンド集

> 目次: [README.md](README.md)

リポジトリ直下（`enderframelib-1.21.1/`）で実行します。Windows では `./gradlew` を `gradlew.bat` に読み替えても構いません。
オフラインでは各コマンドに `--offline` を付けます。

## テスト

```bash
# CI と同等のフルビルド＋テスト（timing タグ除外は任意）
./gradlew build test

# core だけ（Minecraft 非依存の単体テスト全件。:mod〔NeoForge〕は設定されない）
./gradlew :core:test

# MOD のヘッドレスのテスト（Minecraft は起動しない）
./gradlew :mod:test

# 開発中の高速確認（slow・timing タグを除外して約 2 分）
./gradlew :core:quickTest

# 確保量と経路の回帰ゲート
./gradlew :core:costGate

# 保持ヒープ（MB）と交互 A/B 遅延（ms）の回帰ゲート（M0 新設）
./gradlew :core:memoryAndLatencyGate

# アーキテクチャ健全性（行数・可変の static・循環・純度・消した型が戻らないこと）
./gradlew :core:test --tests '*ArchitectureHealthTest'

# 単独 JVM での性能・メモリベンチマーク回帰判定（MOD）
./gradlew :mod:benchmark

# クラス名・パターンで絞る
./gradlew :core:test --tests '*StandaloneMultiClickTest'
./gradlew :core:test --tests '*StandaloneEditingTest' --tests '*StandaloneInteractionTest'

# 1 メソッドだけ
./gradlew :core:test --tests 'com.nishiyu.enderframelib.core.paint.software.StandaloneMultiClickTest.wordAndLineRanges'
```

テスト結果の XML は `core/build/test-results/test/` と `build/test-results/test/`、HTML レポートは `build/reports/tests/` に出ます。
GL / Vulkan を作れない環境では GPU 依存テストはスキップされます。Linux の CI 手順を WSL で再現する場合は `powershell -File scripts/ci-linux.ps1` を実行してください。

## スタンドアロンビューア（Minecraft なしで HTML を表示）

```bash
# GLFW の窓で表示（幅 高さ は省略可。既定 1024×768）
./gradlew :core:runViewer --args="path/to/page.html 1280 800"

# Web 上のページ
./gradlew :core:runViewer --args="https://example.com/ 1024 768"

# 窓なし（CPU 描画）で PNG に保存。--after はアニメーションが進んだあとの見た目（ms）
./gradlew :core:runViewer --args="page.html 1280 800 --png out.png --after 5000"

# リポジトリ同梱のサンプル
./gradlew :core:runViewer --args="mod/src/main/resources/data/enderframelib/enderframe_ui/voidwave.html 1280 800"

# <video> を再生する（Java 25 のデスクトップのモジュール。HTML のディレクトリの下のローカルの動画と http(s) の動画、音は javax.sound.sampled）
# Windows は Win32 の窓（FFM）に CPU で描く（GLFW・GL の LWJGL を使わない）。他の OS は GLFW の窓
./gradlew :core-desktop:runViewer --args="path/to/page.html 1280 800"
```

`:core:runViewer` は動画の復号の口を持たないので、`<video>` には「この環境では再生できない」と描く。

## テストサイト（ライブラリだけで動くデモ）

表は多彩な HTML / CSS アニメーション、裏は Java が DOM を操作します（`core/demo/`）。
Java 側は時計・カウンタ・進捗バー・ログの追加と削除・表の書き換え・フォームのイベント・1 593 セルのグリッドの波を動かします。

```bash
# 窓で表示（ホイールでスクロール。全面が白・黒・赤に変わる区画あり）
./gradlew :core-desktop:runShowcase

# 窓なしで PNG（先頭に 幅 高さ を付けると縦長に全体を撮れる）
./gradlew :core-desktop:runShowcase --args="1280 7600 --png showcase.png --after 3000"
```

窓での操作の全体は [standalone-viewer.md](standalone-viewer.md) を参照。主な操作:

| 操作 | 動作 |
|:---|:---|
| ダブルクリック（テキスト欄） | 単語を選択 |
| トリプルクリック | 1 行欄は全体、textarea は行を選択 |
| `Tab` / `Shift+Tab` | フォーカス移動 |
| `Ctrl+A` / `C` / `X` / `V` | 全選択・コピー・切り取り・貼り付け |
| ホイール | スクロール |
| 窓を閉じる | 終了 |

## ビルド・配布

```bash
# core 単体ライブラリの jar（core/build/libs/enderframelib-core-<version>.jar）
./gradlew :core:jar

# エンジンのモジュール（:core / :core-gl / :core-vulkan / :core-lwjgl / :core-desktop）を ./build/repo へ公開
./gradlew publishMavenJavaPublicationToLocalRepoRepository

# 公開物（POM・独立消費者プロジェクト）の整合検査
./gradlew :core:verifyPublishedModules

# Mod 本体（core 群のクラスを同梱した jar。mod/build/libs）
./gradlew :mod:build
```

## Minecraft（NeoForge）

```bash
# 開発クライアントを起動（IDE では「mod - Client」）
./gradlew :mod:runClient

# 計測用のクライアントを起動（IDE では「mod - Client (Profile)」）。30 秒ごとに FPS と段ごとの表をログへ出す
#   -PefQuickPlay=<ワールド名>  そのワールドへ直接入る
#   -PefProfile=N               N 回目の表を出したところでゲームを閉じる（自動計測用）
#   -PefJvm=k=v,k=v             描画のスイッチを渡す
./gradlew :mod:runProfileClient -PefQuickPlay=efperf_bench -PefProfile=3

# 開発サーバーを起動
./gradlew :mod:runServer

# サーバー側ライフサイクルの GameTest を実行
./gradlew :mod:runGameTestServer
```

## 便利なもの

```bash
# タスク一覧
./gradlew tasks --all

# キャッシュを使わず作り直す
./gradlew clean test --rerun-tasks

# 変更の確認（git）
git status
git diff --stat
```
