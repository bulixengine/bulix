# 本番 Java の重複調査と削減候補

2026-12-17 調査、基準コミット `8954b06d`。本番の動作や公開 API は変更していない。

**状態（2026-12-18）**　17 件は全て [M6a-7](../plan/ENGINE_REARCHITECTURE_PLAN.md#m6a-7) で判定・統合済み（C2・C4・C5 は一部を理由つきで維持）。ID ごとの統合先・削除箇所・確認したテスト・残した理由は [計画書の記録 12](../plan/archive/12_plan_implementation_notes.md#m6a-7)。完了時の再集計は 80 組・170 宣言。以下の表と行番号は調査時のまま残す。

**最初の変更には A1〜A3 を推奨する。** 描画属性のコピー、リスト項目の判定、段組用の仮の根の生成を、それぞれ同じパッケージの中で 1 か所にできる。3 件は独立して変更・検証できる。CPU と GPU のフィルター処理（B4）と MOD の DOM 復元（C1）は、片方だけ修正すると経路によって結果が変わるため、共通化の効果が大きい。

| 優先順 | 件数 | 判断の目安 |
|---|---:|---|
| [A　小さく切り出せる](#a) | 5 | 既存の関数に寄せるか、同じパッケージ内で共通化できる |
| [B　挙動をテストで固定して進める](#b) | 7 | 型、モジュール、状態の境界に注意が要る |
| [C　差異と費用を確認してから判断する](#c) | 5 | 通信形式、ホスト固有の処理、描画・配置の性能に影響し得る |

[メソッド本体の一致一覧](methods.tsv) は **96 組、207 宣言**。ここから同じ規則を保守している箇所を選び、部分一致や構造の比較で見つけたものも加えて **17 件** に整理した。1 件に複数の一致をまとめたものや本体の完全一致がないものもある。件数から削除可能な行数や性能改善は推定していない。以下のテスト名は変更時の確認先で、今回の実行結果は末尾に記す。

<a id="a"></a>

## A　小さく切り出せる

| ID・対象 | 重複と削減案 | 確認先 |
|---|---|---|
| A1　描画属性のコピー | [ItemProps:44](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/ItemProps.java#L44) のコピーコンストラクタと [ItemProps:96](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/ItemProps.java#L96) の `copyFrom` は 18 項目すべて同じ代入。コンストラクタから `copyFrom(src)` を呼べば、項目追加時にコピー先を 2 か所直す必要がなくなる。初期化の `reset` は残す。 | `ItemPropsContentTest`。既存の中身・文字に加え、画像の敷き詰めや位置もコピーと再利用で確認 |
| A2　リスト項目の判定 | [BoxTreeCompiler:459](../../core/src/main/java/com/nishiyu/enderframelib/core/box/BoxTreeCompiler.java#L459) のカウンターは自前の [BoxTreeCompiler:633](../../core/src/main/java/com/nishiyu/enderframelib/core/box/BoxTreeCompiler.java#L633) を、同じ処理内の [BoxTreeCompiler:467](../../core/src/main/java/com/nishiyu/enderframelib/core/box/BoxTreeCompiler.java#L467) は [MarkerBoxes:33](../../core/src/main/java/com/nishiyu/enderframelib/core/box/MarkerBoxes.java#L33) を呼ぶ。どちらも `display` の null 検査と `listItem()`。後者に統一して前者の定義を除く。 | `ListMarkerTest`。番号とマーカーの有無を同時に確認 |
| A3　段組で断片を包む根 | [ColumnFlow:558](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/ColumnFlow.java#L558) と [OofSplit:210](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/OofSplit.java#L210) の `wrap` は、子が 1 つの `FlowChunk`、`ChunkedFlow`、仮の `LayoutFragment` の引数まで一致。[LayoutFragment:128](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/LayoutFragment.java#L128) の既存の生成処理の近くにファクトリを 1 つ置く。 | `MulticolSpannerTest` と `MulticolOutOfFlowSplitTest`。段抜きと絶対配置の両方を確認 |
| A4　DOM の根と接続先 | [TopLayerOps:11](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/TopLayerOps.java#L11) の `documentOf` は [DocumentLink:18](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/DocumentLink.java#L18) の `connected` に委譲できる。[ConstraintValidator:304](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/ConstraintValidator.java#L304)、[FormController:222](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/FormController.java#L222)、[StandardDefaultActions:280](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/StandardDefaultActions.java#L280) の `getRoot` も一致。[TreeOps:306](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/TreeOps.java#L306) の `root` が返す型と親の取得方法を確認し、内部で使う根の探索をまとめる。 | `TopLayerTest`、`FormValidationTest`。切り離した木にも所有文書があり得るため、`ownerDocument` で接続を判定しない |
| A5　CSS の識別子 | [LayerPositions:124](../../core/src/main/java/com/nishiyu/enderframelib/core/css/LayerPositions.java#L124)、[LayerRepeats:78](../../core/src/main/java/com/nishiyu/enderframelib/core/css/LayerRepeats.java#L78)、[LayerSizes:132](../../core/src/main/java/com/nishiyu/enderframelib/core/css/LayerSizes.java#L132) は単一の IDENT だけを `Locale.ROOT` で小文字化する。[TransformOrigin:47](../../core/src/main/java/com/nishiyu/enderframelib/core/css/TransformOrigin.java#L47) と [LayerBoxes:69](../../core/src/main/java/com/nishiyu/enderframelib/core/css/LayerBoxes.java#L69) も同じ条件。共通の字句処理に寄せ、位置・繰り返し・大きさの既定値は個別に残す。 | `TypedBackgroundLayersTest`、`TransformOriginKeywordTest`。複数語、関数、大文字、空の層を確認 |

<a id="b"></a>

## B　挙動をテストで固定して進める

| ID・対象 | 重複と削減案 | 保持する違い・確認先 |
|---|---|---|
| B1　DOM の検索と子の操作 | [HtmlDocument:572](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/HtmlDocument.java#L572)、同じファイルの [HtmlDocument:638](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/HtmlDocument.java#L638)（`HtmlDocumentFragment`）、[HtmlElement:207](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/HtmlElement.java#L207) で合計 11 組が一致。まずタグ名・クラス名の絞り込みを [HtmlCollections:143](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/HtmlCollections.java#L143) の近くに集める。次に要素と断片の `prepend`、`append`、`replaceChildren` を [TreeOps:134](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/TreeOps.java#L134) に寄せる。 | 変更を反映する `HTMLCollection` と検索時の結果を保持する `querySelectorAll` を区別。[HtmlElement:282](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/node/HtmlElement.java#L282) の削除順と通知を `WptDomBehaviorTest`、`FragmentInsertTest` で確認 |
| B2　絶対配置・固定配置の判定 | [OutOfFlow:88](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/OutOfFlow.java#L88) と [SceneInlineBuilder:333](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/scene/SceneInlineBuilder.java#L333) は `NONE`、`TEXT` を除外してから位置を判定する。[StyleFacts:225](../../core/src/main/java/com/nishiyu/enderframelib/core/css/StyleFacts.java#L225) にすでに `outOfFlowPositioned` がある。除外を含む箱の判定を `BoxNode` に置き、両側から参照する。 | [SceneLayerProps:58](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/scene/SceneLayerProps.java#L58) の固定配置の区別や浮動要素を含む別の判定は残す。`OofThroughAtomTest`、`OofInAtomicInlinePaintTest`、`OofRouteHitTest` |
| B3　属性変更時の再計算 | [DomEdits:156](../../core/src/main/java/com/nishiyu/enderframelib/common/DomEdits.java#L156) と [ReactiveDomBinder:349](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/ReactiveDomBinder.java#L349) が `style`、`class`、`hidden` を同じ条件で分類する。DOM 側に判定を置き、直接変更とバインディングから参照する。 | [DomEdits:149](../../core/src/main/java/com/nishiyu/enderframelib/common/DomEdits.java#L149) のゲージ専用判定は別に維持。`BindingsTest` に加え 2 つの入口から同じ属性を変え、表示とレイアウトを照合 |
| B4　CPU・GPU のフィルター | [LayerFx:28](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/software/LayerFx.java#L28) と [GpuEffects:92](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/gpu/GpuEffects.java#L92) には段の種類、作業用の型、`stages` が二重にある。色行列と不透明度を畳み、ぼかしと影で段を分ける処理を [FilterOp:156](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/model/FilterOp.java#L156) の近くに集める。変数名が異なるため完全一致一覧には出ない。 | GPU の最終色の適用、作業層の予算、CPU の画素処理は各実装に残す。`FilterAndBlendTest`、`ColorFilterPixelTest` と CPU・GL・Vulkan の画素比較で、影を挟む順序と背景フィルターも確認 |
| B5　テクスチャ検査 | [GlTexture:118](../../core-gl/src/main/java/com/nishiyu/enderframelib/core/paint/gl/GlTexture.java#L118) と [VkTexture:146](../../core-vulkan/src/main/java/com/nishiyu/enderframelib/core/paint/vulkan/VkTexture.java#L146) の `contentOk`、`copyableOk`、`checkRegion` が同一。[GpuTexture:42](../../core/src/main/java/com/nishiyu/enderframelib/core/kernel/gpu/rhi/GpuTexture.java#L42) の `checkUse` と同様に共通の検査へ寄せる。 | 読み書きとコピーで許可形式が違う。使用寸法、RGBA16F、マルチサンプルと例外を `GpuDeviceContract` の GL・Vulkan 両実装で確認 |
| B6　オフヒープの float 列 | [OffHeapColumns:34](../../core/src/main/java/com/nishiyu/enderframelib/core/kernel/memory/OffHeapColumns.java#L34) の `Floats` と [OffHeapFloatColumn:11](../../core/src/main/java/com/nishiyu/enderframelib/core/kernel/memory/OffHeapFloatColumn.java#L11) は確保・読み書き・一括コピー・境界検査が重なる。前者の本番利用元は [BindingPatchTable:29](../../core/src/main/java/com/nishiyu/enderframelib/core/kernel/compiler/BindingPatchTable.java#L29)。既存の後者へ移し、[BindingPatchTable:194](../../core/src/main/java/com/nishiyu/enderframelib/core/kernel/compiler/BindingPatchTable.java#L194) の拡張時は `copyPrefixFrom` が使える。 | 新しい領域は NaN、古い値は維持。公開型の利用者と [テスト専用コードの台帳](../../core/src/test/resources/test-only-code.txt#L70) を確認。`OffHeapColumnsTest`、`BindingPatchTableTest`、`Scene3DCoreTest` |
| B7　ポインターの状態更新 | [InteractionChains:51](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/InteractionChains.java#L51) と [InteractionChains:71](../../core/src/main/java/com/nishiyu/enderframelib/core/dom/InteractionChains.java#L71) で、祖先の列を作り、外れた要素と入った要素を更新し、作業用の列を交換する手順が同じ。差分走査を 1 つにし、hover と active の書き込みを分ける。 | フォーカスの更新には追加の無効化がある。対象が同じまま親が移った場合、全解除、入力中の確保量を確認。`InteractionPipelineTest`、`InteractionStateOwnershipTest` |

<a id="c"></a>

## C　差異と費用を確認してから判断する

| ID・対象 | 共通化できる範囲 | 着手前に確認すること |
|---|---|---|
| C1　MOD の DOM 直列化 | [DomMutationRecord:277](../../mod/src/main/java/com/nishiyu/enderframelib/network/DomMutationRecord.java#L277) の内側の `HtmlNodeSerializer` と、同じパッケージの [HtmlNodeSerializer:18](../../mod/src/main/java/com/nishiyu/enderframelib/network/HtmlNodeSerializer.java#L18) は、節の復元、属性、子、テンプレート、深さ制限の処理が重なる。まず再帰的な復元部分を 1 つにする。 | [DomMutationRecord:238](../../mod/src/main/java/com/nishiyu/enderframelib/network/DomMutationRecord.java#L238) の子の挿入は内側の実装を使う。外側は空キーを省略し、`nid` と `nstatic` を使って根で番号を復元する。差分挿入に文書全体の番号復元を適用しない。`TemplateElementTest`、`DomMutationRecordTest`、`HtmlNodeSerializerKeyParityTest`、`PacketBandwidthTest` で両形式を確認 |
| C2　MOD の通常画面とコンテナ画面 | [AbstractEnderScreen:28](../../mod/src/main/java/com/nishiyu/enderframelib/client/gui/AbstractEnderScreen.java#L28) と [AbstractEnderContainerScreen:35](../../mod/src/main/java/com/nishiyu/enderframelib/client/gui/AbstractEnderContainerScreen.java#L35) は同名のインスタンスフィールドが 15 個、本体の一致が 11 組。[AbstractEnderScreen:248](../../mod/src/main/java/com/nishiyu/enderframelib/client/gui/AbstractEnderScreen.java#L248) の表示領域の反映、[AbstractEnderScreen:382](../../mod/src/main/java/com/nishiyu/enderframelib/client/gui/AbstractEnderScreen.java#L382) のセッションを閉じる条件から、既存の `EnderScreenDelegate` に寄せる。 | 親クラスが異なる。スロット座標、`super` の呼び出し、サブクラスが読む protected フィールドを保持。`HeadlessContainerScreenTest` と通常画面の入力・終了・リサイズを確認 |
| C3　GPU バッファの変更範囲 | [GlDevice:511](../../core-gl/src/main/java/com/nishiyu/enderframelib/core/paint/gl/GlDevice.java#L511) と [VkBuffer:74](../../core-vulkan/src/main/java/com/nishiyu/enderframelib/core/paint/vulkan/VkBuffer.java#L74) の `markDirty` と転送後の範囲リセットが重なる。範囲の記録・併合・転送成功後の消去を共通化できる。 | 長さ 0 でも明示指定に切り替わる。GL の転送先と最終転送面の記録、Vulkan のマップへの書き込みは個別に維持。複数の面を順に使い、未転送の範囲が消えないことを検証 |
| C4　Flex と Grid の配置 | [FlexFlow:32](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/FlexFlow.java#L32) と [GridFlow:67](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/GridFlow.java#L67) の幅・高さ・legend の初期計算、[FlexFlow:75](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/FlexFlow.java#L75) と [GridFlow:135](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/GridFlow.java#L135) の保留中の子の座標変換と再利用情報の格納が一致。前半の寸法計算から検討する。 | 既存の `BoxSizing` を利用し、Flex の軸と Grid の領域、内側の高さの丸めは維持。追加の作業オブジェクトが必要なら確保量を測って判断する |
| C5　当たり判定で子に渡す座標 | [SceneHitTest:340](../../core/src/main/java/com/nishiyu/enderframelib/core/paint/scene/SceneHitTest.java#L340)、同ファイルの 480、521、563、619、648 行で子の原点 2 値と表示領域 4 値を算出。計算式はすでに `ScrollTree` にある。まず同じ基準の保存・復元を行う 480、521、563、648 行の 4 経路に絞る。 | 重なり順、クリップ範囲、再帰中の基準の復元が異なる。節ごとの配列確保を避ける。`SceneHitTestTest`、`SceneHitClipTest`、`OofRouteHitTest` と入力時の確保量で判断 |

## 今回は統合を見送る例

- [CompiledDeclarations:256](../../core/src/main/java/com/nishiyu/enderframelib/core/css/CompiledDeclarations.java#L256) の `acceptsLonghand` と `acceptsSubstituted` は本体の表記が一致するが、値の型は `ParsedValue` と `String`。異なる段階でオーバーロードを呼ぶ。
- [GridTrackList:46](../../core/src/main/java/com/nishiyu/enderframelib/core/css/GridTrackList.java#L46) と [GridTracks:19](../../core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment/GridTracks.java#L19) は似た列挙と寸法の型を持つ。CSS の未解決の長さや割合を保持する型と、レイアウトで解決した寸法を保持する型には別の役割がある。
- [GlRenderBackend:69](../../core-gl/src/main/java/com/nishiyu/enderframelib/core/paint/gl/GlRenderBackend.java#L69) と [VkRenderBackend:89](../../core-vulkan/src/main/java/com/nishiyu/enderframelib/core/paint/vulkan/VkRenderBackend.java#L89) の統計取得などは、すでに同じ `GpuRenderBackend` に委譲している。薄い転送メソッドを減らすために公開 API や継承関係を変える利点は小さい。

## 調査範囲と再集計

Git 管理下の各モジュール直下の `src/main/java` にある 1,173 ファイルのうち、先頭が `// 生成物` の 5 ファイル（GlFunctions、WlProtocol、VkConst、VkFunctions、VkStructs）を除いた。対象は core 957、core-desktop 36、core-gl 10、core-lwjgl 6、core-vulkan 16、mod 142 の **1,168 ファイル**。テスト、デモ、生成器、ビルド設定、HTML 等のリソースは集計外。[テストの監査](../test-audit/README.md) は別にある。

リポジトリ直下で JDK 21 と Git を使い、[集計ツール](../../scripts/FindDuplicateMethods.java) を次のように実行する。作業ツリー上のファイルを読み、指定した TSV を上書きする。

```powershell
java scripts/FindDuplicateMethods.java build/duplicates.tsv
git diff --no-index -- docs/duplication-audit/methods.tsv build/duplicates.tsv
```

- JDK の構文木から、本体を持つメソッドとコンストラクタ 14,662 宣言を取得。コメントや元のインデントの影響を除いた本体の `toString()` を比較した。空白を除いた文字数が 40 以上のものを採用し、比較自体には文字列リテラル内の空白も残す。行番号は注釈を含む宣言の開始行。
- 2 宣言の一致が 81 組、3 宣言が 15 組。モジュール別には core 内 59、mod 内 21、core-desktop 内 4、GL と Vulkan 間 9、core・GL・Vulkan 間 2、core と mod 間 1。型解決は行わない。表記の一致だけで削除は決められない。
- 補助調査では、コメントを除いた連続する字句の一致、識別子を置き換えた本体の類似、型ごとのインスタンスフィールド名の重なりを手掛かりに、定義・利用元・関連テストを読んだ。上のコマンドで再集計できるのは本体の一致一覧のみ。意味が同じすべての実装を網羅した調査ではない。
- 調査では集計の再実行と一覧の照合を実施した。本番コードの変更、エンジン・MOD の動作検証、性能測定は行っていない。調査後に 17 件を [再設計計画の M6a-7](../plan/ENGINE_REARCHITECTURE_PLAN.md#m6a-7) に組み込んだ。着手順と進捗は [同計画 §3.1](../plan/ENGINE_REARCHITECTURE_PLAN.md#roadmap) で管理する。
