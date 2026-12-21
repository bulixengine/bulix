# M6f-7H の事前レビュー: 分割前にやること・危険な構造

2026-12-21 調査、基準コミット `ead50693`（7G-4。push 済み・`ci-linux.ps1 -Full` 緑）。読むだけの調査で、コード・計画書・ビルドの設定は変えていない。対象は [M6f-7H](../plan/PUBLIC_API_DESIGN.md#m6f-7h) の手順と、その後の [M6a-5](../plan/ENGINE_REARCHITECTURE_PLAN.md#m6a-5)（別リポジトリへの切り出し）の前提。行番号は調査時のもの。

**結論**　7H の手順のままだと、ゲームの中の確認を分割の前後で 2 回行うことになる。7H で確かめる MOD は、エンジンのクラスを MOD の JAR へ展開した形のまま。jarJar で別のモジュールに分ける分割後の形は、M6a-5 まで一度も動かない（[A1](#a1)）。ほかに、7H を始める前か 7H の中で決めることが 10 件ほどある（[B](#b)〜[D](#d)）。

| 区分 | 件数 | 内容 |
| --- | ---: | --- |
| [A　7H の手順そのもの](#a) | 5 | 検証する形・候補の版・やり直しの規則・実機の準備・前提（済み） |
| [B　JPMS 化（手順 2）で先に決めること](#b) | 5 | `EnginePlatform` と番人、装置モジュールの export、古い SPIR-V の混入、資源の読み方、細目 |
| [C　公開契約のレビュー（手順 1）](#c) | 3 | エンジンだけが実装する口の印、公開の record、初版の印 |
| [D　分割（M6a-5）に向けた準備](#d) | 6 | MOD のビルドの結合、MOD の配置、jarJar、履歴、文書と CI、外部利用例 |

推奨する順序は [末尾](#order)。

<a id="a"></a>

## A　7H の手順そのもの

<a id="a1"></a>

### A1　7H で確かめる MOD の形が、分割後の形と違う（最重要）

- **今の形**　MOD の JAR はエンジンのクラスを展開して入れる（`mod/build.gradle:211-225`。`jar { from(project(path).sourceSets.main.output) }` を `:core`・`:core-gl`・`:core-lwjgl` に対して行い、`META-INF/services` だけを `mergeServiceFiles` で結合する）。開発の起動でも、3 つのソースセットを 1 つの MOD にまとめる（`:116-123`）。そのため、ゲームの中ではエンジンと MOD が **同じモジュール** に入っている。
- **7H の手順 4**　候補の JAR に対して MOD を組むが、展開の形を変える記述は無い。jarJar で別のモジュールにする分割後の形は、M6a-5 まで一度も動かない。
- **分割後に初めて表に出る失敗の種**
  - `ServiceLoader.load(X.class, X.class.getClassLoader())` が core に 10 か所ある（`host/BulixEngine.java:124`・`core/paint/gpu/GpuBackends.java:26`・`platform/window/WindowSystem.java:50`・`common/VideoDecoderBridge.java:40-41` ほか）。FML のモジュールの層の中で、これが実装を見つけられるかはまだ確かめていない。jarJar で入れた JAR の種類（ライブラリかゲームのライブラリか）と、置かれる層も確かめる。
  - クラスを基準にした資源の読み込み（[B4](#b4)）。名前のあるモジュールの中では、他の JAR の資源を見られない。
  - 7H で入れる `module-info.class` は、展開の形では 3 つが同じ名前で衝突する（展開の処理は重複したエントリで落ちる。`mod/build.gradle:184-186` の注釈）。
- **提案**　jarJar への切り替えを 7H の手順 4 へ前倒しする。「jarJar はプロジェクト依存を扱えない」（`mod/build.gradle:184`）という制約は、MOD が候補の版を座標（ローカル Maven）で依存すれば無くなる。こうすれば、約 30 項目のゲーム内確認（[進捗表](../plan/ENGINE_REARCHITECTURE_PLAN.md#mod-progress) の 7C〜7G）を 1 回で済ませられる。

### A2　「同じ候補」をやり直す規則が無い

不具合を 1 つ直すたびに候補が変わる。どの変更でどの検証をやり直すかを決めておかないと、ゲーム内確認を何度も回すことになる。例: MOD だけの修正ならエンジン側の検証（JPMS・外部利用例・3C）はやり直さない。エンジンの公開署名が変わったら全部やり直す。

### A3　候補の版を区別できない

エンジンの版は固定の `2.0.0` で SNAPSHOT でもない（ルートの `gradle.properties` の `engine_version`）。同じ版で出し直すと、ローカル Maven のキャッシュでどの候補か区別できない。MOD も同じ `build/repo` へ公開する（`mod/build.gradle:171-182`）。候補ごとに版を付けること（例 `2.0.0-rc.N`、またはコミットのハッシュを添える）を、7H の記録の項目に足す。

### A4　ゲーム内確認の前に MOD に作業が要る

- 7C で「7H で確認する」とした **コンテナの画面とゴーストの品物** には、操作できる見本が無い（頭の無い試験 `HeadlessContainerScreenTest` だけ）。
- **IME** は窓への `PostMessage` では変換を起こせず、人の手で操作する必要がある。
- どちらも、候補を作る前の準備として 7H の表に入れる。

### A5　前提の確認

7G-4（`ead50693`）は push 済みで、`scripts/ci-linux.ps1 -Full` も緑（調査の後で確認）。7H の開始時点の Linux の緑として記録に残す。

<a id="b"></a>

## B　JPMS 化（手順 2）で先に決めること

### B1　`EnginePlatform` を移すと、今の番人と矛盾する

- **今の形**　`host.EnginePlatform`（`@ApiStatus.Internal`。入れ子に `EngineSpec`・`ViewSpec`・`Engine`）と `inspect.InspectableView` は公開のパッケージにある。実装は `common.EngineRuntime$Platform` と `common.EngineSurface`。`BulixEngine.platform()` が `ServiceLoader` で毎回引く（`host/BulixEngine.java:123-127`。結果を覚えない）。
- **矛盾**　移した後も、公開の `host`・`inspect` のクラス（`BulixEngine`・`View`・`DocumentTransform`・`HttpFetcher`・`OfficialDecoders`・`OfficialExtensions`・`Inspector`）は、バイトコードで移した型を参照する。この参照は次の 4 つの番人が禁じている。
  - `PublicFaces.ALLOWED`（`host` から `internal` への依存を許さない。`core/src/test/java/io/github/bulixengine/api/PublicFaces.java:34-50`）
  - `CoreApiBoundaryTest` の禁止の接頭辞 `io.github.bulixengine.internal.`
  - `PublicApiLeakTest.java:58-60`（公開クラスの定数プールに `internal/` があれば落ちる）
  - `PublicApiMigrationTest`（台帳 `public-api-migration.txt:9`・`:250` の 2 行が「もう無い型の行」になる）
- **決めること**　番人を緩めない規則なので、許す型を 1 つだけ名指しして台帳に分類する、といった形を設計で先に決める。`api-signatures.txt` の `EnginePlatform` の 54 行も同時に外れる。

### B2　装置の 4 モジュールには公開の範囲の定義が無い

- 公開のパッケージの定義と署名の台帳は core だけにある（`api-signatures.txt` は core のパッケージだけ）。`gl`・`lwjgl`・`vulkan`・`desktop` には無い。
- 公開の型（調査時）
  - `gl`: `Gl`・`GlApi`・`GlDevice`・`GlPlatform`・`GlSurface`
  - `lwjgl`: `GlfwWindowSystem`・`LwjglGl`・`LwjglGlApi`・`LwjglGlBackendProvider`
  - `vulkan`: `VkBackendProvider`・`VkContext`・`VkDevice`・`VkSurfaceHost`・`VkSwapchain`
  - `desktop`: `FfmNativeCall`・`desktop.gl.FfmGlApi`・`GlFunctions`・`WaylandWindowSystem`・`Win32WindowSystem`・`Win32Window`・`Win32Clipboard`
- モジュールどうしの利用: `desktop` は `gl` の 4 型と `vulkan` の 3 型を使い、`lwjgl` は `gl` の 3 型を使う。MOD の本番はどれも直には使わない（`ServiceLoader` の実装として実行時に要るだけ）。
- **決めること**　何を export するか（全体に出すか、`exports … to` で相手を限るか）と、4 モジュールに署名の台帳を足すか。

### B3　ローカルの JAR に古いパッケージが混ざっている

- 手元の `core/build/libs/bulix-core-2.0.0.jar` に `com/nishiyu/enderframelib/...` の項目が 20 ある（SPIR-V。2026-12-16 の改名前の出力）。`build/repo` の JAR も同じ。旧い `core/kernel/gpu/shader/spirv` の場所の出力も残っている。
- **原因**　`compileShadersSpirv`（`core/build.gradle:397-410`）が出力先を消さずに書く（`generateCssSources` は消している）。
- **影響**　名前のあるモジュールにすると、`com.nishiyu.enderframelib.core...` などの余計なパッケージを持つことになる。開発機で作った候補にだけ混ざり、クリーンビルドの CI では混ざらないので気付きにくい。`build/libs` には改名前の `enderframelib-core-*.jar` も残っている。
- **対処**　このタスクで出力先を消してから書く。`verifyPublishedPoms` で JAR の中身が `io/github/bulixengine/**` と `META-INF` だけであることを検査する。候補はクリーンビルドから作る。

<a id="b4"></a>

### B4　`classpath:` と `/assets/<ns>/` の既定の読み方が、名前のあるモジュールでは働かない

- 名前のあるモジュールの中の `Class.getResourceAsStream` は、そのモジュールの中しか探さない。利用者や MOD の JAR にある資源は見えなくなる。
- 該当する所
  - `common/DocumentLoader.java:43,76`（`DEFAULT_RESOURCE_TEXT_RESOLVER` が `ns:path` を `/assets/<ns>/<path>` へ）
  - `core/net/ResourceUrls.classpathResource` を通る `classpath:` と先頭が `/` の URL（`ImageProvider.java:506,572`・`FontSources.java:137`・`Scene3DDomSync.java:477`）
- 今の MOD は、core を MOD の JAR へ展開しているので動いている。MOD 本体は `View.Builder#resources`（`McResourceText`）を使うので影響は小さいはずだが、頁の中の `/` で始まる画像の URL などは候補で確かめる。
- core 自身の資源（`css/ua.css`・`entities.txt`・`line-break.txt`・`brotli-dictionary.bin`・`preview/**`・SPIR-V）は core のクラスから読むので、名前のあるモジュールでも読める。
- **決めること**　一般の利用者に対する既定の動作（ホストが読み手や `ClassLoader` を渡す口にするか）を契約として決める。

### B5　その他の JPMS の細目

- **GL の試験を `core-gl` へ移す件**　`core/src/test/java/io/github/bulixengine/gl/` に 35 本ある。次のものに依存しており、手順 2 の 1 行で済む量ではない。
  - `GlDevice` の package-private の口（`core-gl/.../GlDevice.java:181-206` の `currentSegment`・`fenceWaits`・`flushBuffersForTest` ほか）
  - core の試験側にある `core.paint.DecorationCorpus`（testFixtures ではない）
  - ゴールデンの資源（`/golden/frames.txt`）と `TestDocuments`・`GoldenFiles`
  - core の内部の import（`core.paint.gpu` だけで 81 か所）と `lwjgl.LwjglGlApi`
  - `core-gl/build.gradle` には試験の依存も試験のタスクも無い。`PortabilityRatchetTest.java:197` は `/bulixengine/gl/` の場所を特別扱いしている。
- **testFixtures の JAR**　`common`・`platform.gpu`・`api`・`bench`・`wpt` のパッケージを持つ。前の 2 つは、モジュールパスに載せると bulix-core と分割パッケージになる（今は `core-vulkan`・`core-desktop` の試験がクラスパスで使う）。
- **`uses` と `provides`**　core の `uses` は 10 個要る。うち 5 つは export しない内部のインターフェース（`NodeServices`・`CanvasBacking$Factory`・`ColorSyntax`・`ImageDecoder`・`ColrV1Renderer`）で、実装も core にあるので許される。名前のあるモジュールでは `META-INF/services` は読まれないので、`provides` が要る（クラスパス用の登録も残す）。`VideoDecoder` の実装を出すモジュールは無いが、`uses` は要る。
- **native access**　`core-vulkan/build.gradle:56`・`core-desktop/build.gradle:63` の `Enable-Native-Access: ALL-UNNAMED` を、モジュールの名前（`io.github.bulixengine.vulkan`・`io.github.bulixengine.desktop`）に直す。試験・起動のタスクの `--enable-native-access=ALL-UNNAMED` も同じ。
- **`Class.forName`**　`LwjglGlBackendProvider.java:21-22` が `org.lwjgl.opengl.GL`・`org.lwjgl.glfw.GLFW` を名前で引く。`requires org.lwjgl.opengl`・`org.lwjgl.glfw` が要る。
- **JDK のモジュール**　core は `java.desktop`・`java.net.http`・`java.management`・`java.xml` と **`jdk.management`**（`StageProfiler.java:174` の `com.sun.management.ThreadMXBean`）を要する。jlink で作った実行環境ではこのモジュールが必須になる。
- **依存の JAR**　`annotations`（`org.jetbrains.annotations`）・`slf4j-api`（`org.slf4j`）・`gson`（`com.google.gson`）・LWJGL 3.3.3（`org.lwjgl`・`.opengl`・`.glfw`）は、どれも本物の `module-info` を持つ。gson は JSON の木の API だけを使うので `opens` は要らない。
- **`verifyPublishedPoms` の検査**　`Automatic-Module-Name` が JPMS の名前と等しいことを確かめている。`module-info` を入れたら検査を替える。
- **反射**　`MethodHandles.lookup()` と `VarHandle` は全て自分のモジュールの型が相手。`setAccessible`・`Proxy`・`sun.*`・`jdk.internal` は無い。

<a id="c"></a>

## C　公開契約のレビュー（手順 1）

### C1　エンジンだけが実装する口に印が無い

- `@ApiStatus.NonExtendable` が付いているのは 8 型（`ElementHandle`・`FrameSnapshot`・`Invalidation`・`ViewElements`・`ViewFrames`・`ViewInput`・`ViewOutput`・`Scene3D`）、`sealed` は 5 型（`HostDrawing`・`HostImage`・`HostInput`・`HostGpu`・`Signal`）だけ。
- 次の口にはどちらも無い: `View`・`ViewState`・`ResourceBudget`・`ExtensionContext`・`ExtensionResources`・`Inspector`、`web` の 82 のインターフェース（`web` には印の付いたものが 0）。
- このままだと、後からメソッドを足すことが破壊的変更かどうか決まらない。公開の全てのインターフェースを「利用者が実装する口」（`ImageSource`・`HostFont`・`ElementRenderer`・`VideoDecoder`・`AudioOutput`・`GpuBackendProvider`・`WindowSystem`・`NativeCall`・`HttpFetcher`・`ViewLifecycleListener` ほか）と「エンジンだけが実装する口」に分け、後者に印を付けて番人で固定する。

### C2　公開の record

- **利用者が作る record**（`WindowSpec`・`PipelineDesc`・`TextureDesc`・`ViewFont`・`TextureHandle`・`IntrinsicSize`・`SurfaceImage`・`EncodedImage` ほか）は、後から要素を足すとコンストラクタが変わり、互換を保てない。
- **エンジンが作って渡す record**（`HostTextRun`・`HostDrawSlot`・`HitResult`・`EditState` ほか）は、要素を足すと分解のパターンと利用者の試験のコンストラクタが壊れる。
- **配列を持つ record**（`SurfaceImage(int[] argb)`・`EncodedImage(byte[] data)`・`GpuBindings`）は、`equals` が中身ではなく参照の同一性で比べる。「同じ配列は 1 度だけ復号する」はこの性質に頼っているので、Javadoc に書く。
- 計画書が名指ししている `HostTextRun` だけでなく、全ての公開 record（公開のパッケージに 40 余り）を見直す。

### C3　初版の印がそろっていない

初めての配布は 2.0 なのに、`@ApiStatus.AvailableSince("1.0")` が 67 か所、`("1.1")` が 1 か所残る（`View`・`ViewState` ほか。`"2.0"` は 183 か所）。

<a id="d"></a>

## D　分割（M6a-5）に向けた準備

### D1　MOD のビルドがエンジンのソースを直に読んでいるのに、番人が見逃している

- 直に読んでいる所: `evaluationDependsOn`（`mod/build.gradle:19-21`）、`project(':core').sourceSets`（`:119-121`・`:214`）、`project(it).file('src/main/resources/META-INF/services')`（`:191`）、`verifyModJarServices` の期待する一覧（`:236`。エンジンのソースのフォルダから作る）。
- `ModHealthRatchetTest:336` の正規表現（`(core|core-…)/(src|build|demo|baseline)`）は、この形を捕まえない。
- **対処**　MOD が候補の座標で依存するようにし（[A1](#a1)）、`verifyModJarServices` は候補の JAR を入力にする。番人に `project(':core` の形を足す。

### D2　MOD リポジトリの配置を決める

- MOD の試験 11 本が `mod/` から始まるパスを直書きしている（`ModHealthRatchetTest:31-37`〈`mod/build/classes/java/test` を含む〉・`ArchitectureTest:37-38`・`ApiBoundaryTest:25`・`ModDocLinksTest:21,24`・`PacketBandwidthTest:36`・`MediaRedirectTest:28-30` ほか）。台帳 `mod/src/test/resources/mod-line-ceilings.txt` の行も `mod/src/main/java/...` で始まる。接頭辞なしの場合も扱うのは `ModStaticStateRatchetTest:44` だけ。
- MOD の試験の作業ディレクトリはリポジトリ直下（`mod/build.gradle:279-281`）。`PacketBandwidthTest:134`・`HeadlessStateBandwidthAndMemoryTest:162` はルートの `build/reports` へ書く。
- **決めること**　分割後も `mod/` の下に置くか、ルートを 1 か所で求める補助を先に入れるか。

### D3　jarJar で入れるもの

- `bulix-lwjgl` の POM は LWJGL を `api` で依存する（`core-lwjgl/build.gradle:65-67`）。Minecraft が LWJGL・gson・slf4j を既に持つので、jarJar で入れてはいけない。推移的な依存をどう扱うかを確かめる。
- 他の MOD も Bulix を同梱したときに備えて、jarJar の版の範囲を決める。
- MOD の `neoforge.mods.toml` は今 neoforge と minecraft だけに依存し、jarJar の設定は無い。MOD の本番に `META-INF/services` は無い（`mod/build.gradle:190` の「McHostElements などの登録」は古い注釈）。

### D4　履歴の分け方

- 2026-11-27（`75f21844`）より前は、MOD がリポジトリのルート（`src/` とルートのビルドの設定）にあった。2026-11-02（`b4d519bc`）より前は、エンジンもルートの `src/` に `com.nishiyu` のパッケージであった。`git filter-repo` でパスだけを見て分けると、両方とも 11 月より前の履歴を失う。
- 履歴には 23〜25 MB の `lunex_video.dll` が 3 つ（`src/…natives` と `mod/…natives`）ある。
- **決めること**　11 月より前の履歴を残すか。残すならパスの読み替えの規則を作る。

### D5　文書・CI・共有の設定

- **文書のリンク**　エンジン → MOD が約 39（`README.md` の 9 行〈`mod/LICENSE` のバッジほか〉・`docs/ARCHITECTURE.md`・`docs/README.md`・計画書・`docs/plan/archive/00_*.md` ほか）、MOD → エンジンが 6（`mod/README.md:9-10`・`mod/docs` の 3 ファイル）。エンジンの `DocConsistencyTest` と MOD の `ModDocLinks` は、どちらもリンク先が無いと落ちる。分割の時に絶対 URL にする。`CONTRIBUTING.md` には `:mod` の行が約 15 ある。
- **POM**　url と scm がまだ `github.com/nishiyu24/EnderFrameLib` を指す（`core/build.gradle:184,198-200`・`gradle/publish-core-module.gradle:33,47-49`）。署名（signing）の設定は無い。
- **CI**　`build.yml:93` が同じジョブで `:mod:runGameTestServer` を回す。`full-tests.yml:39` は両方を `build test` し、`:52-53` は MOD の報告だけを上げる。`scripts/ci-linux.sh:80-81,104,124`・`.githooks/pre-push` は 1 つの木を前提にする。環境変数 `EFL_CI_*`・`EFL_PREPUSH_LINUX` は MOD の名前のままエンジン側の仕組みにある。`TimingTagPolicyTest` は `.github/workflows` を読む。
- **共有の設定**　ルートの `gradle.properties` の `configureondemand=true` は `:mod` を設定しないためだけにある。`configuration-cache=false` は ModDevGradle の回避。LWJGL 3.3.3 は 3 か所（`core/build.gradle:44`・`core-lwjgl`・`scripts/consumer-check`）、junit・slf4j・jna の版は core と MOD に重ねて書いてある。
- **古い注釈**　`core/build.gradle:82` と `CONTRIBUTING.md:210` は「testFixtures を `:mod` と共有」と書くが、MOD はもう使っていない。

### D6　外部利用例の検査（`scripts/consumer-check`）

- 内部の `core.paint.gpu.GpuBackends` を import し、提供者が `["gl"]` と等しいことを確かめる（`ConsumerCheck.java:5,31`）。
- `Class.forName("io.github.bulixengine.common.StandaloneViewer")`（`:43`）で内部の型を引く。`core-desktop/build.gradle:98` の開発用の起動も同じ型を `mainClass` にしている。
- `ConsumerCheck` は無名のパッケージにあるので、モジュールパスの利用例には使えない。依存は `build/repo` から取り（ローカル Maven ではない）、Java 21・クラスパス・core と gl と lwjgl だけ。`:core:verifyPublishedModules`（`core/build.gradle:741-748`）が走らせる。
- 7H の手順 3 の予定どおり公開の口へ移し、名前のある利用側のモジュールを新しく作る。

<a id="order"></a>

## 推奨する順序

1. 設計を決める: B1（`EnginePlatform` の置き場と番人）・B2（装置モジュールの export）・B4（資源の既定の読み方）・D2（MOD リポジトリの配置）・A2（やり直しの規則）。
2. 手順 1 の契約レビュー（C1〜C3）。
3. JPMS 化と B3（JAR の中身の検査）・B5。
4. 候補の版を付け（A3）、MOD を jarJar で単独に組む（A1・D1・D3）。外部利用例を公開の口とモジュールパスで動かす（D6）。
5. A4 の見本を用意してから、ゲーム内確認を 1 回で済ませる。
6. 手順 5 の共通の回帰試験。D4・D5 は M6a-5 の準備として並行してよい。

## 調査の方法

計画書の 7H・M6a-5・進捗表を読み、コードとビルドの設定を grep と読みで調べた。2 つの調査（JPMS 化の障害と、分割時の結合点）は別の作業者に分けて行い、要の主張は手元で確かめた: MOD の JAR へのクラスの展開と開発の起動のまとめ（`mod/build.gradle:116-123,184-225`）、`EnginePlatform` を `ServiceLoader` で毎回引くこと、公開のインターフェースの印の数、ローカルの JAR の `com/nishiyu` の 20 項目。試験とビルドは走らせていない。
