# EnderFrameLib への貢献

## 開発環境

- JDK 21 と JDK 25（モジュールごとに `java.toolchain` で固定。`:core`・`:core-gl`・`:core-lwjgl` と MOD は 21、FFM を使う
  `:core-vulkan`・`:core-desktop` は 25。入っていなければ Gradle が取得する）
- MOD（`mod/`）だけ: Minecraft 1.21.1 / NeoForge 21.1.248 / ModDevGradle 2.0.148

リポジトリの主役は Minecraft に依存しない UI エンジン（`:core`・`:core-gl`・`:core-lwjgl`・`:core-vulkan`・`:core-desktop`。
各モジュールの中身は [ARCHITECTURE.html](docs/ARCHITECTURE.html) §1）で、ルートは
プラグインを持たない素の Gradle。NeoForge の MOD は利用者の 1 つとして `mod/` にあり、エンジンのビルドに含めない**単独の Gradle のビルド**
（`mod/settings.gradle`・自分の wrapper。M6f-7H-5）。MOD はエンジンのチェックアウトを参照せず、公開したエンジンの成果物
`bulix-{core,gl,lwjgl}` を版（`mod/gradle.properties` の `bulix_version`）だけで引き、配布 JAR には jarJar で JAR ごと内包する。
エンジンのタスクは NeoForge・Minecraft の準備を走らせない（`ModIsolationTest#theEngineBuildDoesNotIncludeTheMod` が番をする）。

リポジトリ直下で実行する（Windows では `./gradlew` を `gradlew.bat` に読み替えてよい。オフラインでは `--offline` を付ける）。
単体ビューアとデモの実行は [docs/standalone-viewer.html](docs/standalone-viewer.html)。

```bash
# テスト
./gradlew build test               # CI の full-tests と同じ経路（全プロジェクト。性能ベンチはスモーク動作のみ・実時間閾値では落とさない）
./gradlew :core:quickTest          # 開発中の確認。slow・timing を外した :core のテストを並列で
./gradlew :core:test               # Minecraft 非依存の :core の全件。slow を含み、timing は後から直列
./gradlew :core:test --tests '*StandaloneMultiClickTest'       # クラス名・パターンで絞る（--tests は重ねられる）
./gradlew :core:test --tests '*ArchitectureHealthTest'         # 構造の番人（行数・可変の static・循環・純度・消した型が戻らないこと）
./gradlew :core-gl:test            # GL の描画器の試験（GoldenFrameTest・GpuBaselineTest ほか。GPU の無い機械では自分で中断する）
./gradlew :core-desktop:test --tests '*JpmsDescriptorTest'    # 5 成果物の明示の JPMS（記述子・export・requires・サービス・モジュールパスでの描画）
./gradlew :core:costGate           # 確保量と描画経路の回数の回帰ゲート（直列）
./gradlew :core:memoryAndLatencyGate   # 保持ヒープ（MB）と交互 A/B の遅延（ms）の回帰ゲート（直列）
bash scripts/mod-standalone.sh     # MOD をチェックアウトの外へ写し、公開したエンジンだけで build（試験込み）と両方の GameTest サーバー
EFL_BULIX_CANDIDATE=2.0.0-rc.2 bash scripts/mod-standalone.sh   # 同じことを発行済みの候補で（manifest.tsv と SHA-256 を照合。MOD の JAR と内包の SHA-256 を mod-candidate.tsv へ）

# Minecraft（NeoForge）: MOD は mod/ で自分の wrapper を使う。エンジンは先にローカル Maven へ公開する
./gradlew publishForMod            # bulix-{core,gl,lwjgl} を ~/.m2 へ（エンジンを直したら毎回。別の置き場所は MOD に -Pbulix.repo=<ディレクトリか URL>）
cd mod
./gradlew test                     # MOD のテスト（Minecraft を起動しないヘッドレスのテスト。配布 JAR の検査 ModJarPackagingTest を含む）
./gradlew runGameTestServer        # サーバー側ライフサイクルのゲームテスト（ソース）
./gradlew runPackagedGameTestServer   # 同じゲームテストを配布 JAR（jarJar）を mods/ から読んで
./gradlew runClient                # 開発クライアント（IDE では「Client」。IntelliJ では mod/ を Gradle のプロジェクトとして繋ぐ）
./gradlew runPackagedClient        # 配布 JAR だけを mods/ から読むクライアント
./gradlew runProfileClient -PefQuickPlay=<ワールド名> -PefProfile=3   # 計測用。30 秒ごとに FPS と段ごとの表をログへ出す
                                   # （-PefProfile=N は N 回目の表でゲームを閉じる、-PefJvm=k=v,k=v は描画のスイッチ）
./gradlew runServer
./gradlew build                    # エンジンの 3 JAR を jarJar で内包した MOD の JAR（mod/build/libs）
cd ..

# ビルド・配布
./gradlew :core:jar                # core 単体の jar（core/build/libs）
./gradlew publishMavenJavaPublicationToLocalRepoRepository   # エンジンのモジュールを ./build/repo へ
./gradlew :core:verifyPublishedModules   # 公開物の POM・JAR の中身の検査と、build/repo の POM と JAR だけを見る外部利用例（scripts/consumer-check）を
                                         # クラスパス・モジュールパス × JDK 21（core・core+gl+lwjgl）・25（core+gl+vulkan+desktop）の 6 通りで回す
./gradlew -p scripts/consumer-check windowChecks -Pbulix.version=<版>   # Windows: GLFW・Win32 の実窓を開き、駆動（window-drive.ps1）の入力で初回表示・クリック・更新・終了を確かめる（窓に触れない）
./gradlew :core:wptJsSmoke               # GraalJS で WPT の原文を回す（単独のビルド scripts/wpt-js。build/repo の公開物だけを読む）
bash scripts/publish-candidate.sh <版>   # 配布候補: クリーンな作業木から空の置き場所 build/candidates/<版> へ 1 度だけ発行し、検査と外部利用例を回す（同じ版を上書きしない）
```

