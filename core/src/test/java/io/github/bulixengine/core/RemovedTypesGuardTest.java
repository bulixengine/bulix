package io.github.bulixengine.core;

import static io.github.bulixengine.core.ArchitectureSources.ALL_MODULE_MAIN_ROOTS;
import static io.github.bulixengine.core.ArchitectureSources.allSourceRoots;
import static io.github.bulixengine.core.ArchitectureSources.checkCodeLines;
import static io.github.bulixengine.core.ArchitectureSources.checkTypeNames;
import static io.github.bulixengine.core.ArchitectureSources.repoRoot;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 消した型と旧経路が、全モジュールの本体・試験に戻らないことの番人（一覧は {@link #REMOVED_TYPES}）。
 */
class RemovedTypesGuardTest {

    /**
     * BX-241 で消したプロセス共有の切り替えの表。切り替えは読む所の設定にした: CPU の描画器の比較の基準は {@code SceneRasterizer.Switches}、
     * GPU の描画器は描画器ごとの {@code rectTrees}・{@code boundedLayers}・{@code downsampledBlur}（BX-313F で {@code retainScrollLayers} は保つ層の {@code retainLayers} へ一本化）、ワーカー数は
     * {@code LayoutTaskPool#setWorkerThreads}（起動引数はホストと計測の入口が読む）、段別計測は {@code StageProfiler#enable}。誰も既定値から
     * 変えていなかった切り替え（レイアウトの並列・分割数・行の直列化・矩形の容量・改行の空白・確保量の計測・GPU のスクロール量の丸め・シートの雛形）は
     * 切り替えごと消した。
     */
    static final List<String> M3B431_DELETED_TYPES = List.of("Shortcut", "EngineFlags");

    @Test
    void processSwitchTablesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) {
            for (String hit : checkTypeNames(repoRoot().resolve(root), M3B431_DELETED_TYPES)) bad.add(root + "/" + hit);
        }
        for (String f : M3B431_DELETED_TYPES) {
            Path src = repoRoot().resolve("core/src/main/java/io/github/bulixengine/core/l1_base/kernel/" + f + ".java");
            if (Files.exists(src)) bad.add("core/l1_base/kernel/" + f + ".java が戻った");
        }
        assertEquals(List.of(), bad, "プロセス共有の切り替えの表が戻った（切り替えは読む所の設定にする。計画書 §3.4 BX-241）");
    }

    /** BX-188 で消した旧レイアウト経路の型。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> LEGACY_PATH_TYPES = List.of(
            "LayoutBox", "MeasureMemo", "PlacementMemo", "PlacementDeps", "LayoutReads", "MeasureReads", "ReadKind",
            "PaintStamps", "PartialBuild", "ChildWindow", "ChangeReads", "ReusableTable", "FragmentProjection", "EnginePath",
            "RenderPipeline", "RenderTreeBuilder", "InPlaceRelayout", "RepositionPass", "TextChanges", "DisplayListBuilder",
            "FragmentPaint", "PaintOrder", "InkBounds", "InkState", "PaintDescent", "ILayoutBoxRenderer", "BlockLayoutEngine",
            "FlexLayoutEngine", "GridLayoutEngine", "TableLayoutEngine", "VerticalWritingEngine", "HorizontalReturnEngine",
            "LayoutEngine", "LayoutContext", "BoxTreeBuilder", "BoxMeasurer", "LineBuilder", "FlowBuilder", "AnchorPositioning",
            "ScrollExtentCalc", "MulticolLayout", "ContextFlags", "FenwickVirtualList");

    static List<String> checkLegacyTypes(Path base) throws IOException {
        return checkTypeNames(base, LEGACY_PATH_TYPES);
    }

    /** BX-172 で消した MOD の旧レンダラの型と、旧レンダラへ切り替える設定。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> LEGACY_MOD_RENDERER_TYPES = List.of(
            "DisplayItemDrawer", "LayerCompositor", "WebSdfShader", "TextElementRenderer", "OutlineTextRenderer",
            "BackgroundRenderer", "ControlElementRenderer", "MediaElementRenderer", "RoundedRectRasterizer", "RasterTextures",
            "CoreGpuSurface", "McMediaImages", "useCoreBackend", "useSdfShader");

    /** BX-196 で消した描画用の木と平坦な層別断片の型。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> M3B2_DELETED_TYPES = List.of(
            "PaintTreeBuilder", "PaintNode", "PaintView", "TreeRun", "StickyOffset", "AnchorFollow",
            "TreePainter", "TreeStacking", "FragSeq");

    /** BX-197 で消した旧問い合わせ型（当たり判定・互換アダプタ・旧抽象木）。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> M3B3_DELETED_TYPES = List.of(
            "HitTestIndex", "PaintBox", "PaintRun", "SceneBox", "UIHitResult");

    /** BX-217 で走査器（{@code SceneWalker}）と {@code SceneDamage} に置き換えて消した描画の駆動・差分の型。 */
    static final List<String> M3B4B4A_DELETED_TYPES = List.of(
            "PaintSceneDriver", "RetainRanges", "RangeBounds", "DamagePlanner", "ReplayKeys");

    /** BX-206B で走査器がシーンを直接たどるようにして消した、一時アダプタ・描画器の準備の列・列の階層の型。 */
    static final List<String> M3B424B_DELETED_TYPES = List.of(
            "SceneDisplayListAdapter", "SceneAdapterBox", "SceneAdapterSupport", "OpComposer", "ItemSink", "FrameComposer", "FrameStructure");

    /**
     * BX-198 で消した、DOM の木の形（親・子・兄弟）とタグ・id・Bloom をオフヒープの列に写して子の並びと二重に同期していた型。
     * 番号は {@code NodeIds}（番号と世代だけ）、木の形の正本は子の並び、セレクタの足切りは {@code SelectorIndex}。
     */
    static final List<String> LEGACY_DOM_ARENA_TYPES = List.of("DocumentArena");

    /**
     * BX-223 で消した、旧 {@code TextShaper} の整形・折り返し・区切りの記憶（static の表・{@code ThreadLocal} 3 つ・2 世代の表）と、
     * それだけが使っていた型。新経路の行は {@code InlineFlow}・{@code LineBreaker} が組み、送り幅は書体が持つ
     * {@code TextMemo}（計画書 §2.3 の L1）が覚える。空白の処理は {@code WhiteSpaceProcessing}。
     */
    static final List<String> M5_5_DELETED_TEXT_TYPES = List.of(
            "TextShaper", "ParagraphSegments", "ShapedInterval", "WrappedParagraph", "NaturalSegments", "SegmentBase", "TextStyle");

    /** BX-209C で消した値の項目と、その値・平坦な列を扱った道具。 */
    static final List<String> M3B430C_DELETED_TYPES = List.of("DisplayItem", "PaintCell", "TestFlatItems", "DisplayItemFonts");

    /**
     * BX-209C: 値の項目 {@code DisplayItem}（と位置・色の値 {@code PaintCell}）は全モジュール・テスト・ベンチから消した。描く項目は語から読む
     * {@code PaintItem}（本体は {@code OpItem}）、鍵と部品の番号は {@code PaintKeys}、テストは道具の値 {@code TestItem}（{@code TestItems} が
     * 走査から写す。平坦な列も {@code TestItems#absolute}）。メタ・付帯情報のオブジェクト（{@code RenderMeta}・{@code RenderHints}）は本体の
     * 生成器が命令の語へ書く値としてだけ残り、テストの道具と MOD は読まない。描く項目はメタを値に戻す口（{@code metaValue}）を持たない
     * （ホストの中身は書体の高さとベースラインを欄で持つ）。
     */
    @Test
    void valueItemsStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B430C_DELETED_TYPES));
        for (String hit : checkTypeNames(repoRoot().resolve("core/src/testFixtures/java"), List.of("RenderMeta", "RenderHints"))) {
            bad.add("core/src/testFixtures/java/" + hit);
        }
        String model = "core/src/main/java/io/github/bulixengine/core/l4_paint/";
        for (String f : List.of("model/PaintItem", "scene/OpItem", "scene/DrawOps")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(model + f + ".java"), Pattern.compile("\\bmetaValue\\(|\\bRenderMeta\\s+meta\\b")));
        }
        assertEquals(List.of(), bad, "値の項目かその道具が戻った、またはテストの道具・MOD がメタのオブジェクトを読む（計画書 §3.4 BX-209C）");
    }

    /**
     * BX-209D: 付帯情報のオブジェクト {@code RenderHints} は全モジュール・テスト・ベンチから消した。生成器は部品の付帯情報（{@code ItemProps}）を
     * 組み立て器の使い回す欄（{@code DrawOpsBuilder.Hints}）へ写し、組み立て器がメタの語へ直接書く（{@code MetaWords}）。生成器の入力のメタ
     * {@code RenderMeta} は付帯情報を持たず（{@code withHints} は無い）、語からメタを値に戻す口（{@code MetaWords#read}・カーソルの
     * {@code metaValue}・組み立て器の {@code meta(i)}・{@code setMeta}）も無い。
     */
    @Test
    void renderHintsStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("RenderHints")));
        String paint = "core/src/main/java/io/github/bulixengine/core/l4_paint/";
        bad.addAll(checkCodeLines(repoRoot().resolve(paint), Pattern.compile("\\b(withHints|hintsReuse|reuseCandidate)\\(|\\.hints\\(\\)\\.")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/MetaWords.java"), Pattern.compile("\\bnew RenderMeta\\(|static RenderMeta ")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/DrawOpsBuilder.java"),
                Pattern.compile("RenderMeta\\[\\]|\\bsetMeta\\(|public RenderMeta meta\\(")));
        assertEquals(List.of(), bad, "付帯情報のオブジェクトか、メタを値に戻す口が戻った（付帯情報は語へ直接書く。計画書 §3.4 BX-209D）");
    }

    /**
     * BX-323B ②: 描く項目は属性の写しの文字列の表（{@code events}）を持たない。置換の中身は型の値（{@code ItemContent}: 動画・キャンバス・
     * 3D の世界・ホストの場面）で渡し、当たり判定・ホストの入力は要素の写し（{@code SceneLayer#values}）を読む。項目の型・命令の列・生成器・
     * ホストの中身の口に文字列の表と {@code events} の口を戻さない（MOD・テストの道具も読まない）。
     */
    @Test
    void itemAttributeTableStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        String paint = "core/src/main/java/io/github/bulixengine/core/l4_paint/";
        Pattern table = Pattern.compile("Map<String,\\s*String>|\\bHAS_EVENTS\\b|\\bevents\\(\\)");
        for (String f : List.of("model/PaintItem.java", "scene/OpItem.java", "scene/DrawOps.java",
                "scene/DrawOpsBuilder.java", "OpList.java", "ItemProps.java", "OverlayOps.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(paint + f), table));
        }
        // 生成器は要素の属性の写し（DomValues）を読んでよいが、項目へ写す口は持たない
        Pattern copy = Pattern.compile("\\bHAS_EVENTS\\b|\\bevents\\(\\)|\\.put\\(\"(media-|canvas-|data-|on)");
        for (String f : List.of("PaintSupport.java", "ControlPainter.java", "BoxItemPainter.java", "LayerImagePainter.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(paint + f), copy));
        }
        Pattern read = Pattern.compile("\\b(it|el|item|c|p|phItem|mp3|wav|gif)\\.events\\(\\)");
        for (String root : allSourceRoots()) bad.addAll(checkCodeLines(repoRoot().resolve(root), read));
        bad.addAll(checkCodeLines(repoRoot().resolve("core/src/testFixtures/java/io/github/bulixengine/core/l5_host/view/TestItem.java"), table));
        assertEquals(List.of(), bad, "描く項目の属性の表が戻った（置換の中身は ItemContent の型で渡す。計画書 §3.5 BX-323B ②）");
    }

    /**
     * BX-209E: 命令は描画 ID の綴りの語を持たない（同一性は鍵だけ。ID は読む側が持ち主の節の鍵と鍵の部品の番号から組む。{@code PaintParts}）。
     * 持ち主の ID・接尾辞・通し番号の語と層の持ち主の ID の欄、生成器が ID の文字列を渡す口、節ごとの部品の ID の記憶（{@code partKey}）を戻さない。
     */
    @Test
    void drawIdSpellingWordsStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        String paint = "core/src/main/java/io/github/bulixengine/core/l4_paint/";
        Pattern words = Pattern.compile("\\b(HAS_BASE|BASE_OWNER|ID_SAME|ID_SUFFIX|ID_NUMBER|ID_FULL|idMask)\\b|\\bowner\\s*=\\s*-1|\\b(b|ops)\\.owner\\b");
        for (String f : List.of("scene/DrawOps.java", "scene/DrawOpsBuilder.java", "scene/OpItem.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(paint + f), words));
        }
        bad.addAll(checkCodeLines(repoRoot().resolve(paint), Pattern.compile("\\bString baseNodeId, String id\\b|\\bpartId\\(|\\.partKey\\(\\d")));
        bad.addAll(checkCodeLines(repoRoot().resolve("core/src/main/java/io/github/bulixengine/core/l2_document/dom/"),
                Pattern.compile("\\bpartKey(Cache|Base)?\\b")));
        assertEquals(List.of(), bad, "命令の描画 ID の綴りの語か、生成器が ID の文字列を渡す口が戻った（ID は持ち主の節と部品の番号から組む。計画書 §3.4 BX-209E）");
    }

    /** BX-210 で消した、項目の同一性で静止フレーム・変化を見る型と、列全体を絶対座標へ直す本番の型。 */
    static final List<String> M3B4B4B_DELETED_TYPES = List.of("StaticFrameGate", "ItemDiff", "AbsoluteItems");

    /**
     * BX-206B: 走査器がシーンを直接たどるので、一時アダプタ（{@code SceneDisplayListAdapter}・親つきの箱 {@code SceneAdapterBox}・組み立て
     * {@code OpComposer}・受け口 {@code ItemSink}）・描画器の準備が組む列 {@code FrameComposer}・列の階層 {@code FrameStructure} を戻さない。
     * たどりの箱 {@code WalkBox} を読むのはたどりの部品だけ（残す部品〔項目の生成器・{@code LayerOps}・{@code SceneDamage}〕は {@code SceneLayer} と
     * 明示した置き場所を読む。計画書 §1.4 の 4）。
     */
    static final Set<String> WALK_BOX_READERS = Set.of(
            "WalkBox.java", "WalkSupport.java", "SceneTraversal.java", "ItemComposer.java",
            "ClipTextMasks.java"); // background-clip: text のマスクの文字を走査の間だけ組む部品（BX-323B ②）

    @Test
    void legacySceneAdapterTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) {
            bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B424B_DELETED_TYPES));
            for (String hit : checkTypeNames(repoRoot().resolve(root), List.of("WalkBox"))) {
                String file = hit.substring(0, hit.indexOf(':'));
                if (!WALK_BOX_READERS.contains(file.substring(file.lastIndexOf('/') + 1))) bad.add(root + "/" + hit);
            }
        }
        assertEquals(List.of(), bad, "BX-206B で消した一時アダプタ・準備の列・列の階層が戻った、またはたどりの箱 WalkBox をたどりの外が読んだ（計画書 §3.4）");
    }

    /**
     * 本流から呼ばれず、テストだけが残していた部品と、以前は各テストに散っていた「消した型」。前者は BX-172 で MOD の描画器を消したときに
     * :core に残った部品（角丸の帯・世界内の面の字形の切り抜き・MC の字形の置き場・FBO のプールと層の矩形）、BX-197 で使い手が消えた
     * {@code ClipResolver}、未接続の層の置き場・GSUB・SIMD のレイアウト部品、別名だけのシェーダーの型、呼ばれないホログラムの管理。
     * {@code StickyShift}・{@code ScrollContentInfo} は表示リストの時代のスクロールの中身の記録で、BX-173B で走査の記録
     * {@code SceneTraversal.Content} へ吸収した（計画書 §3.4 の削除対象）。
     * 戻すなら本流へ接続してから、この一覧から外す（計画書 §5 運用ルール 7）。
     */
    static final List<String> UNWIRED_OR_REMOVED_TYPES = List.of(
            "RoundedRectGeometry", "QuadClip", "AtlasCache", "AtlasFootprint", "AtlasSizing", "GlyphKey", "LayerPool", "VramBudget",
            "LayerBounds", "ClipResolver", "LayerAtlas", "GpuRectShader", "GpuAnimation", "GsubTable", "ShapedLine", "IntArrayListLite",
            "ServerHologramManager", "ScalarSimd", "SimdBackend", "SimdBackends", "SimdLayoutKernel", "SimdHitTester", "LayoutResultCache",
            "CalcProgram", "StyleStructs", "ItemKeys", "RenderKeys", "EnderFrameStandalone", "AwtDisplayItemDrawer", "EnderPanel",
            "AwtFontResolver", "StickyShift", "ScrollContentInfo",
            "CssAnimator", "AnimationStates", "AnchorMotion", // BX-282: 補間の表は論理の側の 1 つ（BX-329 ⑦ から MotionTable）
            "StandaloneView", // BX-247B: 窓のホストは StandaloneHost（入力の振り分けは InputRouter）
            "ShorthandPlan", // BX-240B: ショートハンドは解析のときに展開する（Shorthands）。要素ごとの展開とその記憶は無い
            "DynamicSceneState", // BX-279: フレームの値は property tree（PropertyTrees。層を置く式は ScrollTree#place の 1 か所）
            "GpuTreeStore", // BX-280: GPU は平坦な記録の表（GpuRecords・GpuRecordStore）。階層と補間は CPU の property tree が解く（決定 BL）
            "TransformOverride", // BX-280: 当たり判定・CSSOM の今の姿勢は変形の木（TransformTree#local）の 1 つの口
            "StyleSet", // BX-289: 照合は MatchedRules、カスケードは StyleResolver#cascade（対話の規則の判定を解いて捨てる包みを消した）
            "DocumentPseudoClass", // BX-312A: 文書の状態の擬似クラスは SelectorToken の条件のビット（Selector.Condition）
            // BX-307: 縦書きは論理の座標で組む（書字方向の根は OrthogonalFlow、物理の辺は LogicalBox、出口の写しは WritingModeConverter）。
            // 回転して包む箱と軸を入れ替えたスタイルは無い
            "OrthogonalBoxes", "OrthogonalStyles",
            "UiDocumentCompiler"); // 委譲だけの窓口（読み込みは DocumentLoader・SheetLoader、1 回だけのフレームは FrameRender）

    /** 付加の入力の排他スロット {@code ConstraintSpace.Extra} と、段組の後処理スライスの印 {@code Multicol.Slice}（BX-309。決定 CV）。断片化の印は {@code BreakToken}、付加の入力は {@code ConstraintSpace.Extras}。 */
    static final List<String> M8_7_DELETED_FRAGMENTATION_TYPES = List.of("Extra", "Slice");

    /** 窓の方式の段組の型（BX-309 ⑧ で上から組む断片化〔{@code Fragmenter}・{@code ColumnFlow}〕へ一括で切り替えて消した）。 */
    static final List<String> M8_7_DELETED_WINDOW_TYPES = List.of("ColumnAtoms", "ColumnPacking", "ColumnSlicer", "ColumnRows", "ColumnNest",
            "ColumnOof", "withRest", "priorOfParts");

    /**
     * BX-329 ⑦（2026-12-17）で消した補間の 2 本目の持ち手: 描画の側のチャネルの曲線を作った {@code StyleMotion} と、それが次のフレームの初めに
     * 引き取ったスタイルの変化の記録 {@code StyleMotionLog}（曲線は書き手 {@code StyleAnimator} が同じ始動の時点に作り {@code MotionTable} に載せる）。
     */
    static final List<String> M9_4_DELETED_MOTION_TYPES = List.of("StyleMotion", "StyleMotionLog");

    /** BX-323C で消した要素の名前の判定（性質は要素の定義 {@code ElementDefinition} の欄、引くのは {@code ElementRegistry} だけ）。 */
    static final List<String> M9_3C_DELETED_ELEMENT_TYPES = List.of("ElementTraits", "ReplacedElements");

    /** BX-323B ②（2026-12-16）: エンジン独自の属性 {@code <img data-hit-alpha>} の透過の当たり判定（決定 CH。要るなら利用者の Java の側で持つ）。 */
    static final List<String> M9_3B_DELETED_HIT_ALPHA_TYPES = List.of("AlphaMask", "AlphaMaskProvider", "AlphaMasks", "AlphaHitTest");

    /**
     * BX-323B の残りで消した、字句を引き直す道: 値の文字列から字句の木を引く、プロセスに 1 つの記憶 {@code VALUE_CACHE} と、補間の一括指定を使うたびに
     * 文字列から読んだ {@code AnimationParser}（宣言のときに {@code MotionShorthands} が展開し、{@code MotionList} の型で持つ）。
     */
    static final List<String> M9_3B_DELETED_RETOKENIZE_TYPES = List.of("AnimationParser", "VALUE_CACHE");

    /**
     * BX-396 で消した、画像の持ち方ごとの表: HTTP の画像だけの表、向きを直した写し・切り抜いた写しのプロセスに 1 つの表と、描画器ごとに 64 枚までの
     * テクスチャの表。画素はエンジンの {@code ImageStore}、テクスチャは {@code GpuImages} の 1 つずつが持つ。
     */
    static final List<String> M9_7_DELETED_IMAGE_TYPES = List.of("HttpImageFetcher", "OrientedImages", "ImageTextureCache");

    /** BX-365A で消した型（装置の実装は文脈と面だけを作り、窓は描画先だけを返す。クリップボードは platform.window.Clipboard の 1 つ）。 */
    static final List<String> M6F_7A_DELETED_TYPES = List.of("GlRenderBackend", "VkRenderBackend", "GpuApiKind", "HostDevice",
            "SoftwarePresent", "DesktopVideoDecoder", "SurfaceClipboard", "GpuSurfaceHost");

    /**
     * BX-381 で消した、編集の DOM をコマンドごとにたどる型。位置は平文 {@code EditText} の 1 つ、DOM の変更は {@code EditDelete}・{@code EditInsert}・
     * {@code EditSplit}（記録は {@code EditTree}）、キャレットの座標は {@code EditLines}。{@code SourceSelection} は、ドラッグの元の範囲の写し（ドラッグは運ぶ文字
     * だけを持ち、消すのは今の選択）。
     */
    static final List<String> M6A_9_DELETED_EDIT_TYPES = List.of("DomCaretGeometry", "DomDelete", "DomMutations", "DomSpanDelete", "SourceSelection");

    /**
     * BX-382 で消した、文書とビューの終わりに種類ごとに片付ける型と、文書がホストの受け手を覚える口。文書の間だけ要る物は {@code LiveDocument}・
     * {@code HostedDocument} ごと替え、文書からビューへの知らせは {@code DocumentOwner} の 1 つの口を通る。
     */
    static final List<String> M6A_10_DELETED_TYPES = List.of("ExtensionCleanup", "InlineActionSink", "DomChangeListener");

    /** BX-382 で消した、状態の値の束縛の型（節の外の控えの表・知らせずに値を書く列）。束縛は節が持つ {@code NodeBinding} の 1 つ。 */
    static final List<String> M6A_10_DELETED_BINDING_TYPES = List.of("TemplateDeps", "InlineStyleOverlay", "BindingPatchTable");

    /**
     * BX-369 で消した、流れの全体を 1 つに組む経路の型と口: 塊ごとに組んだ後で境の余白を解き直した {@code StackedChunks}（塊は入る状態 {@code FlowEntry} を
     * 受け取って初めから決まった位置に組む）と、行の持ち主の全ての子を先頭から見る前提の述語 {@code isPureFlow}（{@code InlineDrafts} へ）。
     */
    static final List<String> M8_24_DELETED_FLOW_TYPES = List.of("StackedChunks", "isPureFlow");

    /**
     * BX-401 で消した、CPU の塗りの 64×64 のタイル: 行を横に切るので、行ごとに 1 度で済む支度を切れ端の数だけ繰り返していた。横幅いっぱいの帯
     * {@code StripQueue} が受け持つ。
     */
    static final List<String> M9_11_DELETED_TILE_TYPES = List.of("TileQueue");

    /** BX-213A で消した 3D の型（公開の API は物の取っ手 {@code extension.scene3d.Scene}・{@code Object3D}、束は {@code InstancedBatcher} の 1 つ）。 */
    static final List<String> P6A_DELETED_SCENE3D_TYPES = List.of("Scene3DController", "Scene3DControllerImpl", "Hit3DResult", "DrawBatch3D");

    /** BX-213 の順 2〜3 で消した、HTML のタグと属性から 3D の世界を同期する型・タグの表・場面の中に板を組む流れ。 */
    static final List<String> P6_DELETED_DECLARATIVE_SCENE_TYPES = List.of("Scene3DDomSync", "Scene3DTags", "ScenePanelFlow");

    /** BX-386 で消した、節の番号・節そのものを鍵にして状態を持つ表。状態は節の側の {@code NodeSlot} に置き、文書から外れたら捨てる。 */
    static final List<String> M6A_11_DELETED_TYPES = List.of("VirtualNodeSlots", "NodeSlots");

    /**
     * 消した型の表（BX-314: 段ごとに同じ形で散っていた 9 本の番人〔{@code legacy*StaysGone}・{@code domArenaCopyStaysGone}・
     * {@code unwiredAndRemovedTypesStayGone}〕を 1 つにした）。鍵は消した段と行き先、値は識別子として戻ってはならない型の名前。
     * 戻すなら本流へ接続してから表を外す（計画書 §5 運用ルール 7）。
     */
    static final Map<String, List<String>> REMOVED_TYPES = Map.ofEntries(
            Map.entry("旧レイアウト経路（BX-188）", LEGACY_PATH_TYPES),
            Map.entry("MOD の旧レンダラ（BX-172。面はコアの描画だけが描く）", LEGACY_MOD_RENDERER_TYPES),
            Map.entry("描画用の木・TreePainter・FragSeq（BX-196）", M3B2_DELETED_TYPES),
            Map.entry("旧問い合わせ型（BX-197）", M3B3_DELETED_TYPES),
            Map.entry("描画の駆動・差分の型（BX-217。走査器と SceneDamage）", M3B4B4A_DELETED_TYPES),
            Map.entry("静止フレーム・変化を見る型（BX-210。静止の判定は描画器の needsRepaint）", M3B4B4B_DELETED_TYPES),
            Map.entry("DOM の木を写した番号の表（BX-198）", LEGACY_DOM_ARENA_TYPES),
            Map.entry("TextShaper の記憶の型（BX-223）", M5_5_DELETED_TEXT_TYPES),
            Map.entry("使い手の無い部品・消した型（2026-11-30 の棚卸しほか）", UNWIRED_OR_REMOVED_TYPES),
            Map.entry("ConstraintSpace.Extra の排他スロットと Multicol.Slice（BX-309。BreakToken と合成できる Extras へ）", M8_7_DELETED_FRAGMENTATION_TYPES),
            Map.entry("窓の方式の段組（BX-309 ⑧。上から組む断片化へ）", M8_7_DELETED_WINDOW_TYPES),
            Map.entry("要素の名前の判定（BX-323C・決定 DM。要素定義の登録表 ElementRegistry と StandardElements へ）", M9_3C_DELETED_ELEMENT_TYPES),
            Map.entry("画像の透過の当たり判定 data-hit-alpha（BX-323B ②・決定 CH。独自の属性を撤去）", M9_3B_DELETED_HIT_ALPHA_TYPES),
            Map.entry("値の文字列の引き直し（BX-323B。宣言を読むときの型付きの値へ）", M9_3B_DELETED_RETOKENIZE_TYPES),
            Map.entry("CPU の塗りの 64×64 のタイル（BX-401。横幅いっぱいの帯 StripQueue へ）", M9_11_DELETED_TILE_TYPES),
            Map.entry("画像の持ち方ごとの表（BX-396。エンジンの ImageStore と GpuImages へ）", M9_7_DELETED_IMAGE_TYPES),
            Map.entry("補間の 2 本目の持ち手（BX-329 ⑦。書き手 StyleAnimator と表 MotionTable の 1 つへ）", M9_4_DELETED_MOTION_TYPES),
            Map.entry("GL・Vulkan の描画器の包みと装置・窓・動画の内部の写し（BX-365A。装置の契約 platform へ。描画器はエンジンが面の上に作る）", M6F_7A_DELETED_TYPES),
            Map.entry("コマンドごとに DOM をたどる編集（BX-381。平文 EditText の位置 1 つへ）", M6A_9_DELETED_EDIT_TYPES),
            Map.entry("種類ごとの後始末と、文書が覚えるホストの受け手（BX-382。持ち主ごと替える）", M6A_10_DELETED_TYPES),
            Map.entry("節の番号や節を鍵にした状態の表（BX-386。節の側の NodeSlot へ）", M6A_11_DELETED_TYPES),
            Map.entry("状態の値の束縛の、節の外の控えと直接の書き込み（BX-382。節の持つ NodeBinding へ）", M6A_10_DELETED_BINDING_TYPES),
            Map.entry("流れの全体を 1 つに組む経路（BX-369。塊は FlowChunks・InlineDrafts が入る状態を受け取って組む）", M8_24_DELETED_FLOW_TYPES),
            Map.entry("ノード番号で命令する 3D の口と、別に並べた束（BX-213A。Three.js 風の Scene・Object3D へ）", P6A_DELETED_SCENE3D_TYPES),
            Map.entry("HTML のタグで 3D の世界を書く経路（BX-213。世界は Java の Scene、HTML は窓 <viewport-3d> だけ）", P6_DELETED_DECLARATIVE_SCENE_TYPES));

    @Test
    void removedTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : allSourceRoots()) {
            for (var e : new TreeMap<>(REMOVED_TYPES).entrySet()) {
                for (String hit : checkTypeNames(repoRoot().resolve(root), e.getValue())) bad.add(e.getKey() + ": " + root + "/" + hit);
            }
        }
        assertEquals(List.of(), bad, "消した型が戻った（戻すなら本流へ接続してから REMOVED_TYPES を外す。計画書 §5 運用ルール 7）");
    }

    /** 3D の世界を書く旧タグと属性は、本体・見本のどこにも現れない（BX-213 の順 3。HTML が持つのは窓 {@code <viewport-3d>} の置き場所だけ）。 */
    @Test
    void declarativeSceneTagsStayGone() throws IOException {
        Pattern old = Pattern.compile("(scene|mesh|group|camera|light|ui-panel)-3d|data-orbit|claimForDocument|ownedByDocument");
        List<String> bad = new ArrayList<>(), roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/demo/java", "core/src/testFixtures/java"));
        for (String root : roots) bad.addAll(checkCodeLines(repoRoot().resolve(root), old));
        for (String file : List.of("core/src/main/resources/io/github/bulixengine/css/ua.css", "core/demo/resources/scene3d/scene3d.html")) {
            if (old.matcher(Files.readString(repoRoot().resolve(file))).find()) bad.add(file);
        }
        assertEquals(List.of(), bad, "3D の世界を HTML で書く経路が戻った（計画書 §2.6）");
    }

    /** エンジンは独自の属性 {@code data-hit-alpha} を読まない（決定 CH。機能は利用者の Java の API の側で持つ。BX-323B ②）。 */
    @Test
    void hitAlphaAttributeStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) bad.addAll(checkCodeLines(repoRoot().resolve(root), Pattern.compile("data-hit-alpha|hitAlpha")));
        assertEquals(List.of(), bad, "独自の属性 data-hit-alpha の読み手が戻った（決定 CH）");
    }

    @Test
    void legacyTypeDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Old.java",
                "class Old {\n  LayoutBox b;\n  /** LayoutBox は注釈なので数えない */\n  String s = \"MeasureMemo\";\n  int layoutBoxCount;\n}"),
                dir -> assertEquals(1, checkLegacyTypes(dir).size(), "識別子の LayoutBox だけを数える"));
    }
}
