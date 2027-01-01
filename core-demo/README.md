# デモ（`:core-demo`。開発だけのモジュール）

エンジンの使い方の見本と、計測・検証に使う頁。1 つのデモが 1 つのパッケージ（`demo/<デモ>/`）を持ち、頁は
`resources/<デモ>/` に置く。どのフォルダーにも案内 `package-info.java` がある。`*App.java` で `main` を持つクラスは `:core-desktop` が見つけて `run<名前>` のタスクと
IntelliJ の実行構成（`.run/demo - *.run.xml`）を作る（App を足せば登録は要らない）。

```
./gradlew :core-desktop:runShowcase                       窓で開く
./gradlew :core-desktop:runShowcase --args="1280 800 --png out.png --after 3000"   窓を出さずに PNG へ
```

起動の引数は全デモ共通（`DemoLaunch`）: 先頭に任意で `幅 高さ`、続けて任意で `true|false`（大きさを変えられるか）、
残りは `StandaloneViewer` へ渡る（`--png`・`--after`・`--gpu` など。[standalone-viewer](../docs/standalone-viewer.html)）。

| タスク | パッケージ | 頁 | 何を見せるか |
|---|---|---|---|
| `runShowcase` | `showcase` | `showcase/showcase.html` | VOIDWAVE 調のギミックサイト。仕掛けは全部 Java から DOM の API で付ける（下の表） |
| `runCatalog` | `catalog` | `catalog/catalog.html` | 長いスクロール・多数のカード・文字の多い箱。レイアウトと文字の計測向け |
| `runNoHtmlSite` | `nohtml` | （なし） | HTML も CSS の文字列も使わず、`UI` の DOM ビルダーと型付きスタイルだけで組むサイト |
| `runScene3D` | `scene3d` | `scene3d/scene3d.html` | `<viewport-3d>` に映す PBR・glTF・骨で揺れる草・影・壊せるブロックの地形と、同じ世界を真上から映す 2 枚目の窓（公開 API `extension.scene3d` で組み立てる） |
| `runVoxel` | `voxel` | `voxel/voxel.html` | ブロックの世界で遊ぶ小さなゲーム: 走る・跳ぶ・泳ぐ、押し続けて掘る・拾う・置く、工作、動物、TNT、草原・森・砂漠・雪山・海・洞窟と村、昼夜・雲・松明の光・影、HUD・持ち物（E）・メニュー（Esc）、3D の中の看板のフォーム（H）。塊の地形・光・形は別のスレッドで組む。`--at x,y,z,yaw,pitch` で始める所、`--hour 18.5` で時刻を選ぶ。同じ場面と台本（`VoxelReplay`）を計測器 `:core-desktop:voxelBench` が使う |
| `runDragDrop` | `dnd` | `dnd/` | ビューの中のドラッグ＆ドロップの、いちばん小さい見本（並べ替えの一覧とファイルの置き場） |
| `runEyePause` | `eyepause` | `eyepause/eyepause.html` | イージングと `animation-play-state` で動きを止めるボタン（WCAG 2.2.2） |
| `runVideo` | `video` | `video/video.html` | `<video>` の再生の API。動画は `resources/video/media/`（git の外）に置く |
| `runWindowChrome` | `window` | `window/window-chrome.html` | 枠なしの窓で、頁が自前の題の棒とボタンを描く |
| `runSvgImage` | `svgimage` | `svgimage/svgimage.html` | SVG の `<image>` でどこまで描けるか: 固有の大きさ・`preserveAspectRatio`・EXIF の向きと `image-orientation`・画像としての SVG・変換・切り抜き・マスク・`<use>`。最後の節は Java から属性を書き換えて試す。画像は頁の横の PNG・JPEG（EXIF の向きつき）・SVG |
| `runBlocks` | `blocks` | `blocks/blocks.html` | ブロックを並べて亀を動かす小さな見本で、ドラッグ＆ドロップを手で確かめるためのもの。パレットからの写し・並べ替え・パレットへ戻して消す・外から落としたファイルや文字（`square.txt` ほか）を命令として読む・`#export` をつまんで命令を文字で外へ渡す。ゲームの中では MOD の試験用サイト `enderframelib:blocks_test` として、制御棒で自分の画面・ディスプレイブロック・フローティング画面に出す（`./gradlew :mod:runClient` の開発の起動だけ。JAR には入らない。頁の `data-block-editor` の印で MOD の文書に `BlocksApp.wire` がつながる。手順は MOD の文書の `TEST_SPEC_DRAG_DROP.html`） |
| （なし。`ApiSampleTest` が動かす） | `public_api_examples` | （なし） | 公開 API だけで書いた例: 拡張と、窓のアプリ |
| `:core-demo:runUiWatch` | `uiwatch` | `uiwatch/` | 保存ごとに前後を比べる開発用の監視モード（デモの頁ではなく道具） |

## Showcase の中身

| クラス | 受け持ち |
|---|---|
| `ShowcaseApp` | 入口と頁全体の仕掛け: ポインタを追う光・hero の視差・吸い付くボタン・打ち込まれる見出し・色のテーマ・ナビのスクロールと今の節・画面に入ると現れる要素と数え上げ・FPS・キーキャップと隠しコマンド（`ender` と打つ） |
| `ShowcaseLab` | 傾くカード（ポインタの位置から `perspective` と `rotateX/Y`）と CSS Lab（つまみで見本のスタイルと CSS の文面を書き換える） |
| `ShowcasePixels` | 1 000 個の升: なぞると光る・クリックで波紋・ライフゲーム（盤が見えている間だけ進む） |
| `ShowcaseMemory` | 神経衰弱（めくる・判定・手数と時間・最良・紙吹雪） |
| `ShowcaseLog` | 右下のイベントの記録と、届いたイベントの数 |
| `ShowcaseBench` | 計測の口（`--bench`・`--hoverbench`・`--scroll`・`--render`・`--gpupng`・`--dump`）。窓を開く前に `ShowcaseApp.main` が振り分ける |

`ShowcaseAppTest` が窓なしで、時計を進めながら入力を入れて仕掛けを確かめる。計測の番人（`MemoryAndLatencyGate` ほか）が
読む旧 Showcase の頁は `core/src/test/fixtures/resources/documents/demo-showcase.html` に固定してあり、このデモを
変えても計測の基準は動かない。
