# Bulix への貢献

## 開発環境

- JDK 21 と JDK 25（モジュールごとに `java.toolchain` で固定。`:core`・`:core-gl`・`:core-lwjgl` は 21、FFM を使う
  `:core-vulkan`・`:core-desktop` は 25。入っていなければ Gradle が取得する）

Minecraft に依存しない UI エンジン（`:core`・`:core-gl`・`:core-lwjgl`・`:core-vulkan`・`:core-desktop`。各モジュールの中身は
[ARCHITECTURE.html](docs/ARCHITECTURE.html) §1）で、ルートはプラグインを持たない素の Gradle。NeoForge の MOD（EnderFrameLib）は公開した
成果物を使う利用者の 1 つで、エンジンのビルド・試験・道具は MOD を参照しない（`ModIsolationTest` が番をする）。

リポジトリ直下で実行する（Windows では `./gradlew` を `gradlew.bat` に読み替えてよい。オフラインでは `--offline` を付ける）。
単体ビューアとデモの実行は [docs/standalone-viewer.html](docs/standalone-viewer.html)。

```bash
# テスト
./gradlew build test               # CI の full-tests と同じ経路（全プロジェクト。性能ベンチはスモーク動作のみ・実時間閾値では落とさない）
./gradlew :core:quickTest          # 開発中の確認。slow・timing を外した :core のテストを並列で
./gradlew :core:test               # Minecraft 非依存の :core の全件。slow を含み、timing は後から直列
./gradlew :core:test --tests '*StandaloneMultiClickTest'       # クラス名・パターンで絞る（--tests は重ねられる）
./gradlew :core:test --tests '*ArchitectureHealthTest' --tests '*GuardTest'   # 構造の番人（行数と、依存の向き・状態・描画とレイアウトの境界・消した型）
./gradlew :core-gl:test            # GL の描画器の試験（GoldenFrameTest・GpuBaselineTest ほか。GPU の無い Linux では scripts/continuous-integration/x11-headless.sh を前に付ける。無いと自分で中断する）
./gradlew :core-desktop:test --tests '*JpmsDescriptorTest'    # 5 成果物の明示の JPMS（記述子・export・requires・サービス・モジュールパスでの描画）
./gradlew :core:costGate           # 確保量・描画経路の回数・起動で読み込むクラスの数の回帰ゲート（約 30 秒）
./gradlew :core:startupGate        # 起動から初回フレームまでと最初の 200 フレームを、公開済みの版と比べる（1〜3 分）
./gradlew :core:memoryAndLatencyGate   # 保持ヒープ（MB）と交互 A/B の遅延（ms）の回帰ゲート（直列）

# ビルド・配布
./gradlew :core:jar                # core 単体の jar（core/build/libs）
./gradlew publishMavenJavaPublicationToLocalRepoRepository   # エンジンのモジュールを ./build/repo へ
./gradlew :core:verifyPublishedModules   # 公開物の POM・JAR の中身の検査と、build/repo の POM と JAR だけを見る外部利用例（scripts/release/consumer-check）を
                                         # クラスパス・モジュールパス × JDK 21（core・core+gl+lwjgl）・25（core+gl+vulkan+desktop）の 6 通りで回す
./gradlew -p scripts/release/consumer-check windowChecks -Pbulix.version=<版>   # Windows: GLFW・Win32 の実窓を開き、駆動（window-drive.ps1）の入力で初回表示・クリック・更新・終了を確かめる（窓に触れない）
./gradlew :core:wptJsSmoke               # GraalJS で WPT の原文を回す（単独のビルド scripts/web-platform-tests/wpt-js。build/repo の公開物だけを読む）
./gradlew :core-desktop:checkPackagedViewer :core-desktop:checkPackagedViewerOnJava21   # 単体のアプリの見本を、起動用の保存ファイルを入れて組み、使われていなければ落とす（窓が開く。組むだけは packageViewer）
bash scripts/release/publish-candidate.sh <版>   # 配布候補: クリーンな作業木から空の置き場所 build/candidates/<版> へ 1 度だけ発行し、検査と外部利用例を回す（同じ版を上書きしない）
```

テスト結果の XML は `core/build/test-results/`、HTML のレポートは各プロジェクトの `build/reports/tests/` に出る。
GL / Vulkan を作れない環境では GPU に依るテストは飛ばされる。

`.idea/`・`build/`（公開物の出力先 `build/repo/` を含む）は追跡しない。
生成物をコミットに混ぜないこと。

---

## MOD での確認（発行の前）

EnderFrameLib（NeoForge の MOD）は公開した成果物だけを使う利用者で、エンジンの試験に無い使い方をする。エンジンの本番コードを変えたら、候補を
発行する前に今のソースで MOD の試験と GameTest も回す（rc.6 の退行はここで見つかった）。

