# スタンドアロン実行（Minecraft なしで HTML を表示する）

`:core` モジュールは Minecraft / NeoForge に依存しません。HTML/CSS を、窓か PNG に出せます。窓はクラスパスにある窓の系（`WindowSystem`）で開きます: Windows は `:core-desktop` の Win32 の窓（FFM。OpenGL を WGL で直に使い、使えなければ CPU で描く）、それ以外の OS は `:core-lwjgl` の GLFW の窓（OpenGL）。Linux の Wayland の窓（`:core-desktop`。FFM）は作っている途中で、`--window wayland` で選ぶ（下の「Linux: Wayland の窓」）。`--window win32|wayland|glfw` で窓の系を、`--render auto|software|gpu|vulkan` で描き方を選べます（`vulkan` は Win32 と Wayland の窓で FFM の Vulkan に描きます。作れなければ開きません。GLFW の窓は `vulkan` を断ります）。
ライブラリとして組み込む方法は [core/README.md](../core/README.md)、ビルドとテストのコマンドは [CONTRIBUTING.md](../CONTRIBUTING.md) を参照してください。

## 必要なもの

- JDK 21（`:core`・GLFW の窓の `:core:runViewer`）。Windows の純 Java の窓・動画と音の再生（`:core-desktop`）と Vulkan（`:core-vulkan`）は JDK 25（Gradle が取得します）
- 窓で表示するとき: OpenGL 3.2 core が使える環境（ふつうのデスクトップ）。Win32 の窓は使えなければ CPU で描きます。PNG 出力だけなら GPU も窓も要りません

## 1. Gradle で動かす（いちばん簡単）

リポジトリ直下で実行します。`:core:runViewer` は `:core-lwjgl` の GLFW の窓で開き、LWJGL のネイティブを自動で足します。動画の復号の口を持たないので、`<video>` には「この環境では再生できない」と描きます（再生は下の `:core-desktop:runViewer`）。

```bash
# 窓で表示（幅 高さ は省略可。既定 1024×768）
./gradlew :core:runViewer --args="core/src/testFixtures/resources/documents/voidwave.html 1280 800"

# 自分の HTML / Web 上のページ
./gradlew :core:runViewer --args="C:/path/to/page.html 1280 800"
./gradlew :core:runViewer --args="https://example.com/ 1024 768"

# 窓なし（CPU 描画）で PNG に保存。--after はアニメーションが進んだあとの見た目（ms）
./gradlew :core:runViewer --args="page.html 1280 800 --png out.png --after 5000"
```

オフライン環境では `--offline` を付けます。

### Windows: LWJGL の窓を使わない単体ビューア（Java 25）

`:core-desktop` を載せた単体ビューアは、Windows では Win32 の窓を FFM（`java.lang.foreign`）で直に開き、窓の DC に WGL で OpenGL 3.2 core のコンテキストを作って GPU で描きます（GL の関数は FFM で呼ぶ。呼び出しの部品は `scripts/GenGlBindings.java` が Khronos の `gl.xml` から生成）。OpenGL 3.2 を作れない環境では CPU で描いて出します。GLFW も OpenGL の LWJGL も使いません（書体も純 Java の読み手と塗りです）。`<video>` は Java の分離器と OS のデコーダ（Media Foundation）で、音は `javax.sound.sampled` で再生します。Windows 以外は GLFW の窓（`:core-lwjgl`）で開きます。

```bash
./gradlew :core-desktop:runViewer --args="C:/path/to/page.html 1280 800"
# CPU で描く（--render gpu は GPU で描けなければ開かない）
./gradlew :core-desktop:runViewer --args="C:/path/to/page.html 1280 800 --render software"
# Vulkan で描く（Vulkan のローダを FFM で呼ぶ。LWJGL を使わない）
./gradlew :core-desktop:runViewer --args="C:/path/to/page.html 1280 800 --render vulkan"
```

