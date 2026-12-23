# Bulix 3D の設計と実装計画（Track P6）

2026-12-23 更新。全体の優先順位と完了条件は [機能拡張プラン](ENGINE_FEATURE_PLAN.md) の §2・§3.4・§4 と合わせて読む。

**決定**　HTML/CSS は 3D を映す領域と UI を配置し、Java が 3D 世界を所有する。公開する専用タグは公式 3D 拡張の `<viewport-3d>` 一つに絞る。Scene と表示先の寿命を分離し、同じ世界を複数の視点から描けるようにする。

**現在地**　P6a〜P6d と、§5 の順 1〜4 は完了（2026-12-23）。公開する 3D のタグは `<viewport-3d>` 1 つで、世界は Java の `Scene3D.createScene()` で作り、同じ世界を何枚の窓でも映せる。旧タグ（`<scene-3d>`・`<mesh-3d>`・`<ui-panel-3d>` ほか）と DOM からの同期は経路ごと削除した。座標変換・箱とレイ・量の問い合わせも足した。残りは順 5（P6e: 描画スレッドの外でのチャンク構築と、MOD の中での実測）。順 4 の版の `:core:costGate`・`:core:memoryAndLatencyGate` と、MOD の検査（順 1〜4 の版）・`ci-linux.ps1 -Full` はまだ回しておらず、push の前に通す。