テスト結果の XML は `core/build/test-results/`・`mod/build/test-results/`（`scripts/mod-standalone.sh` では作業場所の `mod/build/`）、HTML のレポートは各プロジェクトの `build/reports/tests/` に出る。
GL / Vulkan を作れない環境では GPU に依るテストは飛ばされる。

`mod/run/`・`.idea/`・`build/`（公開物の出力先 `build/repo/` を含む）・`mod/src/generated/` は追跡しない。
生成物やワールドデータをコミットに混ぜないこと。

---

## 言語の規約

| 対象 | 言語 |
|---|---|
| 識別子（クラス・メソッド・フィールド・定数） | **英語** |
| 公開 API（`api/` パッケージ）の Javadoc | **英語** |
| 内部実装のコメント・Javadoc | **日本語**（既存コードに合わせる） |
| `README.md`・`NOTICE`・公開されるドキュメント | **英語** |
| `CONTRIBUTING.md` と `docs/` の開発ドキュメント（`ARCHITECTURE.html`・`BENCHMARK.html`・`COVERAGE.html`・計画書） | **日本語** |
| コミットメッセージ | 日本語（件名は `type(scope): 要約 (計画書の ID)`。下の「コミットとプルリクエスト」） |

`api/` を英語にしているのは、このライブラリに対してコンパイルする他 Mod の
作者が最初に読む場所だから。内部実装は日本語のままで構わないが、
**同じファイルの中で言語を混ぜない**こと。

既存ファイルを触るときは、そのファイルの言語に合わせる。
言語の置き換えだけを目的とした差分は作らない（レビューの邪魔になる）。

---

## コメントの書き方

実装を言い直すコメントは書かない。書くのは次の 3 種類だけ。

1. **なぜそうなっているか** — 自明でない判断の理由。
2. **何が壊れていたか** — 修正したバグと、素直な書き方に戻すと再発する理由。
   既存コードにこの形のコメントが多いのは意図的で、リファクタリングで
   取り除いた落とし穴の記録になっている。
3. **既知の制約** — 下記の `LIMITATION` 規約。

---

## 既知の制約の記録（`TODO` / `FIXME` / `LIMITATION`）

リファクタリング前のこのリポジトリには `TODO` も `FIXME` も 1 件も無かった。
バグが無かったからではなく、**既知の課題がコードに書かれていなかった**だけで、
「この CSS が効かないのは未実装なのかバグなのか」が読んでも分からなかった。

以後は次の 3 つのマーカーを使う。

```java
// TODO(課題): これから実装する予定のもの。何をするかを書く。
// FIXME(不具合): 既知の壊れている挙動。直し方が分かっているか、せめて再現条件を書く。
// LIMITATION(制約): 直す予定のない仕様上の制限。README の「Not supported」と対応させる。
```

規約:

- **ユーザーから見える制約は `README.md` の "Not supported" に必ず載せる。**
  コードの `LIMITATION` だけで済ませない。README はライブラリの利用者が
  見る唯一の場所である。
- `LIMITATION` を新しく書いたら、同じコミットで README を更新する。
- `TODO` / `FIXME` には必ず内容を書く。裸の `// TODO` は置かない。
- 制約を解消したら、コードのマーカーと README の記述を同じコミットで消す。