- 窓の中の画素 = CSS px（等倍）。大きさの変更・移動の間も描き直す（GLFW の窓は画面の倍率〈content scale〉で描く）
- マウス（左・右・中）・ホイール（縦・横）・キー・文字（サロゲートの組を含む）・クリップボード（テキスト）が使える。印字キーの DOM の `key` は今のキーボードの配列から引く
- `BulixEngine.html(...).openWindow()` も、クラスパスに `:core-desktop` があれば Windows ではこの窓で開く（`WindowSystem#available` と `#priority` で選ぶ。名前で選ぶときは `StandaloneViewer` の `--window`）。下の「公開 API で窓を開く」
- 窓の種類に依らない部分（入力を CSS px にしてビューへ渡す・大きさと倍率の変化に描画先とビューを追わせる・複数の窓を回す・描くものが無い間は眠る）は `:core` の `WindowedView`・`WindowApp` が持つ。新しい窓の系は `WindowSystem`・`PlatformWindow`・`PresentTarget` を実装して `META-INF/services` に登録する
- 窓は Per-Monitor DPI v2 で開き、倍率は画面の DPI ÷ 96（別の DPI の画面へ移しても CSS px の大きさは変わらない）。IME（IMM32。候補の窓はキャレットの下）・CSS の `cursor`・`app-region: drag | no-drag`（頁が描く題の棒）が使える
- `--frameless` で OS の枠と題の棒の無い窓を開く（全面が頁。大きさを変えられる窓は縁で大きさを変えられる）。頁の題の棒と閉じる・最小化・最大化のボタンは下の「自前の枠」

### 公開 API で窓を開く（`openWindow(setup)`。M6f-7W）

`StandaloneViewer` は開発の道具（内部の型 `StandaloneHost` を渡す）で、アプリは公開の `View` を受け取る `View.Builder#openWindow(Consumer<? super View>)` で窓を開きます。初期化は最初の文書を組んだ後、初めて描く前と入力を渡す前に、論理のスレッドで 1 度だけ呼ばれます（その中の変更が最初の表示に出る）。大きさの変更・`view.load(...)` では呼び直さないので、文書を替えたときの登録は `ViewLifecycleListener#onLoaded` で行います。

```java
BulixEngine.empty().size(320, 200).openWindow(view -> {
    var count = signal(0);                       // io.github.bulixengine.ui.Signals
    render(div(p("Count: ", count),              // io.github.bulixengine.ui.UI
               button(onClick(e -> count.update(c -> c + 1)), "Increment")),
           view.window().getDocument().getBody());
});
```

- 書体・画像・翻訳・拡張・エンジン・スクリプトの設定は `build()` と同じものを使う。窓が決めるもの: 開いた後の大きさ・倍率（`size`・`devicePixelRatio` は最初の値）・描き方（`target`・`gpu` は使わない）・時刻（実時計）・論理のスレッド（常に専用のスレッド）。`manualTime()`・`sink(...)`・`hostDevice(...)` は窓を開く前に理由つきで断る
- 窓がビューを描くので、そのビューの `frame`・`render`・`pixels`・`resize`・`stepLogic`・`openOutput` は `IllegalStateException`。窓の大きさの変更は `ViewLifecycleListener#onResized` で知らせる
- 窓を閉じた・開けなかった・初期化が投げたときはビューを閉じ、`BulixEngine.html`・`empty` で作った専用のエンジンも閉じる。`engine.createView()` で渡したエンジンとその他のビューは残る。初期化の例外はそのまま（検査例外は `IllegalStateException` に包んで）投げる
- 見本: `core/src/apiSample/java/io/github/bulixengine/sample/WindowSamples.java`（電源のボタンと上のカウンター。公開 API だけを使う。`ApiSampleTest` が検査する）

### Linux: Wayland の窓（作っている途中。計画書 §3.8 M6j）

`:core-desktop` は Linux の Wayland のコンポジタに FFM で直に繋ぐ窓の系も持ちます（`libwayland-client`・`libxkbcommon`・`libwayland-cursor` を呼ぶ。LWJGL・GLFW を使わない。プロトコルの呼び出しの表は `scripts/GenWaylandProtocols.java` が `scripts/wayland` の XML から生成）。描き方は CPU（`--render software`。`wl_shm`）・GL（`gpu`。EGL の `libEGL`・`libwayland-egl`）・Vulkan（`vulkan`。`VK_KHR_wayland_surface`）から選べ、`auto` は GL を作れなければ CPU で描きます。分数の倍率・IME などがまだ無いので、Linux の既定は GLFW の窓のままです。名前で選びます:

```bash
./gradlew :core-desktop:runViewer --args="page.html 1280 800 --window wayland --render gpu"
```

- 使えるもの: マウス（左・右・中）・ホイール（ノッチは `axis_value120`・`axis_discrete`）・キーと文字（配列はコンポジタが渡す XKB の配列。押しっぱなしの繰り返しは `repeat_info` の速さで窓の系が送る）・CSS の `cursor`（`wp_cursor_shape_v1` があればその形、無ければ XCursor のテーマ）・整数の倍率（画面の `wl_output.scale`・`preferred_buffer_scale`）・最大化と元に戻す（頁の `WindowControls` から）
- 枠: コンポジタが枠を描かない（GNOME・Weston・WSLg）枠つきの窓には自前の枠を付ける。題の棒（最小化・最大化と元に戻す・閉じるのボタン。前面でなければ淡い色）はエンジン自身が描き、題の棒と頁の `app-region: drag` を押すと窓を動かす（二度押しで最大化、右で窓のメニュー）。大きさは窓の内側の縁（6 px）から変える。`zxdg_decoration_manager_v1` のあるコンポジタ（KDE ほか）はコンポジタの枠。`--frameless` の窓は枠を付けず、大きさを変えられれば中身の縁から変える
- 描く拍: 出した絵が画面に出たというコンポジタの知らせ（`wl_surface.frame`）が来るまで次のフレームを描かない（隠れた窓は描かない）。自前の枠の題の棒は GL・Vulkan でも窓の面の上の帯に写す
- まだ無いもの（後の段）: 分数の倍率・IME（`text-input-v3`）・OS のクリップボード（今は窓の間だけ）・ポップアップ
- 試験はヘッドレスの Weston に繋いで回す（`scripts/wayland-headless.sh ./gradlew :core-desktop:test --tests 'io.github.bulixengine.desktop.wayland.*'`。Weston が無ければ sudo なしで Ubuntu の `.deb` を `~/.cache/efl-weston` へ展開する）
- まだ無いもの: DWM の透過と背景・HTML と画像のクリップボード・OS の窓のポップアップ・複数窓。計画書 §3.8 M6c ②

### 自前の枠（窓の操作を Java から注入する）

枠なしの窓では、頁が題の棒（`app-region: drag`）とボタンを描きます。HTML と CSS は Web の標準のままにし、ボタンが窓を操作する処理と、窓の状態でボタンの絵を変える処理は Java から窓の操作の口 `WindowControls`（`view.windowControls()`）で足します。

```java
StandaloneViewer.launch(new String[] {"page.html", "640", "420", "true", "--frameless"}, view -> {
    WindowControls window = view.windowControls();
    Document doc = view.window().getDocument();
    Element max = doc.getElementById("maximize");
    doc.getElementById("minimize").addEventListener("click", e -> window.minimize());
    max.addEventListener("click", e -> {
        if (window.state().displayState() == WindowState.DisplayState.MAXIMIZED) window.restore();
        else window.maximize();
    });
    doc.getElementById("close").addEventListener("click", e -> window.close());
    window.setMaximizeButton(max);   // Windows 11 はこのボタンの上でスナップの配置を出す
    window.addStateListener(s -> doc.getDocumentElement().getClassList()
            .toggle("maximized", s.displayState() == WindowState.DisplayState.MAXIMIZED));
});
```

- `close()`・`minimize()`・`maximize()`・`restore()` の名前は Web の `window.close()` と Additional Windowing Controls にそろえています。ボタンの処理（論理のスレッド）から呼んでよく、窓のスレッドが次の回りで行います。閉じるは OS の閉じるボタンと同じ道を通ります。大きさを変えられない窓は最大化しません。
- 状態の受け手は、表示の状態（通常・最小化・最大化）か窓が前面かが変わるたびに論理のスレッドで呼ばれます（OS のボタンや題の棒のダブルクリックで変わったときも）。
- 窓が無いとき（`--png`・MOD の面）は何もしません。GLFW の窓（`:core-lwjgl`）では最大化のボタンを OS へ示せないので、スナップの配置は出ません。
- 見本: `./gradlew :core-desktop:runWindowChrome`（`core/demo/java/.../WindowChromeApp.java` と `core/demo/resources/window/window-chrome.html`）

