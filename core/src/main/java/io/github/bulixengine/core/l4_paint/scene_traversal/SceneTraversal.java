package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations;
import io.github.bulixengine.core.l4_paint.box_painting.BoxItemPainter;
import io.github.bulixengine.core.l4_paint.box_painting.ItemProps;
import io.github.bulixengine.core.l4_paint.box_painting.OpList;
import io.github.bulixengine.core.l4_paint.box_painting.PaintSupport;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.CanvasBackground;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.SceneAnchorFollow;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.ScrollbarOrder;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.ViewportContent;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * シーンを描く順にたどる（BX-206B。計画書 §3.4。以前の一時アダプタ {@code SceneDisplayListAdapter} が表示項目の列と列の階層
 * {@code FrameStructure} を組んでいたのを、層をたどりながら受け手 {@link Visitor} へ渡す形にした）。{@link DisplayScene} を CSS 2.2 付録 E の
 * 段の順にたどり、層の描画命令にその場の文脈（位置・クリップ・親の錨）を足して項目にし（{@link ItemComposer}）、節の錨（{@link WalkAnchor}）と
 * 一緒に渡す。項目の親・保持層の範囲・マスクの項目は、層のたどりの入れ子がそのまま決める（列の位置で後から求めない）。
 *
 * <p>受け手は走査器（{@link SceneWalker}。描く）・ホストの中身を集める準備（{@link HostContentCollector}）・テストの道具。記憶は持たず
 * （規範ルール 3）、たどるたびに作る。中身を 1 つの節にまとめるスクロールコンテナはスクロール 0 で組み、今のスクロール量は中身の節・つまみ・中の
 * sticky の錨の移動（{@link WalkAnchor#move}）として渡す。スレッドセーフではない。</p>
 */
public final class SceneTraversal {
    /** 走査の受け手。項目・錨は呼び出しの順が描く順。 */
    public interface Visitor {
        /** 節の錨（描かない。姿勢・不透明度・グループを子孫へ渡す）。 */
        void anchor(WalkAnchor a);

        /**
         * 描く項目。{@code parent} は親の錨（無ければ null）、{@code mask} はマスク画像の項目（親の錨の箱のマスク用の描画先へ描く）。
         * {@code item} は呼び出しの間だけ有効（使い回す読み口。BX-208。持ち続けるなら自分の読み口へ写す: {@link OpItem#copyFrom}。BX-209F）。
         */
        void item(OpItem item, WalkAnchor parent, boolean mask);

        /**
         * 箱の子をたどる前（子の親の錨 {@code anchor} を渡した後。中身を 1 つの節にまとめたスクロールコンテナなら中身の節の錨、ほかは箱の錨）:
         * 子をたどる範囲（ビューポートの座標の矩形の列。{@link WalkBox#cullTo}）を返す。null なら受けた範囲のまま（既定）。錨が保つ層で中身を描く
         * フレームは層の描き直す範囲（窓の全部か、窓がずれて出た帯と中身の違い。BX-313F・BX-313K。BX-313K でスクロールの中身でない保つ層も）。
         */
        default float[] childCull(WalkAnchor anchor) { return null; }
    }

    /** 錨を後から組むかもしれない場所（箱の錨・中身の節）。 */
    interface AnchorSlot {
        WalkAnchor anchor();
    }

    /** 子の文脈: 子のクリップ・子の親の錨の ID と錨の場所（根なら null）。 */
    record Ctx(ClipRect clip, String parentId, AnchorSlot parentRef) { }

    private record ZEntry(WalkBox box, ClipRect clip, String parentId, AnchorSlot parentRef, boolean hoist) { }

    /** 中身を 1 つの節にまとめたスクロールコンテナの中身（スクロールの中身の保つ層の錨。BX-313F）。 */
    public static final class Content implements AnchorSlot {
        final WalkBox box;
        final HtmlNode node;
        final String id;
        final ClipRect clip;
        /** 中の sticky の箱（描く順）と、貼り付きの式の値（{@link WalkSupport#STICKY_WORDS} 語ずつ。{@link WalkSupport#stickyDyAt}）。 */
        final List<WalkBox> stickies;
        final float[] sticky;
        WalkAnchor anchor;
        String thumbVId, thumbHId;
        float kx, ky, fx0, fy0;
        /** つまみが動ける長さ（溝の長さ - つまみの長さ）。範囲を超えたスクロール量でも、つまみは溝の外へ出ない。 */
        float travelX, travelY;
        /** 今のスクロール量での移動: 中身の節と、縦・横のつまみの節（{@link #move}）。 */
        float dx, dy, thumbDy, thumbDx;

        Content(WalkBox box, String id, ClipRect clip, List<WalkBox> stickies, float[] sticky) {
            this.box = box;
            this.node = box.node;
            this.id = id;
            this.clip = clip;
            this.stickies = stickies;
            this.sticky = sticky;
        }

        @Override public WalkAnchor anchor() { return anchor; }

        /** コンテナの組み立てが組んだ節の錨 {@code a} が、中身かつまみの節なら、今のスクロール量での移動を足す。 */
        void move(WalkAnchor a) {
            if (a.item.idIs(id)) a.move(dx, dy);
            else if (a.item.idIs(thumbVId)) a.move(0f, thumbDy);
            else if (a.item.idIs(thumbHId)) a.move(thumbDx, 0f);
        }

        /** 中身の節の ID（保持した層の名前）。 */
        public String id() { return id; }

        /** スクロールするコンテナの節。 */
        public HtmlNode node() { return node; }

        /** 縦・横のつまみの節の ID（つまみが無ければ null）。 */
        public String thumbVId() { return thumbVId; }
        public String thumbHId() { return thumbHId; }

        /**
         * スクロール 1px あたりのつまみの移動量（横・縦）と、組んだときのつまみの位置の丸めの端数（位置 - round(位置)）。つまみの移動量を
         * {@code round(fx0 + kx * Δx)} にすると、組み直したときの整数の位置と同じになる（中身はスクロール 0 で組む）。
         */
        public float kx() { return kx; }
        public float ky() { return ky; }
        public float fx0() { return fx0; }
        public float fy0() { return fy0; }

        /** 中の sticky の箱（上の inset だけ）の数と、{@code i} 番目の節の ID。 */
        public int stickyCount() { return stickies.size(); }
        public String stickyId(int i) { return stickies.get(i).key(); }

        /** {@code i} 番目の sticky の箱に、中身と一緒に縦へ {@code dy} スクロールしたとき足す移動（貼り付きのずれの増減）。 */
        public float stickyExtraAt(int i, float dy) {
            return WalkSupport.stickyDyAt(sticky, i, dy) - sticky[i * WalkSupport.STICKY_WORDS + 6];
        }
    }

    private static final float[] NO_STICKY = new float[0];
    private static final ItemProps EMPTY_PROPS = new ItemProps();
    private static final int KIDS_ROOT = 0, KIDS_STACKING = 1, KIDS_PLAIN = 2, KIDS_BLOCKS = 3;
    /**
     * 中身を続けて描くスクロールコンテナ（{@link WalkSupport#flowsAsOne}）の子: 流れの段に続けて、重ねの文脈の位置指定の段へ出る子孫
     * （z-index が auto・0）もここで描く（重ねの文脈の位置指定の段では飛ばす。間に塗る箱が無いので絵は同じ。BX-313K）。
     */
    private static final int KIDS_FLOW = 4;

    private final AtomicInteger fragIds = new AtomicInteger();
    private final BoxItemPainter painter;
    private final OpList scratch = new OpList();
    private final ItemComposer composer = new ItemComposer();
    /** {@code background-clip: text} の箱の背景を切るマスクの文字（BX-323B ②。{@link #drawOwn} が箱ごとに組み立てへ渡す）。 */
    private final ClipTextMasks clipTextMasks;
    private int rootW, rootH;
    private float devicePixelRatio = 1f;

    // ---- 1 回の走査の間だけ使う ----
    private PropertyTrees dynamic;
    /** シーンが解いたキャンバスの背景（無ければ null。背景を譲った要素と、画像を自分の背景として描く根の要素の箱は {@link #drawCanvasBox}）。 */
    private CanvasBackground canvas;
    /** キャンバスの背景の画像を敷く範囲（画像が無ければ null）。 */
    private BoxDecorations.Rect canvasArea;
    private Set<HtmlNode> followedScrollers = Set.of();
    private final List<Content> contents = new ArrayList<>();
    /** 中身をまとめたコンテナの中の sticky の箱の層 → 箱の錨に足す縦の移動（{@link ItemComposer#stickyMoves}）。 */
    private final Map<SceneLayer, Float> stickyMoves = new IdentityHashMap<>();
    private Visitor out;
    /**
     * スクロールバーをまだ描いていない、重ねの文脈のスクロールコンテナの箱と、そのクリップ、スクロールバーより上に描く最初の子（{@link #barsBeforeEscaper}。
     * 無ければ null）。
     */
    private WalkBox barsOf;
    private ClipRect barsClip;
    private SceneLayer barsBefore;

    public SceneTraversal(int rootW, int rootH, Map<String, Keyframes> keyframes) {
        this.rootW = rootW;
        this.rootH = rootH;
        this.painter = new BoxItemPainter(rootW, rootH, keyframes != null ? keyframes : Map.of(), fragIds);
        this.clipTextMasks = new ClipTextMasks(painter, fragIds);
        this.composer.stickyMoves = stickyMoves;
    }

    public void setDevicePixelRatio(float dpr) { this.devicePixelRatio = dpr; }

    public void setViewport(int rootW, int rootH) {
        this.rootW = rootW;
        this.rootH = rootH;
        this.painter.setViewport(rootW, rootH);
    }

    /** 直近の走査で中身を 1 つの節にまとめたスクロールコンテナ（描く順）。 */
    public List<Content> contents() {
        return List.copyOf(contents);
    }

    /**
     * シーン {@code scene} を動的な値 {@code dynamicState} で描く順にたどり、{@code v} へ渡す。{@code cull} は描く範囲（ビューポートの座標の
     * minX・minY・maxX・maxY を 1 組以上。null なら全部）で、どの組にもかからないチャンクはたどらない。
     */
    public void walk(DisplayScene scene, PropertyTrees dynamicState, float[] cull, Visitor v) {
        walk(scene, dynamicState, cull, v, WalkMotion.NONE);
    }

    /**
     * スクロールの窓の外の組んでいないチャンク（BX-271）も、その場で組んでたどるか（既定は偽: 描く範囲だけ）。文書の全部の項目を読む読み手
     * （テストの道具が増分と最初から組んだシーンを項目で比べる）が使う。組んだ層は記憶しない。
     */
    public SceneTraversal readUnbuilt(boolean on) {
        this.readUnbuilt = on;
        return this;
    }

    private boolean readUnbuilt;
    /** 中身を 1 つの節にまとめたビューポート（文書の根の箱。無ければ null。1 回の走査の間だけ）。 */
    private WalkBox viewport;

    /**
     * {@link #walk(DisplayScene, PropertyTrees, float[], Visitor)} の、補間でカリングから外す範囲 {@code motion} を渡す版（BX-236。
     * 走査器が前に描いたシーンと動いている節から作る）。
     */
    void walk(DisplayScene scene, PropertyTrees dynamicState, float[] cull, Visitor v, WalkMotion motion) {
        this.dynamic = dynamicState != null ? dynamicState : PropertyTrees.of(null, rootW, rootH);
        this.painter.decor.setDevicePixelRatio(devicePixelRatio);
        this.fragIds.set(0);
        this.contents.clear();
        this.stickyMoves.clear();
        this.followedScrollers = SceneAnchorFollow.followedScrollers(scene);
        this.canvas = null;
        this.out = v;
        this.composer.beginWalk();
        this.composer.out = v;
        WalkBox top = WalkBox.root(scene.root, this.dynamic, cull, motion, readUnbuilt);
        try {
            if (top.def.role() == ElementRole.DOCUMENT) {
                canvas = scene.canvas;
                if (canvas != null) drawCanvas(top);
                Ctx cc = enterChildren(top, null, null, null);
                if (top.content != null) { // ビューポートの中身の節（キャンバスの上。BX-356 ④）
                    viewport = top;
                    contentNode(top);
                }
                kids(top, cc, KIDS_ROOT);
                // ビューポートのスクロールバーは全ての中身の上（BX-356。ホストが消せば描かない）
                if (top.layer.wantsScrollbars() && scene.viewportScrollbars) drawScrollbars(top, null);
            } else if (top.def.role() == ElementRole.SCENE_PANEL) { // 3D の板の絵: 板を重ねの文脈として描く（BX-213J）
                emitStacking(top, null, null, null);
            } else if (isVisible(top)) {
                boolean paintsValue = top.def.paintsValue();
                Ctx cc = paintsValue ? null : enterChildren(top, null, null, null);
                if (top.layer.hasNode()) drawOwn(top, null, null, null, null);
                if (!paintsValue) {
                    kids(top, cc, KIDS_ROOT);
                    if (top.layer.wantsScrollbars()) drawScrollbars(top, null);
                }
            }
        } finally {
            this.out = null;
            this.composer.out = null;
            this.composer.release();
            this.canvas = null;
            this.canvasArea = null;
            this.followedScrollers = Set.of();
            this.stickyMoves.clear();
            this.viewport = null;
        }
    }

    // ---- 段 ----

    /**
     * 箱 {@code box} の子を描く段（{@code mode}）。子の親の錨（中身をまとめたコンテナは中身の節の錨、ほかは箱の錨）があれば、子をたどる範囲を
     * 受け手に聞く（BX-313F。BX-313K で箱の錨も: 保つ層の中身は層の描き直す範囲でたどる）。
     */
    private void kids(WalkBox box, Ctx cc, int mode) {
        Content c = box.content;
        WalkAnchor a = c != null ? c.anchor : box.anchor();
        if (a != null) {
            float[] cull = out.childCull(a);
            if (cull != null) box.cullTo(cull); // 保つ層の窓（後のフレームがずらして使う画素を全部描く）か描き直す範囲
        }
        runKids(box, cc, mode);
    }

    private void runKids(WalkBox box, Ctx cc, int mode) {
        if (mode == KIDS_ROOT) {
            emitZPass(box, cc, SceneLayer.LAYER_NEG);
            emitBlocksPass(box, cc);
            emitFloatsPass(box, cc);
            emitInlinesPass(box, cc);
            emitPos0Pass(box, cc);
            emitZPass(box, cc, SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST);
            emitAfterPass(box, cc);
            return;
        }
        int k = box.layer.children.propagatedLayers;
        if (mode == KIDS_BLOCKS) {
            if ((k & SceneLayer.LAYER_BLOCK) != 0 || box.layer.tableBorders() != null) emitBlocksPass(box, cc); // 重ねた枠線は表が描く
            return;
        }
        if (mode == KIDS_STACKING && (k & SceneLayer.LAYER_NEG) != 0) emitZPass(box, cc, SceneLayer.LAYER_NEG);
        if ((k & SceneLayer.LAYER_BLOCK) != 0 || box.layer.tableBorders() != null) emitBlocksPass(box, cc); // 重ねた枠線は表が描く
        if ((k & SceneLayer.LAYER_FLOAT) != 0) emitFloatsPass(box, cc);
        if ((k & SceneLayer.LAYER_INLINE) != 0) emitInlinesPass(box, cc);
        if (mode == KIDS_STACKING || mode == KIDS_FLOW) {
            if ((k & SceneLayer.LAYER_POS0) != 0) emitPos0Pass(box, cc);
            if ((k & SceneLayer.LAYER_POSZ) != 0) emitZPass(box, cc, SceneLayer.LAYER_POSZ);
        }
        if ((k & SceneLayer.LAYER_AFTER) != 0) emitAfterPass(box, cc);
    }

    private void emitStacking(WalkBox box, ClipRect clip, String parentId, AnchorSlot pref) {
        boolean hasNode = box.layer.hasNode(); // 効果は自分を描くかに依らず、節を出す箱が掛ける（BX-313G）
        LayerSpec spec = hasNode ? layerOf(box) : null;
        if (box.maskedOut) return; // マスクが何も通さない
        boolean paintsValue = box.def.paintsValue();
        Ctx cc = paintsValue ? null : enterChildren(box, clip, parentId, pref);
        if (hasNode) drawOwn(box, clip, parentId, pref, spec);
        if (!paintsValue) {
            WalkBox outerBars = barsOf;
            ClipRect outerClip = barsClip;
            SceneLayer outerBefore = barsBefore;
            barsOf = box.layer.wantsScrollbars() ? box : null;
            barsClip = clip;
            barsBefore = barsOf != null ? ScrollbarOrder.firstEscaper(box.layer) : null;
            kids(box, cc, KIDS_STACKING);
            if (barsOf == box) drawScrollbars(box, clip);
            barsOf = outerBars;
            barsClip = outerClip;
            barsBefore = outerBefore;
        }
        if (spec != null && spec.masked()) { // マスクの項目は箱の錨の子で、層の中身ではなくマスク用の描画先に描く
            composer.mask = true;
            try {
                composer.composeLayer(box.layer.maskOps(), box, null, null, null, null, null);
            } finally {
                composer.mask = false;
            }
        }
    }

    /**
     * 箱 {@code box} の層の指定（効果・マスク。1 度だけ求める）。マスクの命令は層が持つ（{@link SceneLayer#maskOps}。BX-399C: 以前は走査のたびに
     * スタイルから作った）。描く命令が無ければ、どの層も透明な黒（読めない・読み込み中の画像、
     * {@code <mask>} でない参照。CSS Masking 1 §7.1）なので、箱と子孫を描かない（{@link WalkBox#maskedOut}。以前はマスクを外して素のまま描いた。
     * BX-323B ②）。
     */
    private LayerSpec layerOf(WalkBox box) {
        if (box.specDone) return box.spec;
        box.specDone = true;
        LayerSpec spec = WalkSupport.layerSpecFor(box);
        if (spec != null && spec.wantsMask()) {
            box.maskedOut = box.layer.maskOps() == null;
            spec = spec.withMask(!box.maskedOut);
        }
        box.spec = spec;
        return spec;
    }

    private void emitPlain(WalkBox box, ClipRect clip, String parentId, AnchorSlot pref) {
        boolean paintsValue = box.def.paintsValue();
        Ctx cc = paintsValue ? null : enterChildren(box, clip, parentId, pref);
        if (box.layer.hasNode()) drawOwn(box, clip, parentId, pref, null);
        if (!paintsValue) {
            kids(box, cc, KIDS_PLAIN);
            if (box.layer.wantsScrollbars()) drawScrollbars(box, clip);
        }
    }

    private void emitZPass(WalkBox rootBox, Ctx cc, int mask) {
        List<ZEntry> entries = new ArrayList<>();
        collectZPass(rootBox, cc.clip(), cc.parentId(), cc.parentRef(), mask, entries);
        if (entries.isEmpty()) return;
        entries.sort((a, b) -> SceneLayer.compareStackOrder(a.box.layer, b.box.layer)); // 当たり判定と同じ順（BX-313A）
        for (ZEntry e : entries) {
            barsBeforeEscaper(rootBox, e.box);
            if (e.hoist && e.box.layer.backdrop() != null) drawBackdrop(e);
            emitStacking(e.box, e.clip, e.parentId, e.parentRef);
        }
    }

    /**
     * {@code ::backdrop} を箱の錨より先に描く。項目の親は箱の錨なので、箱の錨を先に組む（{@link ItemComposer#composeAnchor}。描くときは同じ錨を使う。
     * 以前は列を組み終えてから錨の位置を引いていた）。
     */
    private void drawBackdrop(ZEntry e) {
        WalkBox box = e.box;
        if (box.anchor() == null && box.layer.hasNode() && !box.layer.ops().isEmpty()) {
            composer.composeAnchor(box.layer.ops(), box, WalkSupport.originNodeBox(e.parentRef), e.clip, e.parentId,
                    e.parentRef, layerOf(box));
        }
        scratch.beginLocal(box.x(), box.y());
        painter.drawBackdrop(scratch, box.layer, WalkSupport.boxHasOwnNode(box));
        composer.composeLocal(scratch, null, null, null, null, box, null, null);
    }

    private void collectZPass(WalkBox container, ClipRect clip, String parentId, AnchorSlot pref, int mask, List<ZEntry> outEntries) {
        for (WalkBox child : container.paintChildren()) {
            int prop = child.layer.propagatedLayers();
            if ((prop & mask) == 0 || !isVisible(child)) continue;
            ClipRect cClip = WalkSupport.clipForChild(child, clip);
            if (child.layer.stackingKind() == StackingKind.STACKING) {
                boolean topLayer = child.layer.isTopLayer();
                int z = child.layer.zIndex();
                boolean matches = topLayer ? (mask & SceneLayer.LAYER_HOIST) != 0
                        : z < 0 ? (mask & SceneLayer.LAYER_NEG) != 0
                        : z > 0 && (mask & SceneLayer.LAYER_POSZ) != 0;
                boolean pin = outsideContent(container, child);
                if (matches) outEntries.add(new ZEntry(child, cClip, pin ? null : parentId, pin ? null : pref, topLayer));
                if ((mask & SceneLayer.LAYER_HOIST) != 0 && !child.def.paintsValue()
                        && (child.layer.children.propagatedLayers & SceneLayer.LAYER_HOIST) != 0) {
                    Ctx cc = enterChildren(child, cClip, parentId, pref);
                    collectZPass(child, cc.clip(), cc.parentId(), cc.parentRef(), SceneLayer.LAYER_HOIST, outEntries);
                }
            } else if (!child.def.paintsValue()) {
                Ctx cc = (mask & SceneLayer.LAYER_NEG) != 0 ? inlineAware(child, cClip, parentId, pref, true) : enterChildren(child, cClip, parentId, pref);
                collectZPass(child, cc.clip(), cc.parentId(), cc.parentRef(), mask, outEntries);
            }
        }
    }

    private void emitBlocksPass(WalkBox container, Ctx ctx) {
        for (WalkBox child : container.paintChildren()) {
            if ((child.layer.propagatedLayers() & SceneLayer.LAYER_BLOCK) == 0 || !isVisible(child)) continue;
            ClipRect cClip = WalkSupport.clipForChild(child, ctx.clip());
            StackingKind k = child.layer.stackingKind();
            if (k == StackingKind.BLOCK) {
                boolean paintsValue = child.def.paintsValue();
                Ctx cc = paintsValue ? null : enterChildren(child, cClip, ctx.parentId(), ctx.parentRef());
                if (child.layer.hasNode()) drawOwn(child, cClip, ctx.parentId(), ctx.parentRef(), null);
                if (!paintsValue) kids(child, cc, WalkSupport.flowsAsOne(child) ? KIDS_FLOW : KIDS_BLOCKS); // 中身を続けて描く（BX-313K）
            } else if (k == StackingKind.INLINE && !child.def.paintsValue()
                    && (child.layer.children.propagatedLayers & SceneLayer.LAYER_BLOCK) != 0) {
                emitBlocksPass(child, inlineAware(child, cClip, ctx.parentId(), ctx.parentRef(), false));
            }
        }
        if (WalkSupport.tableBorderOps(scratch, container, ctx.clip(), dynamic.scroll)) composer.composeFinal(scratch, container); // 重ねた枠線はセルの背景の後（BX-310 ④）
    }

    private void emitFloatsPass(WalkBox container, Ctx ctx) {
        for (WalkBox child : container.paintChildren()) {
            if ((child.layer.propagatedLayers() & SceneLayer.LAYER_FLOAT) == 0 || !isVisible(child)) continue;
            ClipRect cClip = WalkSupport.clipForChild(child, ctx.clip());
            StackingKind k = child.layer.stackingKind();
            if (k == StackingKind.FLOAT) {
                emitPlain(child, cClip, ctx.parentId(), ctx.parentRef());
            } else if ((k == StackingKind.BLOCK || k == StackingKind.INLINE) && !child.def.paintsValue() && !WalkSupport.flowsAsOne(child)) {
                emitFloatsPass(child, inlineAware(child, cClip, ctx.parentId(), ctx.parentRef(), false));
            }
        }
    }

    private void emitInlinesPass(WalkBox container, Ctx ctx) {
        for (WalkBox child : container.paintChildren()) {
            if ((child.layer.propagatedLayers() & SceneLayer.LAYER_INLINE) == 0 || !isVisible(child)) continue;
            ClipRect cClip = WalkSupport.clipForChild(child, ctx.clip());
            StackingKind k = child.layer.stackingKind();
            if (k == StackingKind.ATOMIC) {
                emitPlain(child, cClip, ctx.parentId(), ctx.parentRef());
            } else if (k == StackingKind.INLINE) {
                boolean paintsValue = child.def.paintsValue();
                Ctx cc = paintsValue ? null : enterChildren(child, cClip, ctx.parentId(), ctx.parentRef());
                if (child.layer.hasNode()) drawOwn(child, cClip, ctx.parentId(), ctx.parentRef(), null);
                if (!paintsValue && (child.layer.children.propagatedLayers & SceneLayer.LAYER_INLINE) != 0) emitInlinesPass(child, cc);
            } else if (k == StackingKind.BLOCK && !child.def.paintsValue() && !WalkSupport.flowsAsOne(child)) {
                emitInlinesPass(child, enterChildren(child, cClip, ctx.parentId(), ctx.parentRef()));
            }
        }
    }

    private void emitPos0Pass(WalkBox container, Ctx ctx) {
        for (WalkBox child : container.paintChildren()) {
            if ((child.layer.propagatedLayers() & SceneLayer.LAYER_POS0) == 0 || !isVisible(child)) continue;
            ClipRect cClip = WalkSupport.clipForChild(child, ctx.clip());
            StackingKind k = child.layer.stackingKind();
            barsBeforeEscaper(container, child);
            if (k == StackingKind.STACKING) {
                boolean pin = outsideContent(container, child);
                if (!child.layer.isTopLayer() && child.layer.zIndex() == 0) emitStacking(child, cClip, pin ? null : ctx.parentId(), pin ? null : ctx.parentRef());
            } else if (k == StackingKind.POSITIONED) {
                emitPlain(child, cClip, ctx.parentId(), ctx.parentRef());
                if (!child.def.paintsValue() && (child.layer.children.propagatedLayers & SceneLayer.LAYER_POS0) != 0) {
                    emitPos0Pass(child, enterChildren(child, cClip, ctx.parentId(), ctx.parentRef()));
                }
            } else if (!child.def.paintsValue() && !WalkSupport.flowsAsOne(child)) { // 中身を続けて描くコンテナは中身と一緒に描いた
                emitPos0Pass(child, enterChildren(child, cClip, ctx.parentId(), ctx.parentRef()));
            }
        }
    }

    private void emitAfterPass(WalkBox container, Ctx ctx) {
        for (WalkBox child : container.paintChildren()) {
            if ((child.layer.propagatedLayers() & SceneLayer.LAYER_AFTER) == 0 || !isVisible(child)) continue;
            ClipRect cClip = WalkSupport.clipForChild(child, ctx.clip());
            StackingKind k = child.layer.stackingKind();
            if ((k == StackingKind.BLOCK || k == StackingKind.INLINE) && !child.def.paintsValue()) {
                Ctx cc = enterChildren(child, cClip, ctx.parentId(), ctx.parentRef());
                if ((child.layer.children.propagatedLayers & SceneLayer.LAYER_AFTER) != 0) emitAfterPass(child, cc);
                if (child.layer.wantsScrollbars()) drawScrollbars(child, cClip);
            }
        }
    }

    private boolean isVisible(WalkBox box) {
        SceneLayer l = box.layer;
        if (l.displayNone() || l.def().role() == ElementRole.OPTION) return false;
        return !l.contentVisibilityAuto() || dynamic.scroll.nearViewport(box.x(), box.y(), box.w(), box.h());
    }

    /**
     * キャンバスの背景: 色（背景を譲った要素の色。無ければ既定）と、背景の画像の層（CSS Backgrounds 3 §2.11.1。根の要素の箱を基準に、キャンバスの
     * うち見えている所〔ビューポート〕だけに敷く。文書の長さに比例させない。文書のスクロールは全面を描き直す。BX-323B ②）。根の要素が合成の効果を
     * 持つなら、画像は根のグループの中に根の要素が描く（{@link CanvasBackground#insideRootGroup}）。
     */
    private void drawCanvas(WalkBox top) {
        SceneLayer source = canvas.source;
        float canvasW = Math.max(top.w(), rootW), canvasH = Math.max(top.h(), rootH);
        OpList bg = new OpList();
        bg.beginFinal();
        if (canvas.color != 0x00000000) {
            long key = source.paintHandle() > 0
                    ? PaintKeys.keyOf(source.paintHandle(), io.github.bulixengine.core.l4_paint.paint_item.PaintParts.CANVAS_BG)
                    : PaintKeys.keyOf(io.github.bulixengine.core.l4_paint.paint_item.PaintParts.CANVAS_BG_ID);
            PaintSupport.addElement(bg, ElementType.RECT, top.x(), top.y(), canvasW, canvasH, "", 0, canvas.color, EMPTY_PROPS,
                    0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, RenderMeta.EMPTY, key);
        }
        if (canvas.images) {
            float cx0 = Math.max(top.x(), 0f), cy0 = Math.max(top.y(), 0f);
            canvasArea = new BoxDecorations.Rect(cx0, cy0, Math.max(0f, Math.min(top.x() + canvasW, rootW) - cx0),
                    Math.max(0f, Math.min(top.y() + canvasH, rootH) - cy0));
            WalkBox root = canvas.insideRootGroup() ? null : top.placedChild(canvas.root != null ? canvas.root : source);
            if (root != null) painter.drawCanvasImages(bg, canvas.sourceBox(), canvas.rootBox(), root.x(), root.y(), canvasArea);
        }
        if (bg.size() > 0) composer.composeFinal(bg, null);
    }

    // ---- 箱自身・子の文脈 ----

    private void drawOwn(WalkBox box, ClipRect clip, String parentId, AnchorSlot pref, LayerSpec spec) {
        WalkBox origin = WalkSupport.originNodeBox(pref);
        // background-clip: text の背景は、組み立てが背景の項目の並びの直後にマスクの文字を差し込む（BX-323B ②）
        if (box.layer.clipsBackgroundToText()) composer.clipText = clipTextMasks.begin(box, origin, out);
        try {
            // 層に記憶した命令に、今の位置・クリップ・親の錨・祖先の文字色を足す
            if (canvas == null || !drawCanvasBox(box, origin, clip, parentId, pref, spec)) {
                composer.composeLayer(box.layer.ops(), box, origin, clip, parentId, pref, spec);
            }
        } finally {
            if (composer.clipText != null) {
                composer.clipText = null;
                clipTextMasks.end();
            }
        }
        if (box.content != null) contentNode(box);
    }

    /**
     * 背景をキャンバスに譲った要素（自分の箱に背景を描かない）と、キャンバスの画像を根のグループの中に描く根の要素の箱: 命令がキャンバスの大きさと
     * 譲る先に依るので、層の命令でなく走査のたびに作る。そのどちらでもない箱は偽で、何も描かない。
     */
    private boolean drawCanvasBox(WalkBox box, WalkBox origin, ClipRect clip, String parentId, AnchorSlot pref, LayerSpec spec) {
        boolean source = box.layer == canvas.source, host = canvas.insideRootGroup() && box.layer == canvas.root;
        if (!source && !host) return false;
        scratch.beginLocal(box.x(), box.y());
        fragIds.set(0);
        painter.canvasImages(host ? canvas.sourceBox() : null, canvasArea);
        painter.drawBox(scratch, source ? canvas.sourceBox() : canvas.rootBox(), box.x(), box.y(), box.originX(), box.originY(),
                null, null, origin != null, WalkSupport.boxHasOwnNode(box), source);
        painter.canvasImages(null, null);
        composer.composeLocal(scratch, origin, clip, parentId, pref, box, spec, box);
        return true;
    }

    /** 中身の節: 中身はスクロール 0 で組んだので、今のスクロール量だけ戻す。 */
    private void contentNode(WalkBox box) {
        Content content = box.content;
        WalkSupport.contentNodeOps(scratch, box, content.clip);
        content.dx = -box.actualScrollX();
        content.dy = -box.actualScrollY();
        try {
            composer.composeFinal(scratch, box);
        } finally {
            scratch.beginFinal();
        }
        content.anchor = composer.lastNode(content.id);
    }

    /**
     * ビューポートの中身を 1 つの節にまとめた走査で、ビューポートに留まる層（根の子と、深い位置に基準を付けて置いた fixed の層。{@link ViewportContent#pinned}）は
     * 中身の節の外（根の段）に描く（BX-356 ④。描く順で中身の後に続けて描かれることは層割りの判定が見た）。
     */
    private boolean outsideContent(WalkBox container, WalkBox child) {
        return viewport != null && ViewportContent.pinned(viewport.layer, container.layer, child.layer);
    }

    /**
     * 箱 {@code box} の子の文脈（1 度だけ作る）。スクロールコンテナが中身を 1 つの節にまとめられるなら、中身をスクロール 0 で組むと決め（決めるときは
     * 子をスクロール 0 の位置で見る）、子の親の錨を中身の節にする。まとめられなければ今のスクロール量で組む。
     */
    private Ctx enterChildren(WalkBox box, ClipRect clip, String parentId, AnchorSlot pref) {
        if (box.childCtx != null) return box.childCtx;
        ClipRect childClip = WalkSupport.computeChildClipRect(box, clip);
        // 子の親の錨は、自分の錨を出す箱だけ（匿名・大きさ 0 の箱は錨を出さないので、親の錨を素通しする。座標の原点も同じ規則）
        boolean root = box.def.role() == ElementRole.DOCUMENT, own = WalkSupport.boxHasOwnNode(box);
        String childParent = root ? null : own ? box.key() : parentId;
        AnchorSlot childRef = root ? null : own ? box : pref;
        if (WalkSupport.mayScrollAsOneNode(box, followedScrollers)) {
            box.setUnscrolled(true);
            List<WalkBox> stickyBoxes = new ArrayList<>(0);
            // ビューポートは子孫を見る判定も値で済ませた（sticky を持たない。WalkSupport#mayScrollAsOneNode）
            float[] sticky = root ? NO_STICKY : WalkSupport.scrollsAsOneNode(box, followedScrollers, stickyBoxes);
            if (sticky == null) {
                box.setUnscrolled(false);
            } else {
                Content content = new Content(box, box.scrollContentKey(), childClip, stickyBoxes, sticky);
                box.content = content;
                contents.add(content);
                float dy = box.actualScrollY();
                for (int i = 0; i < stickyBoxes.size(); i++) stickyMoves.put(stickyBoxes.get(i).layer, content.stickyExtraAt(i, dy));
                childParent = content.id;
                childRef = content;
            }
        }
        box.childCtx = new Ctx(childClip, childParent, childRef);
        return box.childCtx;
    }

    /**
     * 箱 {@code box} を描く前の段の子の文脈: クリップは箱の子のまま、親の錨は外側を素通し（箱の錨は後の段で出る）。インラインの箱の中のブロック・float
     * （CSS 2.1 付録 E。BX-309 ⑥）と、負の z-index の段の全ての箱（{@code blocksToo}。BX-313C ②）。スクロールをまとめた中身の錨はそのまま。
     */
    private Ctx inlineAware(WalkBox box, ClipRect clip, String parentId, AnchorSlot pref, boolean blocksToo) {
        Ctx own = enterChildren(box, clip, parentId, pref);
        return (box.layer.stackingKind() == StackingKind.INLINE ? own.parentRef() != pref : blocksToo && own.parentRef() == box)
                ? new Ctx(own.clip(), parentId, pref) : own;
    }

    /**
     * 重ねの文脈のスクロールコンテナ {@code container} のスクロールバーを、包含ブロックが外にある最初の流れの外の子（{@link ScrollbarOrder#firstEscaper}。
     * 当たり判定と同じ値。BX-313D）より先に描く（BX-313C ②。Chrome と同じく、含む子孫の後・外へ逃げる子の前。逃げる子はスクロールバーの上）。
     */
    private void barsBeforeEscaper(WalkBox container, WalkBox child) {
        if (barsOf != container || child.layer != barsBefore) return;
        barsOf = null;
        drawScrollbars(container, barsClip);
    }

    private void drawScrollbars(WalkBox box, ClipRect clip) {
        Content content = box.content;
        try {
            if (!WalkSupport.scrollbarOps(scratch, box, clip, content)) return;
            if (content != null) { // つまみは組んだときと同じ整数の位置へ（小数のまま動かすと角の縁の画素が組み直しと違う）
                float dx = box.actualScrollX(), dy = box.actualScrollY();
                content.thumbDy = Math.round(content.fy0 + Math.clamp(content.ky * dy, 0f, content.travelY));
                content.thumbDx = Math.round(content.fx0 + Math.clamp(content.kx * dx, 0f, content.travelX));
            }
            composer.composeFinal(scratch, box);
        } finally {
            scratch.beginFinal();
        }
    }
}