```bash
./gradlew publishMavenJavaPublicationToLocalRepoRepository          # 今のソースを build/repo へ
bash ../EnderFrameLib/scripts/check.sh --engine "$PWD/build/repo" 2.0.0   # EnderFrameLib のチェックアウトで
```

---

## 言語の規約

| 対象 | 言語 |
|---|---|
| 識別子（クラス・メソッド・フィールド・定数） | **英語** |
| 公開 API（`api/` パッケージ）の Javadoc | **英語** |
| 内部実装のコメント・Javadoc | **日本語**（既存コードに合わせる） |
| `README.md`・`NOTICE`・公開されるドキュメント | **英語** |
| `CONTRIBUTING.md` と `docs/` の開発ドキュメント（`ARCHITECTURE.html`・`BENCHMARK.html`・`COVERAGE.html`・計画書） | **日本語** |
| コミットメッセージ | 日本語（件名は `type(scope): 要約 (BX-NNN)`。下の「コミットとプルリクエスト」） |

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
Markdown のネストリスト非対応、表の未対応部分（潰れた列の `border-spacing`・
段組で切った、枠線を重ねる表の線の位置の補い）、float の横の行幅は行の上端で決める・書字方向は非対応、段組みの未対応部分（枠線・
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

`core` の下は層のフォルダーだけで、下の層は上の層を参照しない（`LayerDependencyRatchetTest`）。

| フォルダー | 受け持ち |
| --- | --- |
| `core/l1_base` | 基盤。字・画素・動画・3D の値・時刻。ほかの層を知らない |
| `core/l2_document` | 文書。HTML と DOM・CSS・箱の木 |
| `core/l3_layout` | レイアウト。箱の木から、位置と大きさの決まった断片を作る |
| `core/l4_paint` | 描画。断片から場面を組み、CPU か GPU で描く |
| `core/l5_host` | ビュー。入力・フレームの進行・窓とホストへの口 |

公開の面（呼ぶ側の `api` と、作って差し込む側の `spi`）は `core` の外に置き、`core-gl`・`core-lwjgl`・`core-vulkan`・`core-desktop` は公開の面だけを使う。

図と各層の責務は [ARCHITECTURE.html](docs/ARCHITECTURE.html) §1。

**`core/` は純 Java のリーフである。** `net.minecraft` / `net.neoforged` /
`com.mojang` / 上位パッケージを import してはならない（完全修飾名での参照も禁止）。
`api.dom` ほかの Web の標準の棚は `core/l2_document/dom` が実装する Web IDL の形のインターフェースなので、ここにも Minecraft の型を入れない。
これは `ModuleDependencyGuardTest`（`:core`）が CI で強制する。逃げ道を作るのではなく、
依存を反転させるか、値型を `core/l3_layout` などの純 Java パッケージに置いて境界で変換する。

公開の面は、`:core` のモジュール `io.github.bulixengine.core` が export する `api` と `spi` の下の棚（パッケージ）だけである
（`core/src/main/java/module-info.java`。5 成果物はどれも明示の JPMS のモジュール。BX-367D・BX-421）。

| 根 | 誰が使うか | 型の置き方 |
|---|---|---|
| `api` | エンジンを呼ぶ人 | 機能ごとの棚（`api.dom`・`api.input`・`api.scene3d` ほか）。直下は、始めるのに要る `BulixEngine` と `View` の周り |
| `spi` | 独自の要素・書体・画像・GPU・窓・動画の復号を作って差し込む人 | 作る物ごとの棚（`spi.element`・`spi.gpu` ほか）。直下は登録の入口 `Extension` |
| `api_bridge` | エンジンの中だけ。公開の型が実装を呼ぶ橋 | export しない。足さない |

棚は平らに並べる。読む順は無いので、取りまとめの型は要らない。型は「使う人が何をしたいときに探すか」で棚を決める。公開の型の署名に内部の型を漏らさない。
公開の面に `@ApiStatus.Internal` の宣言を置かない: 公開の型の本体から橋を呼ぶ組は `PublicApiLeakTest#BRIDGE_REFERENCES` に書く。
棚を足すときは、`module-info.java` の `exports`・`PublicFaces.ALLOWED`（名指してよい棚）・`JpmsDescriptorTest#PUBLIC_PACKAGES`・案内 `package-info.java`・
[core/README.md](core/README.md) の表を同じコミットで直す。`ServiceLoader.load` を足すときは呼ぶモジュールの `uses` に、実装を足すときは
`provides` とクラスパス用の `META-INF/services` の両方に書く（`JpmsDescriptorTest` が照合する）。
公開の型の置き場を変えたら、利用者のコードを直す道具の表 `scripts/release/renamed-packages/moved-types.tsv` にも行を足す。
公開の型の破壊的変更は、`@ApiStatus.AvailableSince` の表記と合わせて扱う。

### フォルダーの分け方

置き場の決まりと手順は、ここだけに書く（ほかの文書はここを指す）。足した・動かしたときは `./gradlew :core:structureCheck`
（数十秒）を回す。push 前のフックと CI も同じ番人を回す。