[設計判断](#design) · [API と移行](#api) · [再現した問題](#issues) · [性能の実測](#measurements) · [実装順と完了条件](#delivery) · [P6a〜P6d の記録](#history)

<a id="design"></a>

## 1. HTML と Java の責務

### 1.1 専用タグを描画領域に絞る理由

窓の要素 [Scene3DElement](../../core/src/main/java/io/github/bulixengine/core/dom/element/Scene3DElement.java) は固有サイズ 300 × 150 CSS px の置換要素である。描画領域の寸法、クリップ、重なり、入力先は DOM 上で決める必要がある。通常の `div` の役割を属性で切り替えると、既存の子のレイアウトや入力先、属性を外したときの扱いまで変わる。

一方、物体の親子、姿勢、形状、材質を DOM と Java の両方から変更できると、どちらが最新の値を持つかが曖昧になる。移行前の同期処理（`Scene3DDomSync`。削除済み）は属性が変わると姿勢も読み直したので、Java で動かした物体の色を DOM で変えるだけでも、以前の位置が再適用され得た。生成元によって親の変更や破棄の可否も異なっていた。

| 移行前の入口（削除済み） | 移行先 | 移行時の扱い |
|---|---|---|
| `<scene-3d>` | `<viewport-3d>` | 固有サイズ、CSS による配置、クリップ、入力境界を維持。公式拡張を入れたビューだけで登録する |
| `<mesh-3d>`・`<group-3d>` | `Scene.createMesh`・`createGroup`・`add`・`loadGltf` | 物体の生成、親子、変形、破棄を Java に統一。HTML の id を探索に使っていた箇所はオブジェクト参照または名前へ移す |
| `<camera-3d>`・`<light-3d>` | カメラとライトのファクトリ | カメラの選択は表示先ごと、照明は世界ごと。角度の単位を移行時に確認する |
| `<ui-panel-3d>` | `Scene.createPanel()` と `Panel3D.getElement()` | 利用者は中身を通常の DOM で組む。独立レイアウトに必要な要素と役割は内部で管理する |
| `data-orbit`・`data-fov`・`data-msaa`・背景・霧・Bloom などの設定属性 | Java の型付き設定 | カメラ、世界、表示先の該当する設定へ移す。3D 専用の属性構文は増やさない |

HTML だけでモデルを置ける利便性は失われる。頻出するプレビューは公開 Java API を組み合わせたサンプルで補う。宣言的な記述が再び必要になれば、同じ公開 API を使う別拡張で扱う。

### 1.2 所有権と寿命

| 対象 | 所有する状態 | 終了時の動作 |
|---|---|---|
| ビューの `Scene3D` サービス | 同じビュー内の Scene と表示先の対応 | ビュー終了時に残る購読と資源を回収。別ビューのオブジェクトは受け付けない |
| `Scene` | 物体、共有する形状・材質、ライト、骨、アニメーション、背景と霧 | 明示的な破棄で描画先から外し、ループを停止。使用中の写しが読み終えた資源から解放する |
| `Viewport3D` | HTML 要素、Scene とカメラへの参照、寸法、操作、MSAA・Bloom・露出、描画先 | 取り外すとこの窓の入力と描画先を解放。別の窓の描画と Scene は存続する |
| `Panel3D` | 3D 内の板と HTML 部分木の対応 | 破棄時に入力・フォーカスと内部要素を片付ける。表示先の一つを閉じても他の窓で操作できる |

- **論理更新**　既存のビューの時計と `ChangeLedger` を使い、世界の変更を文書の変更と分ける。共有 Scene のアニメーションは、表示する窓の数にかかわらずビューの 1 フレームにつき 1 回進める。ヘッドレスでも同じ時刻を注入できるようにする。
- **描画**　世界ごとの不変な写しを共有し、選択したカメラ、縦横比、視錐台、半透明の順、投影、描画先を窓ごとに決める。描画先は窓の番号、GPU の形は世界の番号で引く（`ViewportSnapshot`・`Scene3DSnapshot`）。片方のリサイズで他方の描画先を作り直さない。
- **入力**　先に `SceneHitTest` で CSS の重なりと窓を確定する。物体へのイベントは物体 → 親 → Scene → 入力元の窓の要素 → DOM と伝え、受け手は `Object3DEvent#getViewport` で窓を知る。板はその窓のレイ → UV → CSS 座標で DOM 内を判定する。IME の候補位置、ドラッグ、ポインタ捕捉には入力元の窓を使う。
- **確定した契約**（API の Javadoc と試験で固定）　窓が 1 枚も無くても Scene は生き、時計は進む。Scene は `dispose()`・文書の交換・ビューの終了で終わる。文書につながっていない窓への設定は残り、同じ要素を戻せば同じ窓が続く。別の Scene に替えるとカメラは窓のカメラへ戻る。板の CSS の基準寸法はビューの大きさで、映す窓の大きさに依らない。板の要素は文書の根の要素の子になり、外すと次のフレームで板も捨てる。板の中に置いた窓は、入れ子の板を映さない。

<a id="api"></a>

## 2. Java API と移行例

### 2.1 メイン画面とミニマップで同じ世界を映す

```html
<div class="game">
    <viewport-3d id="main"></viewport-3d>
    <viewport-3d id="map"></viewport-3d>
    <button class="settings">設定</button>
</div>
```

```java
// 公式 3D 拡張を有効にしたビューの論理スレッドで組む。
Scene3D engine = view.extensions().require(Scene3D.class);
Scene scene = engine.createScene();
Mesh player = scene.createMesh(scene.createBoxGeometry(1, 1, 1),
                               scene.createMaterial().setColor(0x2299ff));
scene.add(player);
scene.add(scene.createAmbientLight(0xffffff, 1));

PerspectiveCamera eye = scene.createPerspectiveCamera(70, 0.1, 1000);
eye.setPosition(0, 2, 5);
eye.lookAt(0, 0, 0);
OrthographicCamera overhead = scene.createOrthographicCamera(40, 0.1, 1000);
overhead.setPosition(0, 40, 1);
overhead.lookAt(0, 0, 0);

Viewport3D main = engine.viewport("main").orElseThrow();
main.setScene(scene);
main.setCamera(eye);
Viewport3D map = engine.viewport("map").orElseThrow();
map.setScene(scene);
map.setCamera(overhead);
```

Java で組む場合は `engine.createViewport()` で作り、`container.appendChild(viewport.getElement())` で配置する。`engine.mount(container)` はこの二つをまとめる。既存の子や `div` の意味を変えない。HUD は通常の HTML と CSS で窓に重ね、深度を持つ UI だけを板にする。

| 移行前 | 現行 |
|---|---|
| `scene3d.scene(id)` が世界の取得と表示先の特定を兼ねた | `createScene()` と `viewport(id)` を分ける。同一要素の検索は同じ窓を返す |
| `Scene.getElement()`・`setCamera()`・`setOrbitControls()` | `Viewport3D` に移す。カメラが属する世界と表示する世界の一致を確認する |
| `Scene.pick(x, y)`・`Raycaster.setFromCamera(x, y)` | 文書の CSS px からの選択は `viewport.pick`、正規化座標からのレイ作成は窓を明示する。ワールド空間のレイには窓を要求しない |
| 要素を外すと Scene も終了 | 窓の切断と `Scene.dispose()` を分ける。終了後の操作や再接続をテストする |

### 2.2 利用者が組み合わせられる基礎操作

[公開 API](../../core/src/main/java/io/github/bulixengine/extension/scene3d) は、モデル表示や小規模なゲームに必要な親子操作、TRS、任意の三角形、PBR、glTF、骨、イベント、HTML 入力を備える。Three.js 風の高水準 API を維持し、下表の操作を同じ世界に対して使えるようにした。採否は用途と実測で決める。

| 用途 | 入れたもの（2026-12-23） | 見送ったものと、入れる条件 |
|---|---|---|
| 頭上の HTML ラベル、配置ツール | `Object3D#localToWorld`・`worldToLocal`・`getWorldDirection`、`Viewport3D#project`・`unproject`（正規化した座標）・`worldToDocument`・`documentToWorld`（文書の CSS px）。変形・スクロール・余白のある窓で往復と当たりを照合（`SceneSpaceTest`） | ワールドの回転・拡大の分解。使う例が出たら `Matrix4` に足す |
| 空間選択、簡易衝突 | `Box3`、`Ray`（平面・箱との交わり）、`Object3D#getBoundingBox`、`Raycaster#getRay` | `Vector2`・`Sphere`・`Plane`・`Frustum`・`Matrix3`・`Vector4`。今の用途は上の型で足りる |
| 毎フレームの当たり判定 | `Raycaster#intersectFirst`・`intersectsAny`・`setNear`。部分木の絞り込みは三角形を調べる前に行い、境界箱の木はイベントの当たりと 1 つを共用 | レイヤー指定（部分木で絞れる）、結果の入れ物の使い回し（当たった 1 件だけの確保になった） |
| 同じ形の大量配置 | 通常の Mesh の詰め込みを速くした（§4.4） | `InstancedMesh`。1 万個でも上限の利得は約 0.5 ms で、目標の場面の数百〜千個では 0.05 ms 前後。数万個を並べる事例が出たら |
| 地形と動的画像 | `BufferGeometry#update(n, m)` のまま | 頂点の範囲更新、`DynamicTexture`。2,304 頂点のチャンク全体の書き直しが 0.024 ms（§4.4）なので、P6e の実測で足りなければ |
| 性能診断 | `Scene#getStats`（物・三角形・形の置き場・木の作り直しと直し）と `Viewport3D#getStats`（写る物・省いた物・描画命令・三角形）。聞いたときだけ数え、世界と窓で重複しない | GPU への転送量。描画の側の値なので、P6e の計測器で見る |

`Scene3DArena`、`NodeChunk`、`MeshBuffers`、BVH の内部ノード、GPU バッファの配置は非公開に保つ。独自シェーダや描画先の直接制御は、利用事例が出てから別途検討する。

<a id="issues"></a>

## 3. 設計点検と修正項目

維持するのは、世代付きの取っ手と単一のシーングラフ、64 スロット単位の写し、ページ単位の頂点管理、変更した形だけの転送、GL と Vulkan の共通の描画計画とシェーダ定義。P6d でも骨の番号と重みを別ページに置き、通常の頂点は 40 B のまま保てた。スレッド境界と資源の寿命には次の問題が残る。

### 3.1 再現した問題と回帰テスト

| 優先 | 再現条件・観測 | 修正方針と確認方法 | 状態 |
|---|---|---|---|
| 最優先 | [GlDevice](../../core-gl/src/main/java/io/github/bulixengine/gl/GlDevice.java#L155) は同じフレームを再利用し、[Scene3DRenderer](../../core/src/main/java/io/github/bulixengine/core/paint/gpu/Scene3DRenderer.java#L172) は参照が変わったときだけ書き込み位置を戻す。連続描画でメモリ不足（§4.2） | 実際のフレーム開始を明示する。開始時に 1 回だけ位置を戻し、保留した資源を回収する。同じフレーム内の複数の窓は別範囲を使う。固定負荷で容量が安定することを通常 GL と Vulkan で確認 | **修正済み**。描画器がフレームの頭を `Scene3DRenderer#beginFrame` で 1 回だけ知らせる。200 フレーム描いて容量が増えないことを GL・Vulkan で固定（`drawingTheSameScenesDoesNotGrowTheBuffers`・`Scene3DRendererFramesTest`） |
| 最優先 | [MeshBuffers.pin](../../core/src/main/java/io/github/bulixengine/core/scene3d/MeshBuffers.java#L70) が期限切れの表を最新に置き換える。骨付きの形を骨なしに替えて写しを 2 回更新し、最初の写しを読むと [レイ判定](../../core/src/main/java/io/github/bulixengine/core/scene3d/Raycaster3D.java#L273) と [CPU 描画](../../core/src/main/java/io/github/bulixengine/core/paint/software/SoftwareScene3DRasterizer.java#L157) で `NullPointerException` | 公開から読了まで、形・姿勢・境界箱の対応を保証する。読み飛ばすならフレーム全体を落とす。論理側の先行、遅い読み手、番号の再利用を組み合わせ、旧フレームの画素と命中結果を検証。GPU での同例外は未確認 | **修正済み**。`MeshBuffers#pin` は期限切れなら偽を返し、最新の表に置き換えない。確定したフレームと描いたフレームが写しを確保し、読めないフレームは描かずに前の絵を保つ（`SnapshotLifetimeTest`・`Scene3DFrameBoundaryTest`） |
| 高 | [ワールド別描画先](../../core/src/main/java/io/github/bulixengine/core/paint/gpu/Scene3DRenderer.java#L188) が残る。記録用 GPU で異なる ID の 64 × 64 の世界を 1、10、100 個描いて閉じると、生存テクスチャは 3、30、300 枚。別の世界で 350 フレーム後も 303 枚、レンダラ終了で 0 枚 | 窓ごとの描画先と世界ごとの形を区別し、最後に使った GPU 命令の完了後に解放する。保有量を資源集計に含める。作成・削除の反復後に基準値に戻ることを確認。枚数は実機 VRAM の測定値ではない | **修正済み**。フレームの写しの組に無い世界の描画先と形を、そのフレームの頭で手放す。形・描画先・ブルーム・影を資源の集計に含めた（`theResourcesOfRemovedScenesAreGivenBack`） |
| 高 | [SceneImpl.tick](../../core/src/main/java/io/github/bulixengine/common/scene3d/SceneImpl.java#L429) が削除済み要素の文書を参照。`SceneApiTest.theSceneEndsWhenItsElementLeavesTheDocument` は成功してもログに `NullPointerException` が残った | 時計の購読を Scene の寿命に結ぶ。窓の削除、最後の窓の切断、Scene の破棄、文書交換の各時点で、呼び出し回数と未処理のエラーを検査 | **修正済み**。場面が作られたときの窓の時計を持ち、外れた要素から文書を引かない。`SceneApiTest` が未処理のエラー 0 件を確かめる |
| 高 | 属性のハッシュは名前と値を別々に加算した。`position="1 1 1"` と `scale="2 2 2"` の値を一度に交換しても、写しは X 位置 1、倍率 2 のまま | 旧タグと同期処理を一緒に廃止 | **経路ごと削除**（順 3）。`RemovedTypesGuardTest#declarativeSceneTagsStayGone` が再登場を見張る |
| 高 | 宣言用の形状・材質表で球 1 個の半径と粗さを変更。0 → 100 → 500 回で形状予約容量は 192 KiB → 3.50 MiB → 13.25 MiB、材質数は 2 → 102 → 501 | 宣言用キャッシュと文書所有の例外を撤去。寿命は `dispose()` だけで決める | **経路ごと削除**（順 3）。形・材質の「文書が持つ」区別も消した |

`d13776bcb` は遅い読み手の後で空の形状ページを再評価する修正。期限切れの表と古い姿勢の混在、GPU 描画先の寿命は上の試験で個別に固定した。

### 3.2 拡張時の保守性と性能

- **頂点形式**　`GeometryPool`、`GeometryImpl`、`VertexLayout.SCENE3D`、シェーダに属性の位置と型が分散している。定義を共通化し、CPU の読み書きと GPU の入力のオフセット・型・ストライドを試験で照合する。
- **ノードの機能**　`NodePart` は 1 ノードにつき 1 種類。スキンと別の機能を同居させる必要が出たら、組み合わせる状態だけを独立させる。現在のハンドルとシーングラフは維持する。
- **差分更新の費用**　`queueRewritten` と形状・材質の破棄は使用済みの最大スロットまで、`foldNodes` は塊全体を調べる。板の遮蔽判定 `Raycaster3D.blocked` は描画可能なノードを走査する。疎な世界と 1 チャンク更新を測り、逆引きや変更した塊の列挙を評価する。
- **描画**　[InstancedBatcher](../../core/src/main/java/io/github/bulixengine/core/scene3d/InstancedBatcher.java#L46) は描画計画ごとにカリングとソートを行い、可視ノードごとに 128 B のレコードを組み立てる。工程ごとの時間は §4.4。
- **レイ判定**　境界箱の木 [BoxTree3D](../../core/src/main/java/io/github/bulixengine/core/scene3d/BoxTree3D.java) は、描ける物の顔ぶれが同じなら形を保ち、実体の替わった塊だけを読んで、動いた箱と祖先の箱を直す。作り直すのは、物の増減・表示の切り替えと、箱の表面積の和が作ったときの 2 倍を超えたとき。1 万個で 1 個増減するフレームの最初のレイは 3.2 ms かかる（§4.4）ので、毎フレーム増減する場面が出たら部分的な挿入を検討する。

<a id="measurements"></a>

## 4. 性能の実測（2026-12-23）

### 4.1 Chrome + Three.js と Bulix

**1 万個のうち 1 個を動かす描画**で、Bulix Vulkan の中央値は **1.870 ms**。通常の Mesh は 14.185 ms、InstancedMesh は 0.220 ms。1 万個の 3 条件で、通常の Mesh の所要時間は Bulix の 5.13〜7.59 倍、Bulix の所要時間は InstancedMesh の 5.50〜8.51 倍だった。倍率は表示用に丸める前の中央値から計算した。

各セルは **中央値 / p95（ms）**。描画は 1 フレーム、レイは 1 本あたり。いずれも小さい方が速い。GL 参考列の回避処理は §4.2 に記す。

| 個数 | 処理 | Bulix Vulkan | Three.js Mesh | Three.js InstancedMesh | Bulix GL 参考 |
|---:|---|---:|---:|---:|---:|
| 1,024 | 静止・再描画 | 0.490 / 0.624 | 1.346 / 1.705 | 0.079 / 0.184 | 0.854 / 1.512 |
| 1,024 | 1 個移動・描画 | 0.505 / 0.650 | 1.364 / 1.550 | 0.116 / 0.323 | 0.602 / 0.918 |
| 1,024 | 全個移動・描画 | 0.420 / 0.704 | 1.414 / 1.670 | 0.145 / 0.328 | 0.635 / 0.919 |
| 10,000 | 静止・再描画 | 1.794 / 2.413 | 13.266 / 18.798 | 0.229 / 0.365 | 1.993 / 2.325 |
| 10,000 | 1 個移動・描画 | 1.870 / 2.092 | 14.185 / 18.810 | 0.220 / 0.765 | 2.161 / 2.555 |
| 10,000 | 全個移動・描画 | 3.008 / 3.539 | 15.428 / 18.084 | 0.547 / 0.692 | 3.714 / 4.448 |
| 10,000 | 静止・レイ 1 本 | 0.0097 / 0.0139 | 1.389 / 1.687 | 1.339 / 1.444 | 0.0098 / 0.0131 |
| 10,000 | 1 個移動・レイ 1 本 | 3.494 / 4.048 | 1.558 / 1.981 | 1.105 / 1.250 | 3.726 / 3.971 |

- **環境**　Windows、Core i9-12900K、GeForce RTX 3070 Ti、ドライバー 610.88。Bulix 2.0.0 の計測用 JAR は `d13776bcb` 時点のビルドとハッシュ一致。OpenJDK 25、ヒープ 512 MiB〜2 GiB。Chrome 159.0.8154.113（ヘッドレス）、Three.js r184、WebGL 2、ANGLE D3D11。各経路で同じ GPU を確認。
- **場面**　1280 × 720、正投影。32 × 32 または 100 × 100 の格子に一辺 0.8 の立方体を間隔 1 で配置し、全て可視。形状と材質を共有し、平行光 1 灯と環境光、金属度 0、粗さ 0.6。影・MSAA・Bloom は無効。移動は X を基準位置から ±0.08 ずつ交互にずらす。
- **範囲**　Bulix は内部の `Scene3DWorld` への変更、写し、描画計画、GPU 描画、仕上げを含む。Three.js はオブジェクトまたは行列の変更から `WebGLRenderer.render` まで。InstancedMesh は全体をまとめてカリングし、1 個移動では該当範囲だけを更新。Bulix は各ノードをカリングする。シェーダと内部パスは異なる。
- **集計**　各条件で 144 回ウォームアップ後、12 回 × 20 組を別プロセスで 3 試行。順序は Vulkan → Chrome → GL 参考、Chrome → GL 参考 → Vulkan、GL 参考 → Vulkan → Chrome。描画は各組の末尾で 1 画素を同期読み出しして GPU の完了を待つ。計 60 組の平均時間の分布から中央値と p95 を取った。個別フレームの p95 は未測定。1 万個中 1 個移動の試行別中央値は Vulkan 1.832〜1.900 ms、Mesh 11.325〜17.883 ms、InstancedMesh 0.155〜0.324 ms。
- **描画量の照合**　12,288 / 120,000 三角形。立方体の描画命令は Bulix と InstancedMesh が各 1 回、Mesh は 1,024 / 10,000 回。仕上げは命令数から除外した。青成分が 30 を超えた画素は 1,024 個で全条件 331,776、1 万個で順に 313,600 / 313,605 / 324,800。経路間で一致した。画素ごとの色の一致は検査していない。
- **レイ**　描画と独立に異なる物体へレイを飛ばし、最も近い物体と距離を照合した。移動条件には更新と行列反映または写しを含む。Three.js は追加 BVH のない標準 Raycaster。Bulix は Java の `Raycaster3D.cast` で、両列とも同じ CPU 処理を別試行で測った。公開 API の全命中リスト作成費用は含まない。
- **解釈**　静止時も毎回描いた。画面提示、垂直同期、HTML 合成、地形生成、Minecraft 本体の処理は含まない。単一形状を多数置く条件の比較であり、実ゲームの FPS、個別工程の寄与率、P6e の合否はこの表から決められない。

### 4.2 OpenGL の連続描画

通常 GL は初回（JDK 21）に direct buffer の上限 2 GiB に達し、約 1 GiB の追加確保で停止した。JDK 25 で通常 GL を短く追試すると、静止した 1,024 個を描くだけで使用位置が毎フレーム 1,024 ずつ増えた。

| フレーム | 12 | 24 | 36 | 48 | 60 | 72 | 84 | 96 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 使用位置 | 12,288 | 24,576 | 36,864 | 49,152 | 61,440 | 73,728 | 86,016 | 98,304 |
| 容量（スロット） | 16,384 | 32,768 | 65,536 | 65,536 | 65,536 | 131,072 | 131,072 | 131,072 |

§4.1 の **GL 参考** は計測側だけで毎フレーム別の `FrameView` を渡した結果。LWJGL 3.3.3 は JDK 25 の JNI バージョンについて警告を出した。使用位置の累積は順 1 で直し、200 フレームの連続描画で増えないことを試験で固定した（§3.1）。上の表は修正前の値で、修正後の通常 GL の時間は §4.4。

### 4.3 既存テストと補足測定

P6d の調査時（`c7ffc5918`）の対象テストは core 242 件、時間計測 1 件、GL 21 件、Vulkan 11 件の計 275 件が成功し、スキップは 0 件。§3 の追加再現例とコールバックの例外は、この成功件数では検出できなかった。

| 対象 | 実測 | 測った範囲 |
|---|---:|---|
| 静止した世界 | 0 B | `Scene3DWorld.snapshot()` 単体 |
| 1 個移動、64 / 6,400 ノード | 6,624 / 7,016 B | 1 フレームの写し |
| 300 / 24,000 頂点 | 832 / 912 B | 形状の書き換え 1 回。P6b 時点の記録は 792 / 872 B |
| 静止した板 1 枚、60 × 40 / 380 × 280 | 640 / 640 B | 再描画フレーム。画素を更新しない場合 |
| アニメーション更新 / 骨が動く写し | 0 / 1,296 B | `MotionTest` / `SkinTest` |
| GL 定常描画、通常 / 骨と影あり | 152 / 120 B | Java スレッドの確保量。direct buffer や VRAM の上限は保証しない |

既存の `Raycaster3DTest` は静止 1 万個で **0.0019 ms/本**。別の無作為配置の追試では、ウォームアップ後に 240 回測った。下表は写し作成後のレイ 1 本の **中央値 / p95（ms）**。§4.1 の格子配置、更新込みの時間とは条件が違う。

| 物体数 | 静止 | 1 個移動後の最初のレイ |
|---:|---:|---:|
| 1,000 | 0.0020 / 0.0084 | 0.1930 / 0.2763 |
| 10,000 | 0.0006 / 0.0007 | 2.9867 / 3.7480 |

計測時のローカル出力は `build/three-compare/` の `summary.csv`、試行別 JSON、`gl-trace.txt`、`measurements.zip`。生成物は Git 管理外なので、比較の条件と主要値は本節に残す。

### 4.4 順 4 の後（2026-12-23）

§4.1 と同じ計測器と場面を使い、旧版（§4.1 の JAR。`d13776bcb`）と今の版を同じ時間帯に交互に 3 回ずつ走らせた。12 回平均の 20 組の中央値を、3 回の中央値で示す（ms）。**§4.1 とは時間帯が違い絶対値は比べられない**（旧版の同じ JAR が今回は 0.79 ms、§4.1 では 1.79 ms）。Three.js は測り直していない。

| 1 万個 | Vulkan 旧版 | Vulkan 今の版 | 通常の GL 今の版（回避策なし） |
|---|---:|---:|---:|
| 静止・再描画 | 0.790 | **0.576** | 0.667 |
| 1 個移動・描画 | 0.810 | **0.592** | 0.722 |
| 全個移動・描画 | 1.878 | **1.376** | 1.499 |
| 1 個移動・レイ 1 本（更新込み） | 2.642 | **0.0056** | 0.0058 |

CPU の工程ごとの中央値（JDK 21、1 万個、ms。括弧は順 4 の前）:

| 条件 | 写し | 計画（カリングと並べ替え） | 詰め込み | 次のレイ 1 本 | 木の作り直し |
|---|---:|---:|---:|---:|---|
| 静止 | 0.000 | 0.21（0.20） | 0.31（0.47） | 0.003 | 0 回 |
| 1 個移動 | 0.003 | 0.21（0.21） | 0.31（0.50） | 0.004（2.64） | 0 回 |
| 全個移動 | 0.63 | 0.22（0.21） | 0.35（0.51） | 0.22（2.64） | 0 回 |
| 1 個ずつ増減 | 0.009 | — | — | 3.25 | 毎フレーム |

形の違う 400 チャンクの 1 つを毎フレーム書き直す費用（取り込み / 写し / 次のレイ）と確保は、256 頂点で 0.012 / 0.004 / 0.005 ms・7.0 KB、2,304 頂点で 0.024 / 0.003 / 0.007 ms・7.2 KB、23,716 頂点で 0.245 / 0.033 / 0.075 ms・10.2 KB。木はどれも作り直さない。GPU へ送るのは書き直した形だけで、頂点 1 つ 40 B と添字 1 つ 4 B。

<a id="delivery"></a>

## 5. 実装順と完了条件

以下は P6e に向けた作業順。計測器と再現テストの準備は各変更の前に行う。§2 の追加候補は、実戦の場面で必要になるものから導入する。

| 順 | 作業 | 確認する結果 |
|---|---|---|
| 1（**完了** 2026-12-23） | フレーム開始、写しの寿命、資源回収、時計の購読を修正 | §3.1 の再現テストが通り、通常 GL の連続描画で使用位置が累積しない。GPU が読み終える前に資源を再利用しない |
| 2（**完了** 2026-12-23） | Scene と Viewport3D の分離、複数の表示先、入力経路を実装 | 1 世界・2 視点で時計が 1 フレームに 1 回・切断と再接続・片方の大きさの変更（`ViewportApiTest`・`Scene3DRendererFramesTest#viewportsOfOneWorldShareItsGeometryAndKeepTheirOwnTargets`）、重なる HUD・板の文字入力・IME・スクロール（`SceneViewportPanelTest`） |
| 3（**完了** 2026-12-23） | サンプル、公開 API の署名と利用例、テスト、MOD の呼び出し元を移行。旧タグの登録、属性同期、文書所有の分岐、専用キャッシュを撤去 | 公開する 3D タグは 1 種類で、拡張を入れないビューは世界を作らない（`SceneApiTest`・`RemovedTypesGuardTest`）。署名の表と[変更案内](../migration.html)に破壊的変更を載せ、入力・描画の既存の試験は新 API へ移した |
| 4（**完了** 2026-12-23） | 座標変換、レイ、性能診断と BVH 更新。明示的インスタンシングと部分更新は比較して見送り（§2.2） | 使い続けた木の答えが、物を 1 つずつ解いた答えと一致（`Raycaster3DTest#aTreeKeptAcrossChangesMatchesTestingEveryBox`。移動・増減・表示・拡大の混合）。静止・1 個・全個・増減・違う形のチャンクの時間、確保、作り直しは §4.4 |
| 5 | P6e のスレッド境界と実戦計測 | M4 と M3f の境界を使い、チャンクのメッシュ構築とレイアウトを描画スレッドの外で行う。MOD の GameTest と手元の計測器で同じ入力を再生する |

### P6 の完了条件

- 実際の Minecraft（MOD）内で、チャンクを書き換えるボクセル世界、アトラス、光、霧、半透明、HUD、インベントリ、メニュー、空間内の HTML パネルを同時に動かす。
- P6 の有無を同一条件で交互に測る。外側の 60 Hz（約 16.6 ms）・144 Hz（約 6.94 ms）の予算内でフレームレートを維持する。**3D と UI が描画スレッドで使える時間の上限は P6e 初回の実測で決める**。Chrome との比は記録用とする。
- 定常フレームの 3D の確保は 0 B を目標とする。論理側と描画側、ヒープと direct buffer・GPU の保有量を分け、動く写しの再利用の要否を実測で判断する。
- 行列、クォータニオン、視錐台、半透明の順、BVH と総当たり、差分更新と全再構築の一致を固定する。GL・Vulkan で板のフォームを文字入力・IME まで操作できることを確かめる。

### 維持する制約

MOD 向けの Java 21 互換と配布物の依存 0 を維持する。GL と Vulkan は同じ段で実装し、固定のウーバーシェーダを共用する。CPU は既存の基本 PBR などの許容差つき一致を保つ。CI で使えない GPU の確認は手元の参照画像と不変条件の試験で補う。

Three.js 公式例との画素比較による合否判定、ノードの中間表現から複数言語のシェーダを生成する仕組み、全機能の CPU 同時実装、Draco・KTX2 の純 Java 復号、Physical の拡張、広範な後処理は P6 の範囲外とする。

<a id="history"></a>

## 6. P6a〜P6d の実装記録

段の表は当時の記録。「現行の仕組み」は §5 の順 3 までの形に書き直してある。

| 段 | 完了した内容 | 前提 |
|---|---|---|
| P6a | Three.js 風の Java API と時計・変更台帳・イベントの統合。`Scene3DController`・`Hit3DResult`・`demo.three` を撤去 | M3b・M4 |
| P6b | チャンクの形の差し替え、アトラス、頂点色、線形照明、霧、切り抜き、半透明の順、GL・Vulkan の描画と参照画像更新 | P6a |
| P6c | HTML の板と深度、入力・IME、ポインタ捕捉。旧 `InputFocus#capturePointer` を撤去 | P6a |
| P6d | 階層アニメーション、glTF の骨とスキニング、主ライト 1 灯の影 | P6b |

### 現行の仕組み

- 公開の API は `extension.scene3d`（入口は拡張のサービス `Scene3D`）。`createScene()` の `Scene` が世界、`viewport(id)`・`createViewport()`・`mount(container)` の `Viewport3D` がそれを映す窓。`Scene` が物・形・材質を作り、`Object3D` ほかの物・`BufferGeometry`・`Material`・`Raycaster` はどれも取っ手。値の型 `Vector3`・`Quaternion`・`Matrix4`・`Color`・`BufferAttribute` は純 Java（依存 0 のため JOML は使わない。本流の §1.17）。実装は `common.scene3d`。
- 世界 `Scene3DWorld`（物・形・材質・ライト・霧）と窓 `ViewportState`（カメラ・標本の数・仕上げ・操作）は別の持ち物で、ビューの `Scene3DWorlds` が対応を持つ。窓は要素の節（`HtmlNode#attachment`）に付き、`Scene3DWorlds` は弱く持つので、外した要素が要らなくなれば窓も消える。Java の API と glTF が同じ `Scene3DArena` に書く。
- 変更は写しの後の最初の 1 回だけが、映している窓ごとに `ChangeLedger#appendViewport` へ届き、文書は組み直さずに描き直す。変更回数を世代として数えず、`cross-frame-state.txt` の `GENERATION` に 3D の行を置かない。GPU への再転送は `MeshBuffers` の同一性で判定する。`Scene3DSnapshot`（世界）は 64 スロットの塊（`NodeChunk`）・ライトのうち変わった部分だけを作り直し、窓の写し `ViewportSnapshot` がカメラを添えて同じ世界の写しを共有する。
- **形の置き場**　`GeometryPool` が頂点（40 B）と添字を direct buffer のページに置く。書き換えた形は空いた区間へ書き、古い区間は、それを含む表 `MeshBuffers` を描画の側が読み終えてから使い回す。GPU へは変わった形だけを送る（`Scene3DGeometry`）。利用者は配列を書き直して `BufferGeometry#update()` を呼ぶ。形と材質は `dispose()` で捨てられる。
- **色**　照明・合成・霧は線形の値で行い、最後の 1 パスで露出・トーンマップ・sRGB への変換をする（`Scene3DPost`・`SceneLook`）。頂点の色と光（日光・ブロックの光）・アルファテスト・線形の霧・`TextureAtlas`・最近傍の標本化がある。
- **土台**　インスタンスのバッチ・GGX の PBR・BVH のレイキャスト・Bloom・ソフトウェアのラスタライザ（`SoftwareScene3DRasterizer`）と RHI のレンダラ（`Scene3DRenderer`）。一致は許容差つき（`Scene3DSoftwareParityTest` でソフトウェアと GL は差の平均 `< 0.5`・差が 2 を超える画素 `< 0.5%`・最大差 `≤ 24`、GL と Vulkan は最大差 `≤ 4`）。
- **HTML の板**　`Scene#createPanel` の `Panel3D` の中身は、場面の中で独立に組んだ `SCENE_PANEL` の層になり、世界には板のノード（`PanelPart`・`PanelNodes`）が立つ。絵は板ごとの入れ子の描画器（`PanelSurface`。変わった範囲だけを描く）が CPU の画素へ描き、GL・Vulkan はその範囲だけをテクスチャへ送る。中の画像・canvas・補間も描き、補間は主のフレームの時刻で進む。何枚の窓で見えても組むのと描くのは 1 度だけ。
- **板の入力**　画面の点 ↔ 板の点は射影の 1 つの対応（`PanelProjection`）。`SceneHitTest` は場面の層で手前の板から当て（`PanelHits`。手前に物があれば当たらない）、板の中の座標で下りる。文字の編集・IME の候補の位置・一覧・スクロールバー・フォーカスの移動・CSSOM View の矩形は `PanelSpace` で写してから同じコードを通る。複数の窓で見えるときは、イベントの間はその窓、普段は最後に押した窓、無ければ最初の窓で写す（`Scene3DSnapshots#viewportOf`）。背景の無い所は HTML と同じく板の要素に当たり、`pointer-events: none` の所だけ奥へ通す。
- **ゲームの入力**　W3C Pointer Lock の形（`Element#requestPointerLock`・`Document#exitPointerLock`・`MouseEvent#getMovementX`）。捕捉の間、移動・ボタン・ホイールは捕捉した要素へ直に届き、キーは普段の行き先のまま、`Esc`・窓が前面でなくなる・要素の削除で放す。窓は `PlatformWindow#pointerLock`（Win32・GLFW・Wayland）、埋め込みのホストは `ViewInput#pointerLock` を読んでカーソルを隠す。
- **動き**　`AnimationClip`（glTF の動きか `Scene#createAnimationClip`）を `AnimationMixer` が木の物へ書く（位置・回転・拡大。段・直線・3 次）。同じ性質の動きは重みで混ぜ、足りない分は動かす前の姿勢。時刻は利用者が `update` へ渡し（`Scene#setAnimationLoop` の拍）、値が変わらなければ描き直しを頼まない。
- **骨**　`SkinnedMesh` は骨組み（ふつうの物の列）だけで動く。骨の番号と重みは頂点の形式を変えずに別の種類のページ（1 頂点 16 B）に置き、姿勢は `solve` の後に骨の動いた骨組みだけ作り直す（写しは不変の配列を持つ）。GPU は頂点シェーダ、CPU の描画と当たり判定は同じ式（`SkinRange#move`）で動かす。箱は骨ごとの箱の合併なので、頂点を読まない。
- **影**　主ライト（最初の平行な光）が `setCastShadow` したときだけ、2,048 四方の面 1 枚へ光から見た深さを描く（`Scene3DShadow`・`ShadowCamera`。窓ごとに描き直して使い回す）。写す範囲は、影を落とす物の全体と、カメラから `setShadowDistance` までの見える範囲の小さい方。升目に合わせるので、視点が動いても縁は揺れない。

### 既知の制限

- **P6d**　影は GPU で描くときだけ・1 灯・1 枚（遠くまで写すほど縁が粗い）・透ける物は影を落とさない・動きの終わりを知らせるイベントが無い・glTF のモーフが無い・動かせるのは位置・回転・拡大だけ・骨で動くモデルは同じ `.glb` を読むたびに形も持つ（骨組みごとの複製の口が無い）。
- **P6c**　場面のトーンマップが板の色にも掛かる・縮んだ板にミップマップが無い・板の中の GPU だけの中身（ホストのテクスチャ）と入れ子の窓の中の板は描かない・板の中のモーダルの dialog と popover はページの Top Layer に出る・交差する板どうしは中心の距離で並べる・Wayland の捕捉は要求をコンポジタが受け取る所までの確認で、実機のマウスでは未確認・CPU の 3D は作業面をフレームごとに確保する（400 × 300 で約 2.5 MB。GPU の無いときの経路）。
- **材質と描画**　テクスチャはベースカラーだけ・IBL・法線マップ・線・点・ミップマップが無い・半透明の並べ替えは物ごとで、1 つの形の中の三角形は並べない・平行な光は 1 灯だけ。