### デモ（`core/demo`）

`core/demo/java` の `FooApp`（`main` を持ち `StandaloneViewer` で窓を開くクラス）ごとに、`:core-desktop` が実行タスク `runFoo` を自動で作ります（IntelliJ の実行の設定 `.run/demo - *.run.xml` も Gradle の同期で作り直します）。窓は上の単体ビューアと同じ選び方です。

```bash
# 表は多彩な HTML / CSS アニメーション、裏は Java が DOM を操作する見本（時計・カウンタ・進捗バー・ログ・表の書き換え・フォームのイベント・1,593 セルのグリッドの波）
./gradlew :core-desktop:runShowcase
# 窓なしで PNG（先頭に 幅 高さ を付けると縦長に全体を撮れる）
./gradlew :core-desktop:runShowcase --args="1280 7600 --png showcase.png --after 3000"

# 動画の再生の操作（VideoApp）。動画はリポジトリに入れないので core/demo/resources/video/media/sample.mp4 に置いてから開く
# （このディレクトリは .gitignore が除く。頁のディレクトリの下のファイルしか読まない）
./gradlew :core-desktop:runVideo
./gradlew :core-desktop:runVideo -Dvideo.src=video/other.webm   # 別の動画（頁からの相対パス。mp4・webm・ogg・mp3）
```

ほかに `runCatalog`（長いスクロールと多数のカードの測定向けの頁）・`runScene3D`（`<scene-3d>` の見本）・`runNoHtmlSite`（HTML も CSS の文字列も書かず、Java の DOM ビルダーと型付きスタイルで組む頁）・`runEyePause`（`animation-play-state` で動きを止めるボタンの見本）・`runWindowChrome`（上の自前の枠）・`runSvgImage`（SVG の `<image>` の見本）があります。保存ごとの前後の比較（監視モード）は `./gradlew :core:runUiWatch` です。

`VideoApp` は `<video>` を Java の分離器と OS のデコーダで再生し、ボタンとキーで再生 / 一時停止・停止・スキップ（先頭・±5 秒・±10 秒・終わりの 3 秒前）・倍速（0.25〜4 倍）を確かめる頁です。進み具合の帯のクリックでその位置へ移ります。キー: `Space` 再生 / 一時停止、`S` 停止、`←` `→` ±5 秒、`J` `L` ±10 秒、`0` 先頭、`↓` `↑` 倍速を 1 段下げる / 上げる。

### 窓でできること

| 操作 | 動作 |
|:---|:---|
| マウスを乗せる | `:hover` と `transition` |
| 押す／離す | `:active`、離すと `click`（`<details>` の開閉・チェックボックス・`<label>`・`#id` へのアンカー移動） |
| ホイール | カーソルの下のスクロール箱を、減速しながらスクロール |
| クリック／`Tab` | クリックしたフォーカスできる要素（`input` `textarea` `button` `a[href]` `tabindex`）にフォーカス。`Tab` / `Shift+Tab` で文書順に移動し、`:focus` が効く |
| 文字・`Backspace` / `Delete` | フォーカス中のテキスト欄のキャレット位置に入力・削除（`beforeinput` / `input` / `change`）。`Enter` で `change` とフォーム送信 |
| 矢印・`Home` / `End`・`Shift` | キャレット移動・範囲選択。`Ctrl` / `Alt` で単語単位。`Ctrl+A` / `C` / `X` / `V` |
| ダブル／トリプルクリック | テキスト欄で単語／行（1 行欄は全体）を選択 |
| `<select>` | クリック・`Enter` / `Space` / `↑↓` で開き、選ぶと `input` / `change` |
| `Enter` / `Space` | ボタン・リンク（`Enter`）、チェックボックス・ラジオ（`Space`）を押す |
| range をドラッグ | つまみが動き `input` / `change` が飛ぶ |
| 窓を閉じる | 終了 |