#### 決まり

1. **1 つのフォルダーは 20 型まで。** 超えたら、関心事ごとの葉のフォルダーに分ける。本体・試験・計測・見本・生成器のどれも同じ。
   公開の面（`api`・`spi`）も同じ。道具のフォルダーは 20 ファイルまで。
2. **枝の直下には、取りまとめの型か、葉が共通に使う型だけを置く。** 取りまとめは葉を呼ぶだけにし、上から読めば流れが分かるようにする。
   葉が共通に継ぐ型・実装する口（`RenderBackend`・`CssText`・`Pixmap`）は直下に置いてよい。
3. **参照は根から葉へだけ。** フォルダーの間に循環を作らない。葉どうしで使う型は、いちばん下の葉に置く。
4. **名前だけで中身が分かるようにする。** `part`・`value`・`model`・`node`・`util`・`common` のような、親を見ないと分からない 1 語を使わない。
5. **どのフォルダーにも案内 `package-info.java` を置く。** 何の置き場か・入口の型・次に読むフォルダーを書く。試験は、本体に同じ名前の
   フォルダーが無い所だけに置く。どこから読むかに迷ったら、`core/package-info.java` の「次に読む」を辿る。
6. **層がホストから受け取る値は、層ごとの入口の型 1 つにまとめる**（`BaseServices`・`DocumentServices`）。使う側へ配るのも、その型が行う。

#### モジュールの形

モジュールの直下のフォルダーは `src` だけ、`src` の直下は次の 3 つだけにする。

| フォルダー | 中身 | 公開物に入るか |
|---|---|---|
| `src/main` | 本体。`:core` の `generators/` は、本体のソース（CSS の登録表）とシェーダーをビルドの時に作る生成器 | 入る（生成器そのものは入らない） |
| `src/test` | 試験と、その資料。`:core` の `fixtures/` は、ほかのモジュールの試験と計測も使う共有の部品 | 入らない |
| `src/benchmark` | 計測 | 入らない |

使い方の見本は `core-demo`（開発だけのモジュール）、開発だけのビルドの設定は `gradle/core-*.gradle` に置く（`core/dev.gradle` はそれを読む取りまとめ）。

#### 置き場の早見表

| 足すもの | 置き場 |
|---|---|
| 本体の型 | 層（上の表）→ 関心事のフォルダー |
| 公開の型 | 利用者が呼ぶ型は `api/<機能>`、利用者が作って差し込む型は `spi/<作る物>` |
| 1 つの型の試験 | その型と同じ名前のフォルダー（例: `core/l4_paint/gpu_renderer`） |
| 頁を動かして見る、型をまたぐ試験 | `whole_page/<関心事>` |
| 公開の口の約束の試験 | その型の棚と同じ名前のフォルダー（例: `api/form`）。棚をまたぐ関心事は `api/content_editable`・`api/view_lifetime` |
| Chrome の記録との比較 | 試験は `chrome_comparison/<関心事>`、記録は下の表の `chrome_comparison/`、記録を取る道具は `scripts/chrome-recordings` |
| ソース・文書・公開物の形の番人 | `architecture_guards/<関心事>` |
| OpenGL と Vulkan の両方で通す検証 | `test_support/renderer_checks`（`core/src/test/fixtures`） |
| 計測 | `core/src/benchmark`（[計測の案内](core/src/benchmark/README.md)。ゲームの画面の計測だけは `core-desktop/src/benchmark`） |
| 道具・スクリプト | `scripts/<役割>`（[道具の案内](scripts/README.md)）。直下は、開発者が手で打つ物だけ |
| 使い方の見本 | `core-demo`（[見本の案内](core-demo/README.md)） |
| 文書 | `docs/`（計画書は `docs/plan/`） |

試験の資料（`core/src/test/resources`）の直下は、次のフォルダーと、手で足す表 2 つ（`regression-catalog.txt`・`mutation-seeds.txt`）だけにする。

| フォルダー | 中身 |
|---|---|
| `architecture_guards/` | 番人の台帳（上限と例外の表） |
| `chrome_comparison/` | Chrome の記録。題目ごとに 1 つのフォルダー |
| `fidelity/` | 再現度の頁の期待の画素 |
| `fonts/` | 試験だけが読む書体 |
| `golden/` | 人が確かめた期待の画素と表示 |
| `host/` | ホストの口の試験が読む頁と資料 |
| `media/` | 動画・音・画像の見本 |
| `wpt/` | WPT の一覧・スモークの組・構文の表 |

#### 取りまとめと中身

**検証は、取りまとめと中身を分ける。** 取りまとめ（`…Contract`）には、何を確かめるかが名前で読めるメソッドを並べ、中身は 1 行の呼び出しだけにする。
場面・手順・期待する値は、葉の `…Check` に書く。OpenGL と Vulkan の試験は取りまとめを継ぎ、装置（`GlUnderTest`・`VkUnderTest`）を渡すだけにする。
片方の装置だけの検証を足すときも、もう片方で通せるなら取りまとめへ足す。