現在 README に記録されている主な制約（コード側の `LIMITATION` と対応させること）:
JavaScript 非対応と `MutationObserver` の通知時点、HTML のツリー構築の未対応部分（SVG / MathML の名前空間）、
Markdown のネストリスト非対応、表の未対応部分（`border-collapse` の `border-style` の優先順位・行 / 列の枠線・
潰れた列の `border-spacing`）、float の横の行幅は行の上端で決める・書字方向は非対応、段組みの未対応部分（枠線・
余白・背景を持つブロックと行を持たない箱を分けない・`break-*` / `orphans` / `widows`・rtl の列順・段組内の float）、
ボックスツリーの未対応部分（インライン中のブロックで分割しない・flex / grid 内のテキストを匿名アイテムで包まない）、
flex / grid の簡略化した部分（先頭 baseline だけ・列方向の自動最小高さ・トラックの寸法・baseline 揃えなど）、
opacity をグループで合成しない・変形した子孫を
祖先の空間で切らない、角丸の枠線は実線・輪郭線は角丸に沿わない、背景の未対応部分（インラインの断片の画像・
放射 / 円錐 / 斜めのグラデーションは矩形の網で近似・`background-attachment`）、`box-shadow` のぼかしは段の近似で
外側の影が箱の内側にも出る、フォームコントロールは OS の部品でない、書体の差（合字なし・総称ファミリは Windows の
Chrome に合わせる・Minecraft の書体）、`@media` の `prefers-*` は固定値（light / 動きの抑制なし）、
`::first-line` などの疑似要素は照合しない、未対応の擬似クラス（`:user-valid` など）はセレクタごと無効、
`ch` / `ex` / `cap` / `ic` の近似と楕円の角は小さい方の半径の円弧、transform は translate / scale / rotate だけを
固定の順で、動画は Windows と Linux だけ（OS のデコーダ。macOS は「再生できない」の画）。
忠実度コーパスで測れる差は COVERAGE.html の §5「既知の差異」がフェーズ別に持つ。

---

## 層の規約

```
core/     →  api/dom・api/event（純 Java の DOM / イベントのインターフェース）だけ
api/      →  Minecraft のみ（api/dom・api/event は Minecraft にも依存しない）
common/   →  core/, api/
client/, server/  →  core/, api/, common/, network/
network/  →  core/, api/（ペイロードの登録で server のハンドラを参照する）
```

図と各層の責務は [ARCHITECTURE.html](docs/ARCHITECTURE.html) §1。

**`core/` は純 Java のリーフである。** `net.minecraft` / `net.neoforged` /
`com.mojang` / 上位パッケージを import してはならない（完全修飾名での参照も禁止）。
`api/dom` と `api/event` は `core/dom` が実装する Web IDL の形のインターフェースなので、ここに Minecraft の型を入れない。
これは `ArchitectureHealthTest`（`:core`）が CI で強制する。逃げ道を作るのではなく、
依存を反転させるか、値型を `core/layout` などの純 Java パッケージに置いて境界で変換する。

公開面は `:core` のモジュール `io.github.bulixengine.core` が export するパッケージ（`web`・`ui`・`ui.css`・`host`・`extension`・
`extension.scene3d`・`platform`・`platform.gpu`・`platform.media`・`platform.window`・`inspect`・`testing`）だけである
（`core/src/main/java/module-info.java`。5 成果物はどれも明示の JPMS のモジュール。M6f-7H-4）。公開の型の署名に内部型を漏らさない。
公開の面に `@ApiStatus.Internal` の宣言を置かない: 起動用の橋は export しない `internal` に置き、公開の型の本体から呼ぶ組を
`PublicApiLeakTest#BRIDGE_REFERENCES` に書く。公開のパッケージを足すときは `module-info.java` の `exports`・`PublicFaces.PACKAGES`・
`JpmsDescriptorTest#PUBLIC_PACKAGES` を同じコミットで直す。`ServiceLoader.load` を足すときは呼ぶモジュールの `uses` に、実装を足すときは
`provides` とクラスパス用の `META-INF/services` の両方に書く（`JpmsDescriptorTest` が照合する）。
公開の型の破壊的変更は、`@ApiStatus.AvailableSince` の表記と合わせて扱う。

### ファイルの分け方

以前の規約は「ファイルを増やさない」ことを優先したため、複数のパッケージから使う型まで
入れ子にし、ファイル数は減ったが読みやすさは下がった。以後は次の 7 つを守る。
M1〜M8 の上限値は `:core` の側を `StructurePlanRatchetTest`、MOD の側を `ArchitectureTest` が持ち、増えたら CI で落とす。

1. **入れ子にしてよいのは、持ち主のパッケージの外から参照されない型だけ。**
   2 つ以上のパッケージから参照されたらトップレベルに出す（M7）。
   record・enum・コールバック用インターフェース・数十行の補助クラスで、持ち主の外に出ないものは
   これまでどおり入れ子でよい（例: `StyleSheet.StyleRule`、`HtmlParser.HtmlTokenizer`）。