`@keyframes` と `transition` は動きます。変化が無いあいだは描き直さないので、止まっている画面は CPU / GPU を使いません。

### まだできないこと

- 長い値でのキャレット追従スクロール。IME は Win32 の窓（IMM32）だけで、GLFW の窓では変換中の表示が出ない
- WOFF2 の `@font-face`（TTF / OTF / WOFF 1.0 は使える）。GLFW の窓（`:core:runViewer`）での動画と音声（`:core-desktop` の窓で再生する）
- `http` 先の外部 CSS の読み込み、`<a href>` による別ページへの遷移（`#id` だけ動く）
- 取得した画像の固有サイズのレイアウト反映（画像には `width` / `height` を書く）
- Minecraft 専用の要素（`<mc-item>` `<mc-entity>` `<mc-scene>` と `item:` `entity:` `player:` の画像）。これらは Mod 側でだけ描かれます

## 2. jar とクラスパスで動かす

```bash
./gradlew :core:jar        # core/build/libs/bulix-core-<version>.jar
```

jar には窓の系も LWJGL のネイティブも含まれません。利用側が窓の系のモジュール（`:core-desktop` か `:core-lwjgl`）と、
`:core-lwjgl` を使うときだけ LWJGL のネイティブを追加してください（`lwjgl` / `lwjgl-glfw` / `lwjgl-opengl` の `3.3.3`、OS に合う `natives-*`）。書体は純 Java で読むので FreeType は要りません。
そのほかの依存は `slf4j-api`・`annotations`・`gson`（glTF の読み込みだけが使う）です。fastutil は使いません（M6f-7L）。

```bash
java -cp "bulix-core.jar:bulix-lwjgl.jar:bulix-gl.jar:lwjgl-*.jar:..." \
     io.github.bulixengine.common.StandaloneViewer page.html 1280 800
```

Windows ではクラスパスの区切りは `;` です。

## 3. 自分のプログラムから使う

### 画像にする（窓も GPU も不要）

```java
SoftwareRenderBackend img = SoftwareRendering.renderHtml(html, 800, 600, System.currentTimeMillis());
img.writePng(Path.of("out.png"));
```

### GPU（OpenGL）で描く

```java
try (GpuRenderBackend gl = GpuBackends.gl(1280, 800, 1f)) {   // 見えないウィンドウ（GL の実装 :core-lwjgl をクラスパスに置く）
    SoftwareRendering.renderHtml(html, 1280, 800, System.currentTimeMillis(), gl);
    gl.writePng(Path.of("out.png"));
}
```

見えるウィンドウは `GpuBackends.renderer(LwjglGl.surface(w, h, 1f, true, "title", 0L, true), w, h, 1f)` で作り（面は `:core-lwjgl` が作り、描画器はエンジンが面の上に作る）、描いたあとに `gl.present()` で映します。

### 動くページにする（ホバー・スクロール・クリック・キー・タイマー）

窓のホスト `StandaloneHost` が、1 画面の核 `EngineView`（文書・状態・タイマー）と入力の部品 `UiInput`（クリック合成・フォーム・編集・一覧・フォーカス）の上でフレームを進めます。入力（GLFW・Swing など）は座標（CSS px）とキーコード（GLFW）を渡すだけで、押下を一覧・編集・フォーカスへ配る・キーの既定動作・ホイールの減速は入力の振り分け `InputRouter`（`view.router()`）が行います（ポインタの位置・`F12` の要素インスペクタもそこから読みます）。

```java
StandaloneHost view = new StandaloneHost(html, 1280, 800);
try (GpuRenderBackend gl = GpuBackends.renderer(LwjglGl.surface(1280, 800, 1f, true, "demo", 0L, true), 1280, 800, 1f)) {
    // 入力: view.mouseMove(x, y) / view.mouseButton(down) / view.scroll(dx, dy)（補間の状態はビューが持つので、描画器の名前は渡さない）
    //       view.keyDown(key, mods) / view.keyUp(key, mods) / view.charTyped(codePoint)
    // タイマー: view.window().setTimeout(...) / requestAnimationFrame(...)（frame のたびに実行。Window は web の型）
    while (!gl.surface().shouldClose()) {
        gl.surface().pollEvents();
        if (view.frame(System.currentTimeMillis(), gl, false)) gl.present();   // 変化が無ければ false
    }
}
```