合否を出す検査（`regression_gates` の直下の 3 つ）も、「測る・基準と比べる・知らせる」を呼ぶだけの取りまとめにし、中身は下のフォルダーに置く。

#### 手順

| いつ | すること | 守らせるもの |
|---|---|---|
| 足す前 | 早見表で置き場を決め、そのフォルダーの案内を読む。合う所が無ければ、近い所へ混ぜずに葉を 1 つ作り、案内を書く | `FolderShapeGuardTest`・`PlacementGuardTest` |
| 20 型を超えた | **同じコミットで**分ける。関心事で葉を切り、取りまとめを根に残す。上限を上げない。数合わせに、関係の無い型を隣へ移さない | `FolderShapeGuardTest` |
| 分けたら葉が根を見ていた | 両方が使う部分を、純粋関数か値の型にして下の葉へ移す。循環の表（`package-cycles.txt`）に足さない | `PackageCycleRatchetTest` |
| 同じ処理が 2 か所に見えた | 1 つの入口にまとめる。分けた直後がいちばん見つけやすい（`scripts/code-inspection`） | 人が見る |
| 動かす・名前を変える | 動かすだけのコミットと、中身を変えるコミットを分ける。文書・CI・`.gitignore`・注釈の道も同じコミットで直す | `RepositoryPathsTest`・`DocConsistencyTest` |
| 動かした後、コミットの前 | `git diff --cached --name-status -M` の `D` の行を見る。`.gitignore` に当たるのに `git add -f` で追跡している物は、動かすと黙って追跡から外れる | 人が見る |
| モジュール・生成器を足す | `settings.gradle`・番人の根の一覧・CI の一覧（`build.yml`・`full-tests.yml`・`ci-linux.sh`・`ci-aborted-tests.txt`）へ足す | `FolderShapeGuardTest#everyJavaTreeIsWatched`。CI の一覧は人が見る |
| 段を終える | 増えたフォルダーの案内と、置き場の早見表が今の形と合うかを見る。番人の上限・例外は増やさない | `:core:structureCheck` |

番人に落ちたら、番人を緩めずに置き場を直す。決まりの側が合わないと分かったら、ここの文と番人を同じコミットで直し、理由をコミットの本文に書く。

### ファイルの分け方

以前の規約は「ファイルを増やさない」ことを優先したため、複数のパッケージから使う型まで
入れ子にし、ファイル数は減ったが読みやすさは下がった。以後は次の 7 つを守る。
M1〜M8 の上限値は `StructurePlanRatchetTest` が持ち、増えたら CI で落とす（MOD 側は EnderFrameLib の `ArchitectureTest`）。

1. **入れ子にしてよいのは、持ち主のパッケージの外から参照されない型だけ。**
   2 つ以上のパッケージから参照されたらトップレベルに出す（M7）。
   record・enum・コールバック用インターフェース・数十行の補助クラスで、持ち主の外に出ないものは
   これまでどおり入れ子でよい（例: `StyleSheet.StyleRule`、`HtmlParser.HtmlTokenizer`）。
2. **クライアントのセッションごとの状態は `SessionContext` のフィールドにする。**
   セッション ID をキーにした static マップを新しく作らない（M1）。
   破棄は `SessionContext.close()` の 1 箇所に集める。
3. **ノードを指すのはノードの参照で。** 文字列 ID は描画とネットワークの境界でだけ使い、
   境界でノードに解決する。文字列 ID をキーにした新しい状態を作らない。
4. **`{{…}}` と `data-*` のバインディングを解釈するのは `core/l2_document/dom` の `BindingPlan`・`TextTemplate`・`BindingCondition` と、その使い手だけ**（M4）。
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

CI は 2 本ある。GPU は無いので、GL と Vulkan は Mesa（llvmpipe・lavapipe）が CPU で描く:

- `build`（毎回の push）: 4 つのジョブを並べて回す。
  - `build`（Ubuntu）: `./gradlew build -x test`（全モジュールのコンパイル・ビルド時 SPIR-V 検証・`:core` の依存グラフ検査・`:core` 単独のスモーク）、`:core:test`、WPT の JS。
  - `gates`（Ubuntu）: 確保量と経路の回数（`:core:costGate`）、保持ヒープ（`:core:memoryAndLatencyGate -Pgate.only=heap`）。
  - `devices`（Ubuntu）: 画面の無い X（Xvfb。`scripts/continuous-integration/x11-headless.sh`）の上の `:core-gl:test`・`:core-lwjgl:test`・`:core-vulkan:test`（検証レイヤつき）と、Weston（`scripts/continuous-integration/wayland-headless.sh`）の上の `:core-desktop:test`。
  - `windows`: `:core:test`・`:core-desktop:test`。