2. **クライアントのセッションごとの状態は `SessionContext` のフィールドにする。**
   セッション ID をキーにした static マップを新しく作らない（M1）。
   破棄は `SessionContext.close()` の 1 箇所に集める。
3. **ノードを指すのはノードの参照で。** 文字列 ID は描画とネットワークの境界でだけ使い、
   境界でノードに解決する。文字列 ID をキーにした新しい状態を作らない。
4. **`{{…}}` と `data-*` のバインディングを解釈するのは `core/dom/Bindings` だけ**（M4）。
5. **CSS の値は `CssSyntax` のコンポーネント値として読む。**
   文字列を自前で分割する関数を新しく書かない（M8）。
6. **同じ処理の 2 つめの入口を作らない。** 既存の入口が使いにくいなら、入口のほうを直す
   （入力経路 S4・描画パイプライン S7 の再発防止）。
7. **ファイル数はなるべく小さく保つ。** 新しいファイルを作る前に、既存の責務に収まらないか、
   統合できないかを考える。ただし 1 では入れ子を禁じる型（複数パッケージから参照されるもの）は
   数に関係なくトップレベルへ出す。ファイル数の上限をテストで強制はしない（レビューで見る）。

`AbstractEnderScreen` / `AbstractEnderContainerScreen`（と、それらが継承する
`EnderScreenDelegate`）の public シグネチャに現れる型は下流 Mod から参照されるので、
入れ子に移したりパッケージを変えたりしないこと。

---

## push 前の確認（CI を赤くしない）

CI は 2 本ある（どちらも Linux の ubuntu-latest。GPU なし）:

- `build`（毎回の push / PR）: **テストを除く**全て。`./gradlew build -x test`（エンジンの全モジュールのコンパイル・ビルド時 SPIR-V 検証・`:core` の依存グラフ検査・`:core` 単独のスモーク）、`:core:test`・`:core-gl:test`・`JpmsDescriptorTest`、`scripts/mod-standalone.sh`（MOD をチェックアウトの外で公開物だけから組み、試験・`runGameTestServer`・`runPackagedGameTestServer`）。環境差で赤くならない検査だけにしてある。
- `full-tests`（手動 + 毎日 1 回）: 全テスト。書体・GPU が開発機と違うので環境差で落ちうる。毎回は回さず、失敗は注釈とサマリーに出す。同じ流れの `wpt` の仕事が WPT の段の全件を版を固定した木で走らせ、合格の一覧と比べて後退で赤になる（`scripts/wpt-nightly.sh`。容器 `ubuntu:24.04` で書体を 4 つの包みに固定。Linux の書体で合わない分は `tiers/platform-linux.txt` に指紋つきで明示し、取り直しは WSL で `bash scripts/wpt-nightly.sh -Pwpt.update` か Run workflow の `wpt_update`）。

全テストの責任は開発機が持つ（下の `ci-linux.ps1` と pre-push フック）。開発は Windows が中心なので、
**Windows で `test` が緑でも Linux だけ赤くなる**ことがある。過去の原因と、それを防ぐ仕組み:

| 過去の原因 | 防ぐもの |
| :-- | :-- |
| MOD の JAR が複数モジュールの同名 `META-INF/services/*` を重ねて `jar` が落ちた（`test` だけ回して `build` を回していなかった） | MOD はエンジンを jarJar で JAR ごと内包し、サービスの登録を結合しない（M6f-7H-5）。`ModJarPackagingTest` が内包した JAR と入力の一致・記述子と登録の一致を検査する |
| MOD の配布 JAR が専用サーバー（LWJGL なし）で起動しない（内包した `bulix-lwjgl` が LWJGL を必須にしていた） | `bulix-lwjgl` の LWJGL は `requires static`。`JpmsDescriptorTest#theLwjglModuleResolvesWhereNoLwjglExists`、`runPackagedGameTestServer` |
| 書体の幅・種類に依るテスト（OS の書体が内蔵書体と同じ見た目になる、文字の位置が環境で違うなど） | テストは書体・OS に依存した値を断定しない（座標は文字を避ける、環境ごとに違う差を比較しない）。`scripts/ci-linux.ps1` で Linux の結果を先に見る |
| OS ごとに通る・通らないが違う合格一覧（WPT の reftest） | 常時回す WPT のスモークの組（`WptSmokeTest`。M8-3）は、テストと依存するファイルを `core/src/test/resources/wpt/smoke` に複製し、木の書体（Ahem・CSSTest）だけで描くので、どの OS でも同じ判定になり、Linux の CI でも強制する。段の全件（`:core:wptTiers`）は OS の書体を使うので Windows で更新し、Linux で合わない分は夜間の検査の `platform-linux.txt` に明示する |
| GPU が無い環境（CI）でだけ起きる差 | `scripts/ci-linux.sh` は `DISPLAY` を外して実行する（GL・Vulkan のテストは中断になる。CI と同じ） |