`view.needsFrame()` が false のあいだは描き直さなくてよいので、スリープして構いません。

上の形では、論理の側（DOM の変更・タイマー・入力の振り分け・再スタイルとレイアウト）も `frame` を呼んだスレッドで動きます。重いページで描画のスレッドを止めたくないときは、論理の側をワーカーで動かします（`StandaloneViewer` の窓はこの形です）。

```java
StandaloneHost view = new StandaloneHost(html, 1280, 800, SystemFonts.system(), LogicLoop.worker("ui-logic"));
view.post(() -> view.root().getNodeById("title").setTextContent("hello"));   // DOM はワーカーの上で触る
while (!gl.shouldClose()) {
    gl.pollEvents();
    if (view.frame(System.currentTimeMillis(), gl, false)) gl.present();   // ワーカーを待たず、確定した最新のフレームを描く
}
view.close();   // ワーカーを止める
```

- 描画のスレッドは確定したフレーム（`view.committedFrame()`）を描くだけで、ワーカーを待ちません。新しいフレームが確定するまでは前のフレームを描き、最初は背景だけです。
- 入力（`mouseMove`・`keyDown` ほか）と `resize`・`load` はワーカーへ渡されます。DOM・`signal`・タイマーを触るコードは `view.post(...)` でワーカーの上で動かしてください（タイマーとイベントのハンドラは初めからワーカーで動きます）。
- 値を返す問い（`isPointerOverUi`・`scroll` の戻り値・`focusedId` など）は、ワーカーが空いていればその答え、仕事中なら確定したフレームから答えます。
- ワーカーで投げられた例外はスレッドの既定の受け手（`Thread.setDefaultUncaughtExceptionHandler`）へ渡ります。
`ImageProvider.web()` を `gl.images(...)` に渡すと `http(s)` の画像を背景で取得します（LAN・ループバックは拒否、20MB まで）。
ローカルのファイルの画像（`file:`・絶対パス・相対パス）は既定では読みません。`ImageProvider.web(dir)`・`ImageProvider.standard(dir)`（公開 API では `View.Builder#localImages(dir)`）で渡したディレクトリの下だけを読み、相対パスはそこからの相対です（`..` やシンボリックリンクで外へ出るものは読みません）。`StandaloneViewer` は開いた HTML のディレクトリを基準にします。
取得が終わったら `view.invalidate()` で描き直してください（`StandaloneViewer` は `fetcher().completedCount()` の変化で行っています）。

## 4. Chromium との見た目の比較

```bash
# Chromium（Edge）
msedge --headless --disable-gpu --hide-scrollbars --window-size=1280,800 --virtual-time-budget=5000 --screenshot=edge.png file:///C:/path/page.html
# Core
./gradlew :core:runViewer --args="page.html 1280 800 --png core.png --after 5000"
```

`--virtual-time-budget` と `--after` を同じ時間にそろえると、フェードインなどのアニメーションが終わったあとの絵を比べられます。
無限に回るアニメーションは位相が違うので、その部分の差は無視してください。

## 5. トラブルシュート

| 症状 | 原因と対処 |
|:---|:---|
| 窓が出ずに `GLFW` の例外 | OpenGL 3.2 core が使えない環境（リモートデスクトップ・VM など）。Windows は `:core-desktop:runViewer`（使えなければ CPU で描く）、ほかは `--png` で CPU 描画を使う |
| 文字が出ない | OS のフォントが見つからない。`font-family` に OS にあるフォントを指定する |
| 画像が出ない | `http(s)` は取得に少し時間がかかる。LAN の URL は拒否される。ローカルのファイルは基準のディレクトリ（開いた HTML のディレクトリ・`localImages`）の下だけ読む。`data:` は復号した後 20MB まで。`width` / `height` を指定する |
| スクロールが重い | 画面内の項目の数に比例する（画面外は組まない・描かない）。項目が非常に密なページで CPU の描画器が遅いときは GPU で描く（`--render gpu`）。今の実測は [BENCHMARK.md](BENCHMARK.md) |