- `full-tests`（手動 + 毎日 1 回）: 全テスト。書体・GPU が開発機と違うので環境差で落ちうる。毎回は回さず、失敗は注釈とサマリーに出す。同じ流れの `wpt` の仕事が WPT の段の全件を版を固定した木で走らせ、合格の一覧と比べて後退で赤になる（`scripts/web-platform-tests/wpt-nightly.sh`。容器 `ubuntu:24.04` で書体を 4 つの包みに固定。Linux の書体で合わない分は `tiers/platform-linux.txt` に指紋つきで明示し、取り直しは WSL で `bash scripts/web-platform-tests/wpt-nightly.sh -Pwpt.update` か Run workflow の `wpt_update`）。

全テストの責任は開発機が持つ（下の `ci-linux.ps1` と pre-push フック）。開発は Windows が中心なので、
**Windows で `test` が緑でも Linux だけ赤くなる**ことがある。過去の原因と、それを防ぐ仕組み:

| 過去の原因 | 防ぐもの |
| :-- | :-- |
| MOD の JAR が複数モジュールの同名 `META-INF/services/*` を重ねて `jar` が落ちた（`test` だけ回して `build` を回していなかった） | MOD はエンジンを jarJar で JAR ごと内包し、サービスの登録を結合しない（BX-367E）。`ModJarPackagingTest` が内包した JAR と入力の一致・記述子と登録の一致を検査する |
| MOD の配布 JAR が専用サーバー（LWJGL なし）で起動しない（内包した `bulix-lwjgl` が LWJGL を必須にしていた） | `bulix-lwjgl` の LWJGL は `requires static`。`JpmsDescriptorTest#theLwjglModuleResolvesWhereNoLwjglExists`、`runPackagedGameTestServer` |
| 書体の幅・種類に依るテスト（OS の書体が内蔵書体と同じ見た目になる、文字の位置が環境で違うなど） | テストは書体・OS に依存した値を断定しない（座標は文字を避ける、環境ごとに違う差を比較しない）。`scripts/ci-linux.ps1` で Linux の結果を先に見る |
| OS ごとに通る・通らないが違う合格一覧（WPT の reftest） | 常時回す WPT のスモークの組（`WptSmokeTest`。BX-324）は、テストと依存するファイルを `core/src/test/resources/wpt/smoke` に複製し、木の書体（Ahem・CSSTest）だけで描くので、どの OS でも同じ判定になり、Linux の CI でも強制する。段の全件（`:core:wptTiers`）は OS の書体を使うので Windows で更新し、Linux で合わない分は夜間の検査の `platform-linux.txt` に明示する |
| GPU の試験が、装置が無いために中断したまま緑になる（GL の 228 件中 216 件が毎回そうなっていた） | `scripts/ci-linux.sh` と CI は Mesa・Xvfb・Weston で GPU の試験を動かし、`scripts/continuous-integration/CiAbortedTests.java` が走った数の下限と中断の上限（`scripts/continuous-integration/ci-aborted-tests.txt`）を見る。落ちたら上限を上げず、画面とドライバーを直す |
| Vulkan の試験の終わりのほうで、GLFW を初期化できずに落ちる（`POSIX: Failed to create context TLS`）。CI の Ubuntu 26.04 では、インスタンスを作るたびに全てのドライバを読み、gfxstream のドライバがスレッドの鍵を残して、上限の 1,024 個を使い切っていた | `scripts/continuous-integration/x11-headless.sh`・`scripts/continuous-integration/wayland-headless.sh` が、読むドライバを lavapipe に絞る（`VK_DRIVER_FILES`）。CI と `ci-linux.sh` は同じ台本を通る |

- **Linux で検証する**には `powershell -File scripts/ci-linux.ps1` を使う。WSL の Ubuntu で `rsync` と `flock` を使い、JDK 21 はスクリプトが、JDK 25 は Gradle が取得する。大きな変更・モジュールや依存の追加・テストの追加の前後に回す。下のいずれかを 1 回選べばよい。

  | PowerShell の引数 | 実行内容 |
  | :-- | :-- |
  | なし | 全モジュールの `build test`、ヘッドレス Wayland、JS WPT |
  | `-CiGates` | 既定の内容と、push 時の CI が見る確保量・経路の回数・保持ヒープ。確保量の許容幅は手元の既定を使う |
  | `-Full` | 上記に加えて増分と全再計算の交互 A/B、遅延の全件。描画器の切り替え・確保量・ヒープ・計測の基準値に触れた変更で使う |

  作業ツリーを内容で同期し、削除したソースは取り除く。各モジュールのビルド出力を残し、成功済みのテストは Gradle が入力を照合して再利用する。性能計測は毎回直列で行う。他のビルドと重ねない。各段の秒数と終了コードは WSL の `~/.cache/efl-ci/last.log` に残る。