- **Linux で検証する**には `powershell -File scripts/ci-linux.ps1` を使う。WSL の Ubuntu で `rsync` と `flock` を使い、JDK 21 はスクリプトが、JDK 25 は Gradle が取得する。大きな変更・モジュールや依存の追加・テストの追加の前後に回す。下のいずれかを 1 回選べばよい。

  | PowerShell の引数 | 実行内容 |
  | :-- | :-- |
  | なし | 全モジュールの `build test`、ヘッドレス Wayland、JS WPT、MOD の単独ビルド（試験・両方の GameTestServer） |
  | `-CiGates` | 既定の内容と、push 時の CI が見る確保量・経路の回数・保持ヒープ。確保量の許容幅は手元の既定を使う |
  | `-Full` | 上記に加えて増分と全再計算の交互 A/B、遅延の全件。描画器の切り替え・確保量・ヒープ・計測の基準値に触れた変更で使う |

  作業ツリーを内容で同期し、削除したソースは取り除く。各モジュールのビルド出力を残し、成功済みのテストは Gradle が入力を照合して再利用する。性能計測は毎回直列で行う。他のビルドと重ねない。各段の秒数と終了コードは WSL の `~/.cache/efl-ci/last.log` に残る。
- **push 前フック**: `powershell -File scripts/install-hooks.ps1`（clone ごとに 1 回）。以降 `git push` で `./gradlew build -x test` が走る。`EFL_PREPUSH_LINUX=1 git push` で Linux の全件も回す。急ぐときは `git push --no-verify`。
- **CI が赤くなったら**: ジョブの「Summarize test failures」のサマリーと注釈に、失敗したテスト名とメッセージが出る（ログを開かなくても読める。注釈は API の `check-runs/<id>/annotations` でも取れる）。

## テスト

```
core/src/test/java/.../             :core モジュールのテスト（core/・common/・WPT の移植。Minecraft を使わない）
core/src/testFixtures/java/.../     :core 系のテストが共有する補助（GoldenFiles・TestBoxes・WptHarness ほか。公開物には載せない。MOD は借りない）
core/src/test/resources/golden/     :core の期待出力（フレーム・実文書・スタイル・パーサ・描く項目）
core/src/test/resources/fidelity/   ブラウザ実測の期待値と既知差分の台帳
core/src/testFixtures/resources/    :core 系のテストが読む実文書（documents/。TestDocuments）と WPT の manifest
mod/src/test/java/.../             ModHealthRatchetTest（MOD の構造の番人・ビルドの独立）、ModJarPackagingTest（配布 JAR の jarJar）
mod/src/test/java/.../core/         ArchitectureTest（MOD の側の M1〜M7。:core の側は StructurePlanRatchetTest）
mod/src/test/java/.../api/          API 境界テスト（内部型が漏れていないか）
```

- `core/` に手を入れる変更には、素の JUnit テストを付ける。MOD の型（`client`・`server`・`content` など）にも MOD の登録（SPI）にも触れないテストは `:core` に置く。`./gradlew :core:test` で Minecraft なしに単体実行できる
  （作業ディレクトリはリポジトリ直下）。MOD のテストの作業ディレクトリは `mod/` で、パスは `src/...` と書き、エンジンのファイルを読まない。
  ソースは `core/src/main/java`、Minecraft に触れる側は `mod/src/main/java`。MOD のテストはエンジンの公開 API だけを使い、試験の補助は MOD の中に持つ。
  Minecraft の起動が要らないので、ここが唯一安く速く検証できる層。
