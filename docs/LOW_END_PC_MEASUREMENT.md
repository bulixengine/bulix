# 低性能 PC での計測の手順（M6g-1）

内蔵 GPU の低性能 PC で、エンジン（:core）と Chrome を同じ文書・同じ入力で交互に測り、CPU 描画と GPU 描画の両方の値と機械の記録を持ち帰るための手順。結果は計画書 §4.6 の低性能 PC の行と、M8-22・M9-5 の優先順位に使う（計画書 [M6g-1](plan/ENGINE_REARCHITECTURE_PLAN.md#m6g-1)）。比べ方の詳細は [比較手順](../core/src/bench-crossengine/README.md)。

測るのは 1 本のスクリプト `scripts/lowend-measure.ps1` で、次を自動で行う。

1. 機械の記録（CPU・コア数・メモリと各モジュール・GPU とドライバ・解像度とリフレッシュレート・画面の拡大率・電源・OS・Java/Node/Chrome の版・リポジトリの版）を `env.txt` と `env.json` に書く。
2. 計測用のクラスパスを作る（`gradlew :core:profileClasspath`）。
3. 全場面の**表示の照合**（時間を測らない別の実行。要素の矩形と画面の升の色を両側で比べ、違う場面は比べない）。
4. **時間の計測**（場面ごとに :core と Chrome を交互に 3 回ずつ）。GL の全場面に CPU 描画の写し（`…/cpu`）を足し、CPU・GPU の両方を測る。
5. 結果を 1 つの zip にまとめる。

計測中は PC がスリープしないようにする（終わると元に戻す）。

## 1. 用意するもの

| もの | 版・条件 | 確かめ方 |
| --- | --- | --- |
| Windows 10 / 11 | 64 bit | — |
| Git for Windows | Git Bash が `C:\Program Files\Git\bin\bash.exe` に入る（別の場所なら `-Bash <bash.exe のパス>`） | `git --version` |
| JDK | 21 以上（`java` が PATH にある） | `java -version` |
| Node.js | 22 以上（Chrome の側が組み込みの WebSocket を使う） | `node --version` |
| Google Chrome | 安定版。`C:\Program Files`・`C:\Program Files (x86)`・ユーザー単位（`%LOCALAPPDATA%\Google\Chrome\Application`）の順に探す。別の場所なら環境変数 `CHROME_BIN` | `chrome://version` |
| ディスク | 空き 5 GB 程度（Gradle の取得とビルド） | — |
| ネットワーク | 初回の Gradle の取得だけ | — |

リポジトリは `dev` の枝を取得する（`git clone` の後に `git checkout dev`。既に取得済みなら `git pull`）。

## 2. 測る前の準備（値の揺れを減らす）

- **AC 電源につなぐ**（ノート PC）。電源プランは既定のまま（「バランス」など。変えたら記録に残るので、そのままでよい）。
- 外付けのモニターは外し、内蔵の画面 1 枚にする（GPU の値が変わる）。画面の拡大率は既定のまま。
- 他のアプリ（ブラウザー・チャット・クラウド同期・ゲームのランチャー）を閉じる。
- Windows Update を一時停止する（設定 → Windows Update → 更新の一時停止）。ウイルス対策の定期スキャンが走っていないこと。
- 計測中は **PC を触らない**（マウスも動かさない）。Chrome の窓が開いては閉じるが正常。

## 3. 動作の確認（約 5 分。初回はビルドで +数分）

PowerShell をリポジトリの直下で開き、次を走らせる。

```powershell
powershell -ExecutionPolicy Bypass -File scripts\lowend-measure.ps1 -Smoke
```

`showcase/hover/gl` と `showcase/hover/cpu` の 2 場面だけを測る。最後に `Send this file back: …\build\lowend-<日時>.zip` と出れば成功。

- `NG: …` と出たら、その行の前提（Java・Node・Git Bash・Chrome）を入れ直す。
- 初回は Gradle の取得とビルドで数分余計にかかる。

## 4. 本番の計測

```powershell
powershell -ExecutionPolicy Bypass -File scripts\lowend-measure.ps1
```

- 所要時間の目安: 開発機（Core i9-12900K・71 場面）で **約 48 分**（表示の照合 4 分＋交互の計測 1 回 15 分 × 3）。低性能 PC ではその 1.5〜3 倍（1〜2.5 時間）を見込む（2026-12-18 の Surface Pro 8〔i7-1185G7・Iris Xe〕は 72 分）。途中で止めずに待つ。
- 進み具合は出力のディレクトリの `progress.txt` に追記される（`pair check done`＝表示の照合の終わり、`pair rep N done`＝N 回目の終わり、`all done`＝全部の終わり）。
- 時間が足りないときは、GPU 描画だけに絞れる（CPU 描画の写しを省く。40 場面で所要は 6 割ほど）:

  ```powershell
  powershell -ExecutionPolicy Bypass -File scripts\lowend-measure.ps1 -GpuOnly
  ```

その他の引数:

| 引数 | 意味 |
| --- | --- |
| `-Out <dir>` | 出力のディレクトリ（既定 `build\lowend-<日時>`） |
| `-Reps <n>` | 交互の回数（既定 3。減らすと比の中央値が揺れる） |
| `-Scenarios "<場面 …>"` | 場面を空白区切りで絞る（一覧は `CompareRunMain list`） |
| `-Audit` | 続けて `CompareRunMain audit`（Grid・兄弟セレクタ・GPU 作業層・差分描画・静止の負荷）も回す |
| `-Bash <path>` | Git Bash の場所 |

## 5. 持ち帰るもの

最後に表示される **`build\lowend-<日時>.zip`** を 1 つ持ち帰る（数 MB）。中身:

| ファイル | 中身 |
| --- | --- |
| `env.txt` / `env.json` | 機械の記録 |
| `pair.md` | 場面ごとの Chrome 比（全スレッドの CPU 時間・壁時計・確保）と表示の照合の表 |
| `pair.jsonl` | 全ての試行と照合の生の記録（後で集計し直せる） |
| `pair-png/` | 照合に使った代表のフレームの画面写し（両側） |
| `progress.txt` / `lowend.log` / `pair-err.log` | 進み具合とエラーの記録 |

zip には個人の情報は入らない（機械の型番・OS の版・ドライバの版・リポジトリの版だけ）。

## 6. 困ったとき

| 症状 | 対処 |
| --- | --- |
| `スクリプトの実行が無効` と出る | `-ExecutionPolicy Bypass` を付けて走らせる（上のとおり） |
| `gradlew :core:profileClasspath failed` | ネットワークにつないで再実行。JDK が 21 以上か確かめる |
| `pair.md was not written` | `pair-err.log` を見る。Chrome が起動しないなら `CHROME_BIN` に chrome.exe のパスを入れる |
| 途中で止まった・止めた | 同じ `-Out` を付けて再実行すると、クラスパスの写しを使い回して最初から測り直す（途中から再開はしない） |
| `WARNING: not on AC power` | 充電器をつないで測り直す（値は残るが、記録に「電池」と残る） |
| 表示の照合の表で「違う」になった場面 | そのまま持ち帰る（その場面は比べない。原因を開発側で調べる） |