- **push 前フック**: `powershell -File scripts/install-hooks.ps1`（clone ごとに 1 回）。以降 `git push` で `./gradlew build -x test :core:structureCheck` が走る。`EFL_PREPUSH_LINUX=1 git push` で Linux の全件も回す。急ぐときは `git push --no-verify`。
- **CI が赤くなったら**: ジョブの「Summarize test failures」のサマリーと注釈に、失敗したテスト名とメッセージが出る（ログを開かなくても読める。注釈は API の `check-runs/<id>/annotations` でも取れる）。

## テスト

```
core/src/test/java/.../             :core モジュールのテスト（core/・WPT の移植。Minecraft を使わない）
core/src/test/fixtures/java/.../    :core 系のテストが共有する補助（GoldenFiles・TestBoxes・WptHarness ほか。公開物には載せない。MOD は借りない）
core-demo/src/test/java/.../        使い方の見本を窓なしで動かすテスト
core/src/test/resources/golden/     :core の期待出力（フレーム・実文書・スタイル・パーサ・描く項目）
core/src/test/resources/fidelity/   ブラウザ実測の期待値と既知差分の台帳
core/src/test/fixtures/resources/   :core 系のテストが読む実文書（documents/。TestDocuments）と WPT の manifest
```

- `core/` に手を入れる変更には、素の JUnit テストを付ける。`./gradlew :core:test` で画面も Minecraft もなしに実行できる
  （作業ディレクトリはリポジトリ直下）。ここが最も安く速く検証できる層。
- **テストの回し方**（24 コアの開発機での目安。2 コアの CI では並列にならず、従来と同じ直列）:

  | 場面 | コマンド | 目安 |
  | :-- | :-- | :-- |
  | 1 つのクラス・パッケージを直している間 | `./gradlew :core:test --tests '*FooTest'`（timing のメソッドも同じ絞り込みで後に続く） | 数十秒 |
  | 作業の区切り | `./gradlew :core:quickTest`（`@Tag("slow")`・`@Tag("timing")` を外す。すぐ全件を回すときは省ける） | 数分 |
  | 項目の完了（計画書の運用ルール 6） | `./gradlew :core:test :core-demo:test :core-gl:test`・`./gradlew :core:costGate`・`./gradlew :core:startupGate`・`./gradlew :core:memoryAndLatencyGate` | 全件で数分、性能計測で約 10 分 |
  | push の前（運用ルール 6） | `powershell -File scripts/ci-linux.ps1`（性能検査の選び方は上の表） | 前回の結果を再利用できる範囲による |

  - テストのクラスは JVM 4 本へ振り分けて並列に流す（1 つの JVM の中は直列。static な状態を書き換えるテストがあるので、JUnit のスレッド並列は使わない）。本数は `-Ptest.forks=N`、`-Ptest.forks=1` で従来と同じ直列。
  - **`@Tag("slow")`**: 1 メソッドで 20 秒を超えるもの（種を多数回すファズ型など）に付ける。`quickTest` からは外れるが、`test` では流れる。
  - **`@Tag("timing")`**: 実時間で合否を決めるもの。並列の JVM と同時に流すと揺れるので、`test` の後に `timingTest` が 1 本の JVM で流す。CI は `-Ptest.excludeTags=timing` で外す（`TimingTagPolicyTest` が見張る）。
  - **`costGate`** は JIT を C1 に固定して測るので、確保量は並列の数・ほかの負荷・OS に依らない（同じコードの差は 0.3% 以内）。1% を超えて増えたら不合格。
    減ったときは合格で、全体が合格した回に基準値の行も下がる（`git diff` に出るので一緒にコミットする。`-Pcostgate.readonly` なら書き換えない）。
    途中の確認は `-Pcostgate.only=voidwave`（名前で絞る）。
  - **`startupGate`** は暖機をせず、公開済みの版の JAR と今の JAR を 1 組ずつ交互に起動して比だけを見る。上限を超えても、遅いと言い切れないほど揺れた回は
    `UNSURE` と出して落とさない。機械を空けて測り直す。基準の版と上限は `core/src/benchmark/baselines/start-up.txt`。
- **エンジンは利用者（MOD）のファイルを読まない。** 試験・道具・ビルド・CI は公開した成果物の利用者を参照しない（`ModIsolationTest`）。
  実文書などの資料は `core/src/test/fixtures/resources` に置いてクラスパスで読む。