- **テストの回し方**（24 コアの開発機での目安。2 コアの CI では並列にならず、従来と同じ直列）:

  | 場面 | コマンド | 目安 |
  | :-- | :-- | :-- |
  | 1 つのクラス・パッケージを直している間 | `./gradlew :core:test --tests '*FooTest'`（timing のメソッドも同じ絞り込みで後に続く） | 数十秒 |
  | 作業の区切り | `./gradlew :core:quickTest`（`@Tag("slow")`・`@Tag("timing")` を外す。すぐ全件を回すときは省ける） | 数分 |
  | 項目の完了（計画書の運用ルール 6） | `./gradlew :core:test :core-gl:test`・`./gradlew :core:costGate`・`./gradlew :core:memoryAndLatencyGate` | 全件で数分、性能計測で約 10〜13 分 |
  | push の前（運用ルール 6） | `powershell -File scripts/ci-linux.ps1`（性能検査の選び方は上の表） | 前回の結果を再利用できる範囲による |

  - テストのクラスは JVM 4 本へ振り分けて並列に流す（1 つの JVM の中は直列。static な状態を書き換えるテストがあるので、JUnit のスレッド並列は使わない）。本数は `-Ptest.forks=N`、`-Ptest.forks=1` で従来と同じ直列。
  - **`@Tag("slow")`**: 1 メソッドで 20 秒を超えるもの（種を多数回すファズ型など）に付ける。`quickTest` からは外れるが、`test` では流れる。
  - **`@Tag("timing")`**: 実時間で合否を決めるもの。並列の JVM と同時に流すと揺れるので、`test` の後に `timingTest` が 1 本の JVM で流す。CI は `-Ptest.excludeTags=timing` で外す（`TimingTagPolicyTest` が見張る）。
  - `costGate` の途中確認は `-Pcostgate.only=voidwave`（名前で絞る）か `-Pcostgate.parallel=4`（約 80 秒）。並列では経路の回数は一致するが確保量が最大 20% ずれるので、合否は既定の直列で取る。
- **テストのパッケージは本体に合わせる。** `mod/src/test/java` に本体の無いパッケージを作らない
  （WPT の移植ハーネスだけは例外）。`ArchitectureTest` が検査する。
- **:core 系と MOD は互いのファイルを道で読まない**（計画書 M6a-2）。:core 系の試験・道具・ビルドは `mod/` を指さず（`ModIsolationTest`）、
  MOD の試験とビルドは `core/` を指さない（`ModHealthRatchetTest`）。両方が読む資料は `core/src/testFixtures/resources` に置いてクラスパスで読む。
  MOD が :core の内部の型（`core.*`・`common.*`）を新しく使うと `mod/src/test/resources/mod-internal-imports.txt` の番人が落ちる（公開 API で書く）。
- **管理指標の上限は下げる方向にだけ動かす。** M1〜M8 は
  構造整理（T0）で記録した実測値から始めたもので（現在の上限は [ARCHITECTURE.html](docs/ARCHITECTURE.html) §7）、フェーズの作業で数を減らしたら
  同じコミットで上限も下げる。上げる変更は、なぜ増やしたかをレビューで説明する。
- パーサ・レイアウトの挙動はゴールデンファイルで固定している。
  意図して出力を変えたときは:

  ```bash
  ./gradlew test -Dgolden.update=true
  ```

  **更新後は必ず `git diff` を目視し、変わるべき差分だけが出ていることを
  確認してからコミットする。** 更新モードで通しただけの差分は受け取らない。
- **Web 挙動との差はゴールデンではなくブラウザ実測で固定する。**
  `WebFidelityTest` が忠実度コーパス
  （`core/src/main/resources/io/github/bulixengine/preview/fidelity/cases/`）を
  エンジンに通し、ブラウザで測った期待値
  （`core/src/test/resources/fidelity/expected/`）と突き合わせる。
  幾何（x / y / w / h）は ±0.5px、描画順の列（z）は完全一致。列の定義と
  コーパスを書くときの約束は [COVERAGE.html](docs/COVERAGE.html) の §5「仕組み」にある。
  計算値の列（`opacity` / `transform` / `color` など）はケースの
  `data-fidelity-properties` か `<meta name="fidelity-properties" content="...">` で宣言する。
  空白を含む値はダンプで二重引用符に包む（`color="rgb(10, 20, 30)"`）。
  宣言した列が期待値に 1 つも無いと `WebFidelityTest` が「比較されていない」として落とす。

  ```bash
  ./gradlew :core:test --tests '*WebFidelityTest'
  ./gradlew :core:test --tests '*WebFidelityTest' -Dfidelity.dump=true   # 現状の出力を build/fidelity へ
  ```

  ブラウザ側の期待値は `/enderframe devkit` が出す `fidelity-dump.html` で採る。
  ヘッドレスでも採れる（`?auto=1` で自動実行し、結果は `<pre id="efl_result">` に入る）:

  ```bash
  chrome --headless --disable-gpu --hide-scrollbars --virtual-time-budget=8000     --dump-dom "file:///<gameDir>/enderframe_devkit/fidelity-dump.html?auto=1"
  ```

  Chrome の代わりに Edge（`msedge.exe`）でも同じ引数で採れる。
  ケースを足すときは `cases.txt` の該当領域の節に名前を書き、期待値ファイルを
  ブラウザの出力から作る（エンジンの出力 `build/fidelity` を期待値にしてはいけない）。

  HTML のツリー構築も同じ考え方で、`HtmlTreeConstructionTest` の期待値はブラウザ
  （`DOMParser` と innerHTML）が組んだ木を書き出したもの。パーサの出力を期待値にしない。

  一致しない差異は `core/src/test/resources/fidelity/known-divergences.txt` と
  [COVERAGE.html](docs/COVERAGE.html) の §5 の**両方**に同じキー（`case#id.field`）で書く
  （前者に書いて後者に書き忘れるとテストが落ちる）。
  **台帳に無い差異は回帰として落ち、台帳にあるのに一致した差異も「台帳が古い」として
  落ちる。** 差異を 1 つ埋めたら、同じコミットで台帳の行・コードの `LIMITATION`・
  README の "Not supported" を揃えて消す。