- **管理指標の上限は下げる方向にだけ動かす。** M1〜M8 は
  構造整理（BX-026）で記録した実測値から始めたもので（現在の上限は [ARCHITECTURE.html](docs/ARCHITECTURE.html) §7）、フェーズの作業で数を減らしたら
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
  `core/src/test/fixtures/resources/wpt/manifest.json` の各ケースには、固定 SHA の上流 testharness を
  ブラウザで実行した結果を `browserExpectation`（`pass` / `fail`）として書く。
  ブラウザと一致しないサブテストは `core/src/test/fixtures/resources/wpt/known-divergences.txt` に
  `<WPT のパス>#<サブテスト名> <フェーズ>: <理由>` の形で載せる
  （例: `dom/nodes/Node-nodeType.html#Element nodeType must be 1 R2: …`）。
  移植クラスは `WptBehaviorTest` を継承し、サブテストを `WptHarness.test(...)` で書く。
  `WptHarness.test` は `@WptCase` のパスとサブテスト名で台帳を引き、
  **台帳に無い失敗は回帰、台帳にあるのに通ったものは古い台帳**として落とす。
  manifest にだけ残ったケース、台帳にだけ残ったキーも `WptManifestTest` が落とす。
- **性能は全件テストの実時間で判定しない。**
  エンジンの性能は、絶対の上限と増分 / 全再計算の比を見る `./gradlew :core:memoryAndLatencyGate`、確保量の `:core:costGate`、
  起動の `:core:startupGate`、時間の主張の交互 A/B（`powershell -File scripts/ab-gate.ps1`）で判定する（計画書 §5）。
- 見た目を変えないはずの変更（鍵・記憶・データ構造の作り直し）は、WPT の全頁を前の版と描き比べる: `java scripts/web-platform-tests/wpt-page-diff/WptPageDiff.java <WPT の木> [--base <コミット>]`
  （画素・配置・当たり判定。違う頁の一覧を書き、1 頁でもあれば終了コード 1。手早い下見は `--every 50`）。1 度だけ描くので、変更の後に古い結果が残る誤りは見つからない。
  ラスタの実測 `RasterBenchmarkTest` は `-Dbenchmark.enforce=true` のときだけ閾値で落とす。
- **UA の既定値は `ua.css` が唯一の出所。** ブラウザプレビューは
  `ua.css` と組み込みテーマをそのまま同梱して読む。
  `enderframe-devkit.css` に要素セレクタを書かないこと（`CssResourcesTest` が検査する）。
- **テキストの測定の出所は 1 つ。** 文字幅・ascent・descent・行間は
  `FontFace`（`font-family` の引き当ては `FontResolver`。ゲーム内は `WebFontManager.McFontResolver` が
  システムの書体 `SystemFonts` と Minecraft の書体を振り分ける）、
  空白の畳み方は `core/l1_base/text` の `WhiteSpaceProcessing`、折り返しと行の組み立ては `core/l3_layout/inline_layout` の `InlineFlow` だけが決める。
  測定の記憶は書体の実例が持つ `TextMemo` だけにし、static の表や `ThreadLocal` に持たない。
  行送りは `LayoutMetrics.lineHeightPx`、`line-height` の解析はそこだけ。
  **描画側（コアの `TextRaster`・MOD の `MinecraftHostTextures`）でテキストを測り直さないこと。**
  `font.width` / `plainSubstrByWidth` でレイアウトの決定をやり直すと、
  予約した行数と見える行数が食い違う（BX-002 以前がその状態だった）。
  システムの書体の字の位置は `OutlineFontFace.positions`（測定と同じ値）を使う。
  Minecraft の書体の倍率は `fontSizePx / BitmapFontFace.DEFAULT_UNITS_PER_EM` で、
  描画時に丸めてはいけない（送り幅が変わって測定と合わなくなる）。
- **Chrome の実測と比べるテスト**（`ChromeTextMetricsParityTest`・`ShowcaseChromeParityTest`・`ToggleBaselineTest`・
  `FieldsetLegendChromeParityTest`）はシステムの書体で組むので Windows でだけ走る。期待値は Chrome（Windows）で採った値で、
  エンジンの出力を期待値にしない。一覧は [COVERAGE.html](docs/COVERAGE.html) の §5「コーパスの外でブラウザと突き合わせているもの」。

---

## セキュリティ

- **エンジン（`:core` 系）は JNA・外部プロセス・ローカルの HTTP サーバーを持たない。** 動画の復号はホストが
  `spi.media.VideoDecoder` で渡し（単体アプリは `:core-desktop` が FFM で OS のデコーダを呼ぶ）、JNA と yt-dlp は MOD の実装だけにある
  （同梱の DLL とループバックの中継は BX-216 で消した）
  （`ModuleDependencyGuardTest#engineModulesHaveNoNativeBridgeProcessesOrHttpServer`）。

---

## 枝（計画書 §1.17 決定 CC）

| 枝 | 役割 |
| :--- | :--- |
| `dev` | **既定の枝。** 開発・テスト・計測・計画書の全て。依存の要る検証（他エンジンとの比較〔Node・Chrome・Firefox・JavaFX・Playwright〕・`docs/COVERAGE.html` の生成〔Python〕・これから足すファズ〔Jazzer〕・JS が要る WPT〔GraalJS〕・macOS の CI・見本の動画）もここに置く。コミットと push はこの枝へ |
| `main` | **配布用の枝。** テストと道具を外し、エンジンの源・ビルドの設定・LICENSE・利用者向けの文書だけを持つ。`dev` の全件緑のコミットから `scripts/release/MakeDistribution.java` が生成する（下の「公開」）。直接コミットしない。最初の生成は BX-251 の alpha（それまで枝は無い） |

ビルドの設定は 2 つに分けて置く。公開物を組むのに要るものは各モジュールの `build.gradle`（`main` にも入る）、試験・計測・デモ・検査の道具は
`dev.gradle`（`build.gradle` があるときだけ読む。`main` には入らない。`:core` の中身は関心事ごとに `gradle/core-*.gradle` に分けた）。`main` に入れるファイルを増やすときは `scripts/release/distribution/files.txt`
に足し、`main` だけのファイル（`release.yml` ほか）は `scripts/release/distribution/main/` に置く。番人は `DistributionTest`。

配布物（Maven Central の jar・POM）に依存を出さないことは、枝の形ではなくビルドの設定で守る（`verifyPublishedPoms`）。

---

## 公開（Maven Central。計画書 §3.6 の BX-251）

出した版は消せず、上書きもできない。手順は alpha・beta・RC・GA で同じ。

1. `dev` で全件の試験と `scripts/ci-linux.ps1 -Full` を緑にしてコミットする。
2. 配布の木を試しに組む（出力先は空のディレクトリ）: `java scripts/release/MakeDistribution.java <コミット> <版> --out <ディレクトリ>` の後、その中で
   `./gradlew publishMavenJavaPublicationToLocalRepoRepository :core:verifyPublishedPoms`。同じ版で `dev` から組んだ公開物とバイトで一致する。
3. 手元の `main` に積む: `java scripts/release/MakeDistribution.java <コミット> <版> --branch main`。作業木に触れず、push もしない。中身を見てからタグ
   `v<版>` を付け、`main`、続けてタグを push する。
4. タグの push で `release` が動き、確かめの後に環境 `maven-central` の承認を待つ。GitHub の Actions で承認すると、組み立て・署名・bundle の検査をして
   Central Portal へ送る（公開はしない）。
5. Central Portal の Deployments で検証の結果を確かめて Publish を押す。別のプロジェクトの依存から取れることを確かめ、GitHub の Release を書く。

1 回だけ用意するもの: Central Portal の User Token（`CENTRAL_USERNAME`・`CENTRAL_PASSWORD`）と、公開鍵を鍵サーバーに載せた署名の鍵
（`BULIX_SIGNING_KEY` = ASCII 形式の秘密鍵、`BULIX_SIGNING_PASSWORD`）。リポジトリの環境 `maven-central`（承認者を本人にする）の Secrets に置く。

第三者のデータや生成物を成果物に足したら、`THIRD_PARTY_LICENSES.txt` に出所・許諾・入る成果物を書く（`CandidateInspector` と
`DistributionTest` が見る）。試験の資料（WPT・書体ほか）は公開物に入らず、それぞれの木の中の許諾の文に従う。

---

## コミットとプルリクエスト

- 件名は `type(scope): 日本語の要約 (BX-NNN)`。`type` は `feat` / `fix` / `refactor` / `perf` / `test` / `build` / `docs` / `chore`、番号は [段の一覧](docs/plan/stages/README.md) の番号（どの段でもない仕事には付けない）。
- 本文は、後から読む人が差分を開かなくても、意図と引き換えにしたものが分かるように書く。次の見出しの文にする（箇条書きの記号は使わない。1 行は全角 45 字くらいで折り、続きは空白 2 つで始める）。

  ```
  fix(paint): 流れの外の層を、間にある重ねの文脈の子として描く (BX-313)

  段: BX-313 シーンの木を描く順の木にする
  問題: 変える前に何が困っていたか。原因も。
  変更: 何をどう変えたか。中心になるクラスの名前も。
  採らなかった案: 試すか検討してやめた案と、その理由（あれば）。
  トレードオフ: 何と引き換えにしたか。残った穴、遅くなった所、増えた制約。
  検証: 試験・計測・番人の結果。回していない検査も書く。
  そのほか: 文書の更新、周りの整理など（あれば）。
  ```
- `feat`・`fix`・`perf`・`refactor` は「問題」「変更」「トレードオフ」を必ず書く。無ければ「無し」、分からなければ「記録なし」とし、理由を作らない。
- 1 コミット 1 関心事。整形だけの変更を実装の変更と混ぜない。
- 不具合を直したコミットは、同じコミットで `core/src/test/resources/regression-catalog.txt` に 1 行足す（先に `FrameOracle` か既知欠陥の変異で再現する）。
- `./gradlew build test` が通らないものは出さない。CI も同じコマンドを走らせる。
- ライセンスは `Apache-2.0`。貢献はこのライセンスで配布されることに同意したものとして扱う。