- **WPT の採用ケースは manifest と台帳の両方で管理する。**
  `core/src/test/resources/wpt/manifest.json` の各ケースには、固定 SHA の上流 testharness を
  ブラウザで実行した結果を `browserExpectation`（`pass` / `fail`）として書く。
  ブラウザと一致しないサブテストは `core/src/testFixtures/resources/wpt/known-divergences.txt` に
  `<WPT のパス>#<サブテスト名> <フェーズ>: <理由>` の形で載せる
  （例: `dom/nodes/Node-nodeType.html#Element nodeType must be 1 R2: …`）。
  移植クラスは `WptBehaviorTest` を継承し、サブテストを `WptHarness.test(...)` で書く。
  `WptHarness.test` は `@WptCase` のパスとサブテスト名で台帳を引き、
  **台帳に無い失敗は回帰、台帳にあるのに通ったものは古い台帳**として落とす。
  manifest にだけ残ったケース、台帳にだけ残ったキーも `WptManifestTest` が落とす。
- **性能は全件テストの実時間で判定しない。**
  エンジンの性能は、絶対の上限と増分 / 全再計算の比を見る `./gradlew :core:memoryAndLatencyGate`、確保量の `:core:costGate`
  （どちらも直列）、時間の主張の交互 A/B（`powershell -File scripts/ab-gate.ps1`）で判定する（CLAUDE.md・計画書 §5）。
  ラスタの実測 `RasterBenchmarkTest` は `-Dbenchmark.enforce=true` のときだけ閾値で落とす。
  サーバー側の基準値（互換モードのパケット量）は `mod/src/test/resources/benchmark/server_baseline.txt` にあり、
  `PacketBandwidthTest` が完全一致で、`HeadlessStateBandwidthAndMemoryTest` が
  Headless State との削減率で使う。実測と経緯は [BENCHMARK.html](docs/BENCHMARK.html)。
- **UA の既定値は `ua.css` が唯一の出所。** ブラウザプレビューは
  `ua.css` と組み込みテーマをそのまま同梱して読む。
  `enderframe-devkit.css` に要素セレクタを書かないこと（`CssResourcesTest` が検査する）。
- **テキストの測定の出所は 1 つ。** 文字幅・ascent・descent・行間は
  `FontFace`（`font-family` の引き当ては `FontResolver`。ゲーム内は `WebFontManager.McFontResolver` が
  システムの書体 `SystemFonts` と Minecraft の書体を振り分ける）、
  空白の畳み方は `core/text` の `WhiteSpaceProcessing`、折り返しと行の組み立ては `core/layout/fragment` の `InlineFlow` だけが決める。
  測定の記憶は書体の実例が持つ `TextMemo` だけにし、static の表や `ThreadLocal` に持たない。
  行送りは `LayoutMetrics.lineHeightPx`、`line-height` の解析はそこだけ。
  **描画側（コアの `TextRaster`・MOD の `MinecraftHostTextures`）でテキストを測り直さないこと。**
  `font.width` / `plainSubstrByWidth` でレイアウトの決定をやり直すと、
  予約した行数と見える行数が食い違う（F2 以前がその状態だった）。
  システムの書体の字の位置は `OutlineFontFace.positions`（測定と同じ値）を使う。
  Minecraft の書体の倍率は `fontSizePx / BitmapFontFace.DEFAULT_UNITS_PER_EM` で、
  描画時に丸めてはいけない（送り幅が変わって測定と合わなくなる）。
- **Chrome の実測と比べるテスト**（`ChromeTextMetricsParityTest`・`ShowcaseChromeParityTest`・`ToggleBaselineTest`・
  `FieldsetLegendChromeParityTest`）はシステムの書体で組むので Windows でだけ走る。期待値は Chrome（Windows）で採った値で、
  エンジンの出力を期待値にしない。一覧は [COVERAGE.html](docs/COVERAGE.html) の §5「コーパスの外でブラウザと突き合わせているもの」。
- サーバー側のライフサイクル（ログアウト・ディメンション移動・サーバー停止で
  static マップが空に戻るか）は `gametest/WebScreenGameTest` が
  `mod/` の `./gradlew runGameTestServer`（配布 JAR では `runPackagedGameTestServer`）で検証する。
  サーバー側に状態を持つマップを追加したら、`EnderFrameServerState.isEmpty()`
  と `describeState()` にも足すこと。破棄の経路は
  `EnderFrameServerState` の 1 箇所に集める（Headless State の `UIStateManager` もここから
  tick の flush・閲覧者の除去・全消去を呼ばれる）。

---

## セキュリティ

このライブラリはクライアントから文字列を受け取ってサーバー側で解釈する。
次の経路を触るときは特に注意する。

- **クライアント指定のパス・ID を、そのままファイルやリソースの参照に使わない。**
  NBT パスは `NbtPathFilter`、セッション ID とアクション名は
  `WebSessionManager` の正規表現で検証している。検証を迂回する経路を作らない。
- **セッションのアクセス制御は `WebSessionManager.canAccess` に集約されている。**
  新しいパケットやコマンドを足すときは必ずここを通す。
- **Headless State のアクションは閲覧者だけが起こせる。** `UiActionC2SPacket` は
  `ServerPayloadHandler` のレート制限の後、`UIStateManager.handleAction` が送り主が
  その `UIState` の閲覧者かを確かめてから `onAction` のハンドラへ渡す。この検査を迂回する入口を作らない。
  ペイロード（`CompoundTag`）の中身はクライアントの値なので、ハンドラ側で信用しない。
- **PubSub のチャンネルは ACL を通る。** `EnderFrameAPI.addSubscriptionCheck`
  で登録された検査はすべて通過しなければならない。
- 外部プロセスの起動（`yt-dlp` の実行）と、公式 GitHub リリースからの自動配置
  （`SHA2-256SUMS` による SHA-256 検証）は MOD の `client.media` の `YtDlpProvisioner` / `YtDlpResolver` の 1 箇所だけ。
  自己更新（`-U`）はしない。増やす場合は `NOTICE` の第三者表記も更新する。
- **エンジン（`:core` 系）は JNA・外部プロセス・ローカルの HTTP サーバーを持たない。** 動画の復号はホストが
  `platform.media.VideoDecoder` で渡し（単体アプリは `:core-desktop` が FFM で OS のデコーダを呼ぶ）、JNA と yt-dlp は MOD の実装だけにある
  （同梱の DLL とループバックの中継は M6i で消した）
  （`ArchitectureHealthTest#engineModulesHaveNoNativeBridgeProcessesOrHttpServer`）。

---

## 枝（計画書 §1.17 決定 CC）

| 枝 | 役割 |
| :--- | :--- |
| `dev` | **既定の枝。** 開発・テスト・計測・計画書の全て。依存の要る検証（他エンジンとの比較〔Node・Chrome・Firefox・JavaFX・Playwright〕・`docs/COVERAGE.html` の生成〔Python〕・これから足すファズ〔Jazzer〕・JS が要る WPT〔GraalJS〕・macOS の CI・見本の動画）もここに置く。コミットと push はこの枝へ |
| `main` | **配布用の枝。** テストと道具を外し、エンジンと MOD の源・ビルドの設定・LICENSE・利用者向けの文書だけを持つ。M6a の alpha から、`dev` の全件緑のコミットを許す一覧で写して JDK だけのスクリプトで生成する（生成したコミットに元のコミットを記す）。直接コミットしない。それまでは `33a84756` で止める |

配布物（Maven Central と MOD の jar・POM）に依存を出さないことは、枝の形ではなくビルドの設定で守る（`verifyPublishedPoms`）。

---

## コミットとプルリクエスト

- 件名は `type(scope): 日本語の要約 (ID)`（例: `feat(font): FreeType を純 Java の sfnt の読み手と塗りに置き換え、:core から LWJGL を外す (M6b)`）。
  `type` は `feat` / `fix` / `refactor` / `perf` / `test` / `build` / `docs` / `chore`、ID は計画書の Phase（`M6c` など）。本文は `- …` の箇条書き。
- 1 コミット 1 関心事。整形だけの変更を実装の変更と混ぜない。
- 不具合を直したコミットは、同じコミットで `core/src/test/resources/regression-catalog.txt` に 1 行足す（先に `FrameOracle` か既知欠陥の変異で再現する）。
- `./gradlew build test` が通らないものは出さない。CI も同じコマンドを走らせる。
- ライセンスは、エンジン本体（`:core` 系）が `Apache-2.0`、Minecraft MOD（`mod/`）が `MIT`。貢献はそれぞれのライセンスで配布されることに同意したものとして扱う。
