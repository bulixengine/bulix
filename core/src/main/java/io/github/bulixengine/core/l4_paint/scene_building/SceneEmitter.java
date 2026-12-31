package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;
import io.github.bulixengine.core.l3_layout.table_layout.ScrollableOverflow;
import io.github.bulixengine.core.l3_layout.table_layout.TableBorders;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollPositions;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.CollapsedBorders;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.LayerSource;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofRoute;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayerProps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneNodes;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.SceneWindow;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneWindows;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.UnbuiltSource;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code (LayoutFragment, 最新の BoxNode)} から不変の {@link DisplayScene} を直接作る（BX-196。計画書 §2.1-3 / §3.4）。
 *
 * <p><b>記憶は 1 層だけ</b>: 鍵は {@link SceneLayer} の {@code (LayoutFragment ==, 最新の BoxNode ==)} と、
 * {@link SceneChunk} の {@code FlowChunk ==}（配下の {@code BoxNode} が最新の木で分岐していないとき）だけ。
 * 描く文脈（絶対位置・クリップ・親 ID）・純粋性述語・台帳の祖先照合・部品除外一覧は持たない。</p>
 *
 * <p><b>見える範囲だけ組む</b>（BX-271。計画書 §1.12 決定 BI）: スクロールコンテナは今のスクロール量で窓を決め、一様な流れのチャンクのうち窓の外の
 * ものは組まない（{@link SceneChunk#isUnbuilt}。規則は {@link SceneWindows}）。窓は層の入力の一部で、組んでいないチャンクを下に持つ層は
 * 受けた窓が同じときだけ使い回す。</p>
 */
public final class SceneEmitter {
    /**
     * 1 つの塊で並ぶ流れ（レイアウトが 1 つの {@code FlowChunk} に置く flex・grid・表。使い回さない）を、子がこの数を超えたら {@link #SPLIT} 個ずつの
     * チャンクに分ける（BX-236。チャンクの包含矩形でカリングと当たり判定の絞り込みが効く。以前は 3,000 枚のカードが 1 つのチャンクだった）。
     */
    private static final int SPLIT_OVER = 64, SPLIT = 32;
    /**
     * 層の描画命令（{@link SceneLayer#ops}）を作る口（BX-190）。描画のパッケージが実装し、{@code V3Frame} が渡す
     * （scene のパッケージは描画のパッケージに依存しない）。層を新しく作ったときだけ呼ぶので、命令は層とともに記憶される。
     */
    public interface OpsSource {
        /** 箱 {@code box} の命令を、行に置かれた断片 {@code runs} を写して作る。 */
        DrawOps ops(BoxPaint box, int viewportW, int viewportH);

        /** 箱 {@code box} の {@code mask-image} の命令（箱からの座標。描くものが無ければ空）。 */
        DrawOps mask(BoxPaint box);

        /** 箱 {@code box} が宣言した、文字色を動かすキーフレーム（無ければ {@link AnimationSpec#NONE}）。子孫の文字が継ぐ。 */
        AnimationSpec textColorAnimation(BoxPaint box);
    }

    private final LayoutSession session;
    private final LayerMaker layers = new LayerMaker();
    private DisplayScene prevScene;
    private boolean viewportScrollbars = true;
    private int prevVw = -1, prevVh = -1;
    /** 組んでいないチャンクを読み手が組む文脈（命令の口とビューポートが同じなら前の値）。 */
    private Unbuilt unbuiltSource;

    // ---- 1 回の構築の間だけ使う作業領域 ----
    private final LatestBoxes latestBoxes = new LatestBoxes();
    /** 流れの外の層を描く順の親へ通す作業領域（BX-313 ①）。 */
    private final OofRouter router = new OofRouter();
    private final OofHosting oofHosting = new OofHosting(this, router, latestBoxes);
    private final Map<LayoutFragment, ScrollableOverflow.Reach> overflow = new IdentityHashMap<>();
    private int vw, vh;
    private ScrollPositions scroll = ScrollOffsets.EMPTY;
    /** 窓を掛けるか（読み手のために組んでいないチャンクを組むときは掛けない）・窓が帯の半分より動いたフレームか（{@link SceneWindows#stale}）。 */
    private boolean windows = true, refresh;
    private int builtLayers, reusedLayers, reusedChunks;

    public SceneEmitter(LayoutSession session) {
        this.session = session;
    }

    public DisplayScene scene() {
        return prevScene;
    }

    /** 層の描画命令を作る口を渡す。前回のシーン（命令の無い層）は捨てる。 */
    public void opsSource(OpsSource source) {
        layers.source(source);
        invalidate();
    }

    /** ビューポートのスクロールバーを描くか（{@link DisplayScene#viewportScrollbars}。変えれば次の {@link #emit} が新しいシーンを返す）。 */
    public void viewportScrollbars(boolean on) {
        viewportScrollbars = on;
    }

    /** 前回のシーンを捨て、次の {@link #emit} で全部の層を作り直す（描画命令が装置の画素比などに依るとき）。 */
    public void invalidate() {
        prevScene = null;
        prevVw = prevVh = -1;
    }

    /** 層を作る口（行の箱の下書きを層にする {@link SceneInlineBuilder} も使う）。 */
    LayerMaker layers() { return layers; }

    public int builtLayers() { return builtLayers; }
    public int reusedLayers() { return reusedLayers; }
    public int reusedChunks() { return reusedChunks; }

    /** 直近の組み立てで、道の上の重ねの文脈に届かず包含ブロックに置いた流れの外の層の数（{@link OofRouter#misses}。0 が正しい）。 */
    public int routeMisses() { return router.misses(); }

    /** 直近の組み立てで、流れの外の層を振り分け・差し込むために比べた回数（BX-313B。子と項の数に比例する）。 */
    public long routeVisits() { return router.visits(); }

    /** 直近の組み立てで、流れの外の層の項の列と表に確保した要素の枠の数（BX-313B。項の数に比例する）。 */
    public long routeSlots() { return router.slots(); }

    void countBuilt() {
        builtLayers++;
    }

    /**
     * 前回のシーンとビューポートから、増分で {@link DisplayScene} を組み立てる。{@code scroll} は今のスクロール量（スクロールコンテナの窓を決める。
     * シーンの座標はスクロール 0 のまま）。
     */
    public DisplayScene emit(LayoutFragment rootFrag, BoxNode latestRoot, int viewportW, int viewportH, ScrollPositions scroll) {
        builtLayers = reusedLayers = reusedChunks = 0;
        layers.viewport(this.vw = viewportW, this.vh = viewportH);
        this.scroll = scroll != null ? scroll : ScrollOffsets.EMPTY;
        router.begin();
        try {
            latestBoxes.pair(latestRoot.layout, latestRoot);
            PrevLayers prev = prevScene != null && prevVw == viewportW && prevVh == viewportH ? PrevLayers.ofRoot(prevScene.root) : null;
            refresh = prev != null && SceneWindows.stale(prevScene, this.scroll);
            SceneLayer root = buildBlock(rootFrag, 0f, 0f, prev, false, false, true, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
            if (prevScene != null && root == prevScene.root && prevVw == viewportW && prevVh == viewportH
                    && prevScene.viewportScrollbars == viewportScrollbars) {
                return prevScene;
            }
            prevScene = new DisplayScene(root, viewportScrollbars);
            prevVw = viewportW;
            prevVh = viewportH;
            return prevScene;
        } finally {
            latestBoxes.clear();
            overflow.clear();
            router.reset();
            refresh = false;
        }
    }

    /**
     * 組んでいないチャンク {@code c} の層を、入力（断片の並びと子ごとの最新の箱）から窓を掛けずに組む（読み手のため。{@link Unbuilt#build} が
     * 新しく作った組み立て器で呼ぶ）。
     */
    SceneLayer[] materialize(SceneChunk c, int viewportW, int viewportH) {
        FlowChunk fc = c.input;
        layers.viewport(this.vw = viewportW, this.vh = viewportH);
        this.windows = false;
        router.begin();
        try {
            for (int i = 0; i < fc.frags.length; i++) latestBoxes.pair(fc.frags[i].box, c.latest[i]);
            SceneLayer[] out = new SceneLayer[fc.frags.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = buildBlock(fc.frags[i], fc.x[i], fc.y[i], null, c.flexGrid, c.blocksFloat, false,
                        Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
            }
            return out;
        } finally {
            latestBoxes.clear();
            overflow.clear();
            router.reset();
        }
    }

    /**
     * {@link UnbuiltSource} の実体: 1 つのシーンを組んだ値（書体の会話・命令の口・ビューポート）の写し。組むたびに新しい組み立て器を作るので、
     * シーンを組む側の作業領域を共有しない。
     */
    private record Unbuilt(LayoutSession session, OpsSource ops, int vw, int vh) implements UnbuiltSource {
        /** 同じ文脈（命令の口とビューポート）か。組み立て器は同じなら前の値を渡す。 */
        boolean same(OpsSource o, int w, int h) {
            return ops == o && vw == w && vh == h;
        }

        @Override
        public SceneLayer[] build(SceneChunk c, boolean withOps) {
            SceneEmitter e = new SceneEmitter(session);
            if (withOps && ops != null) e.opsSource(ops);
            return e.materialize(c, vw, vh);
        }
    }

    private UnbuiltSource unbuiltSource() {
        if (unbuiltSource == null || !unbuiltSource.same(layers.source(), vw, vh)) {
            unbuiltSource = new Unbuilt(session, layers.source(), vw, vh);
        }
        return unbuiltSource;
    }

    /**
     * 断片 {@code f} の層。前回の層は鍵 {@code (断片 ==, 最新の箱 ==)} で使い回す（§2.3 L4a）。親の文脈（flex・grid の子か・浮動を止める親か）は
     * 親の {@code display} だけで決まり、子を引く口 {@code prev}（{@link PrevLayers}）は親の {@code display} が前回と同じときだけ渡すので、鍵が当たった層の文脈は同じ
     * （根の断片は根でしか当たらない。BX-204。§1.6 決定 U）。描画される {@code <legend>} は親の値（{@link SceneChildren#legend}）。
     * 鍵のほかの条件は無い（BX-173B）: ブロックの文字の層は断片を層自身の座標で持ち（{@link SceneLayer#runsFromSelf}）、表の匿名の箱の ID は
     * 箱の値（{@link SceneNodes#anonymousKey}）なので、どちらも鍵だけで使い回す。{@code [wTop, wBot]} は親から受けたスクロールの窓（自分の border-box の
     * 座標。無限なら窓なし）で、組んでいないチャンクを下に持つ前回の層は受けた窓が同じときだけ使い回す（{@link SceneWindows#reusable}。BX-271）。
     */
    SceneLayer buildBlock(LayoutFragment f, float x, float y, PrevLayers prev,
                          boolean parentInFlexOrGrid, boolean parentBlocksFloat, boolean isRoot, float wTop, float wBot) {
        // 書字方向の根の外の断片（親の軸）は同じ物理の箱の中の断片（根の軸）の層にする（BX-307）
        f = WritingModeConverter.content(f);
        BoxNode b = f.box;
        BoxNode lb = latestBoxes.of(b);
        OofRoute[] in = router.receive(b, x, y); // 道の上の層が受ける通す列（BX-313 ①。鍵の一部）
        SceneLayer old = prev != null ? prev.byFrag(f) : null;
        LayerSource was = old != null ? old.source() : null;
        if (was != null && was.box == lb && SceneWindows.reusable(old, wTop, wBot, refresh) && OofRoute.same(was.routes, in)) {
            OofRoute.markAll(in);
            reusedLayers++;
            overflow.putIfAbsent(f, was); // 親が到達範囲を求め直しても、この層の中へ下りない
            return old.withPosition(x, y);
        }
        SceneLayer before = old != null ? old : prev == null ? null : prev.byBox(b);
        HtmlNode node = SceneNodes.nodeOf(b);
        ComputedStyle style = new ComputedStyle(lb.style);
        Display display = SceneNodes.displayOf(lb);
        boolean anonymous = b.anonymousTableBox();
        // 出力の境界（BX-307）: 断片は自分の書字方向の論理の軸（幅はインラインの寸法）。層は物理の大きさと縁で作り、子・行の位置を写す
        int wm = f.space.writingMode;
        boolean vertical = WritingModes.isVertical(wm);
        float pw = WritingModeConverter.width(wm, f.width, f.height), ph = WritingModeConverter.height(wm, f.width, f.height);
        SceneInlineBuilder.Frame frame = SceneInlineBuilder.Frame.of(wm, f.width, f.height);
        boolean interactive = node != null && lb.values.interactive();
        boolean isText = b.kind == BoxKind.TEXT;

        // 縁は整形が使った値を断片から写す（スタイルから解き直さない。BX-399A 手順 3）
        UsedEdges edges = was != null ? was.edges : WritingModeConverter.physical(wm, f.edges);
        ScrollableOverflow.Reach reach = was; // 到達範囲は断片だけで決まる。null は、子を組んでから求める（使い回したチャンクの到達範囲を読む）

        // 枠線を重ねる表の描く形は最新の箱から作る（描く値だけが変わったセルは整形し直さない。BX-310 ④）。変わらない帯は前の形の物
        CollapsedBorders tableBorders = TableBorders.collapses(b) ? CollapsedBorders.of(f, lb, before != null ? before.tableBorders() : null) : null;

        boolean sameDisplay = before != null && before.source().display().equals(display);
        // 縦書きの流れはチャンクの座標（論理）を写さずに子ごとに物理の位置へ置く
        OofRoute[] originated = null; // 道の上の層へ通す自分の流れの外の断片（BX-313 ①）
        if (f.oof != null && !isText) {
            latestBoxes.expandSubtree(b); // 流れの外の断片と道は部分木のどこの箱でも指し得る
            originated = OofRouter.originate(f, display, frame, latestBoxes);
        }
        // 流れは文字を含んでも塊ごとに組む（BX-369）。行だけの箱と縦書きは子の全てを 1 度に組む
        boolean chunked = !isText && !vertical && f.lines == null;
        // 行の中の断片は部分木のどこの箱でも指し得る（LatestBoxes）。流れのチャンクは組むときに 1 段ずつたどる
        if (!chunked) latestBoxes.expandSubtree(b);
        PrevLayers kidsIdx = sameDisplay && !chunked ? PrevLayers.of(before, null, false) : null;
        Display.Inner inner = display.inner();
        boolean childFlexGrid = inner == Display.Inner.FLEX || inner == Display.Inner.GRID;
        boolean childBlocksFloat = inner == Display.Inner.FLEX || inner == Display.Inner.GRID || inner == Display.Inner.TABLE
                || inner == Display.Inner.TABLE_ROW_GROUP || inner == Display.Inner.TABLE_ROW;

        if (isText) {
            if (reach == null) reach = ScrollableOverflow.of(f, overflow, session);
            SceneInlineBuilder.Draft text = new SceneInlineBuilder.Draft();
            SceneInlineBuilder.lines(new InlineDrafts(text), lb, f.lines, f.insetLeft, f.insetTop, frame, kidsIdx, null, // 断片は層自身から（SceneLayer#runsFromSelf）
                    0f, this, session, childFlexGrid, childBlocksFloat);
            SceneLayerProps.Computed p = SceneLayerProps.compute(lb, SceneNodes.defOf(b), style, display, pw, ph,
                    edges, anonymous, interactive, parentInFlexOrGrid, parentBlocksFloat,
                    SceneChildren.EMPTY, isRoot);
            builtLayers++;
            return layers.make(x, y, pw, ph, LayerSource.ofFragment(lb, f, edges, reach, null), style, display, p, 0, SceneChildren.EMPTY, tableBorders,
                    text.runs.toArray(SceneLayer.NO_RUNS));
        }

        // 子へ渡す窓（BX-271）: スクロールコンテナは自分のスクロール量で決め、子を動かして描く層と流れでない並びは窓を外す
        boolean scroller = windows && chunked && SceneWindows.scrolls(lb.style, b);
        boolean own = scroller || !chunked || SceneWindows.movesChildren(lb.style) || lb.def.role() == io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SCENE_PANEL; // 3D の板は 2D の位置に描かない
        float cTop = Float.NEGATIVE_INFINITY, cBot = Float.POSITIVE_INFINITY;
        if (scroller) {
            float bT = edges.bT(), portH = Math.max(0f, f.height - bT - edges.bB()), band = SceneWindows.band(portH);
            float sy = node != null && !b.generated() ? scroll.getScrollY(node) : 0f;
            cTop = bT + sy - band;
            cBot = bT + sy + portH + band;
        } else if (!own) {
            cTop = wTop;
            cBot = wBot;
        }
        SceneChildren sceneChildren;
        float[][] chunkOverflow = null;
        router.enter(in, originated, b);
        int awayFlag = OofRouter.withBase(originated) ? SceneLayer.FLAG_PLACES_OOF_AWAY : 0; // 子の原点を位置の基準にする（BX-313C）
        float cbw = f.width - f.edges.hdec(); // 内容の行の長さ（字下げの % の基準）
        if (chunked) {
            Flow flow = buildChunkedFlow(f, lb, display, cbw, sameDisplay ? before : null, childFlexGrid, childBlocksFloat, reach == null, cTop, cBot);
            sceneChildren = flow.children();
            chunkOverflow = flow.overflow();
        } else {
            InlineDrafts kids = new InlineDrafts(b.flow.size(), latestBoxes);
            if (f.lines != null) kids.all(b, lb);
            else kids.cover(b.flow);
            Map<BoxNode, List<OofRoute>> inlineHosted = router.throughInlines(); // 行の中のインラインの箱を通る項（BX-313C）
            float cx = f.insetLeft, cy = f.insetTop;
            if (f.lines != null) {
                SceneInlineBuilder.lines(kids, lb, f.lines, cx, cy, frame, kidsIdx, lb.firstLine() != null ? lb : null,
                        cbw, this, session, childFlexGrid, childBlocksFloat);
            }
            if (f.flow != null) {
                LayoutFragment first = lb.firstLine() != null ? f.flow.firstLines() : null;
                for (int k = 0; k < f.flow.chunks.length; k++) {
                    place(kids, lb, f.flow.chunks[k], cx, cy + f.flow.chunkY[k], frame, first, cbw, kidsIdx, childFlexGrid, childBlocksFloat,
                            Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
                }
            }
            SceneInlineBuilder.fit(kids);
            oofHosting.intoInlines(inlineHosted, kids, kidsIdx, 0f, 0f);
            BoxNode legend = oofHosting.intoList(b, f, frame, kids.children, kidsIdx, childFlexGrid, childBlocksFloat);
            sceneChildren = SceneInlineBuilder.freezeChildren(kids.children, display, this).withLegend(legend);
        }
        router.exit();
        OofRoute[] routes = OofRoute.kept(in);

        if (reach == null) reach = ScrollableOverflow.of(f, overflow, session, chunkOverflow);
        if (sceneChildren.unbuiltBelow) sceneChildren = sceneChildren.withWindow(new SceneWindow(cTop, cBot, own, scroller));
        SceneLayerProps.Computed p = SceneLayerProps.compute(lb, SceneNodes.defOf(b), style, display, pw, ph,
                edges, anonymous, interactive, parentInFlexOrGrid, parentBlocksFloat,
                sceneChildren, isRoot);
        builtLayers++;
        return layers.make(x, y, pw, ph, LayerSource.ofFragment(lb, f, edges, reach, routes), style, display, p, awayFlag, sceneChildren, tableBorders,
                SceneLayer.NO_RUNS);
    }

    /** 子の並びのチャンクと、その位置（{@link OofOrder} が流れの外の層を差し込む）。 */
    record ChunkEntry(SceneChunk chunk, float cx, float cy) { }

    /** 流れの子の並びと、流れのチャンクごとの子の到達範囲（{@link ScrollableOverflow#chunk}。使い回したチャンクは持っていた値）。 */
    private record Flow(SceneChildren children, float[][] overflow) { }

    /**
     * 流れの塊 {@code fc}（原点 {@code (ox, oy)}・枠 {@code frame}）の子を、並び {@code in} に入れる: 箱の子は層、匿名の行の塊は行に出た箱の下書き。
     * インラインの中のブロックは囲むインラインの箱の子（CSS 2.1 §9.2.1.1）。{@code first} は箱の最初の行を持つ塊（{@code ::first-line} が無ければ null）。
     */
    private void place(InlineDrafts in, BoxNode lb, FlowChunk fc, float ox, float oy, SceneInlineBuilder.Frame frame, LayoutFragment first, float cbw,
                       PrevLayers kidsIdx, boolean flexGrid, boolean blocksFloat, float wTop, float wBot) {
        for (int i = 0; i < fc.frags.length; i++) {
            LayoutFragment c = fc.frags[i];
            float x = ox + fc.x[i], y = oy + fc.y[i];
            if (c.box != null) {
                float[] r = frame.rect(x, y, c.width, c.height);
                SceneLayer sl = buildBlock(c, r[0], r[1], kidsIdx, flexGrid, blocksFloat, false, wTop - r[1], wBot - r[1]);
                in.around(c.box).add(new SceneInlineBuilder.Child(sl, r[0], r[1]));
            } else if (c.lines != null) {
                in.appear(c.lines);
                SceneInlineBuilder.lines(in, lb, c.lines, x, y, frame, kidsIdx, c == first ? lb : null, cbw, this, session, flexGrid, blocksFloat);
            }
        }
    }

    /**
     * 塊 {@code fc} の前回の層を使い回せるか: 鍵のある塊で、子の最新の箱が分岐していない。行は持ち主（最新の箱 {@code lb}。前回の層 {@code before}）の値を
     * 2 つだけ読む（切った行の末の文字列の書式と {@code ::first-line}）ので、持ち主が替わったら、それを持つ塊は組み直す。
     */
    private boolean reusable(FlowChunk fc, SceneLayer before, BoxNode lb, LayoutFragment first) {
        if (fc.source == null || latestBoxes.diverged(fc)) return false;
        if (before == null || before.source().box == lb || !fc.hasInline()) return true;
        for (LayoutFragment c : fc.frags) {
            if (c.box != null || c.lines == null) continue;
            if (c == first || before.source().box.firstLine() != lb.firstLine()) return false;
            for (LineFragment l : c.lines) if (l.cut() != null) return false;
        }
        return true;
    }

    /**
     * 流れの子を塊ごとに組む。チャンクは {@code FlowChunk ==} で前回のものを使い回し（§2.3）、前回の子を引く表は作り直すチャンクの分だけ作る
     * （使い回すチャンクの子は引かれない。BX-228）。使い回すチャンクが無ければ子を前回と同じ順に引き、表は外れたときだけ作る
     * （1 つの塊の流れ。{@link PrevLayers}。BX-237B）。{@code before} は親の {@code display} が前回と同じときの前回の層（違えば null）。
     * {@code needOverflow} は親が自分の到達範囲を求めるか（前回の層から写すときは作り直すチャンクの到達範囲を作らない）。
     * {@code [wTop, wBot]} は子へ渡す窓（親の border-box の座標）で、箱だけの塊のうち断片の範囲が窓と交わらないものは組まない（BX-271）。
     * 行を含む塊の層も塊の原点からの座標で持つので、前の行の高さが変わっても、後ろの塊は位置だけを替えて使い回す（BX-369。以前は流れに文字が
     * 1 つでもあれば、持ち主の全ての子を組み直した）。
     */
    private Flow buildChunkedFlow(LayoutFragment f, BoxNode lb, Display display, float cbw, SceneLayer before, boolean childFlexGrid,
                                  boolean childBlocksFloat, boolean needOverflow, float wTop, float wBot) {
        int fcCount = f.flow != null ? f.flow.chunks.length : 0;
        ArrayList<ChunkEntry> entries = new ArrayList<>(fcCount + (f.oof != null ? f.oof.length : 0));
        float ox = f.insetLeft, oy = f.insetTop;
        SceneNodes.ChunkIndex prevChunks = SceneNodes.chunkIndex(before);
        SceneChunk[] kept = fcCount > 0 ? new SceneChunk[fcCount] : null; // 使い回すチャンクと組まないチャンク
        // チャンクごとの到達範囲は 2 つ以上のチャンクの流れだけ持つ（1 つなら親が流れの子をその場でたどる。{@link ScrollableOverflow#of}。BX-354:
        // flex の 1 区画の容器を組み直すたびに使い回す先の無い値を作らない）
        boolean chunkReach = needOverflow && fcCount > 1;
        float[][] chunkOverflow = fcCount > 1 ? new float[fcCount][] : null;
        Set<SceneChunk> consumed = null; // 使い回すチャンク（作るのは当たったときだけ）
        boolean rebuild = f.oof != null || router.hosted() != null || prevChunks == null, windowed = !SceneWindows.unbounded(wTop, wBot);
        LayoutFragment first = lb.firstLine() != null && f.flow != null ? f.flow.firstLines() : null;
        boolean[] path = null; // 通す列の道の子を含むチャンク（無ければ null）
        for (int k = 0; k < fcCount; k++) {
            FlowChunk fc = f.flow.chunks[k];
            if (fc.frags.length == 0 && !fc.hasInline()) continue; // 流れの外の箱だけの塊は層を持たない（置くのは包含ブロック）
            boolean uniform = f.flow.isKeyed(k);
            boolean canReuseChunk = reusable(fc, before, lb, first);
            SceneChunk prev = uniform && prevChunks != null ? prevChunks.get(fc) : null; // 一様なチャンクを前から順に 1 度ずつ引く
            SceneChunk same = canReuseChunk ? prev : null;
            // 通す列の道の子を含むか、前に含んだチャンクは使い回さず、窓の外でも組む（BX-313 ①）
            boolean wanted = router.wants(fc), onPath = (same != null && same.routed) || wanted;
            if (wanted) (path == null ? path = new boolean[fcCount] : path)[k] = true;
            float top = oy + f.flow.chunkY[k];
            if (!onPath && windowed && uniform && !fc.hasInline() && !SceneWindows.intersects(top + fc.top, top + fc.bottom, wTop, wBot)) {
                SceneChunk u = same != null && same.isUnbuilt() ? same
                        : unbuilt(f, k, canReuseChunk, prev, childFlexGrid, childBlocksFloat, chunkReach, chunkOverflow);
                if (u != null) { // 窓の外（窓の外でも組む子があれば組む）
                    if (u == same) reusedChunks++;
                    kept[k] = u;
                    if (chunkOverflow != null && chunkOverflow[k] == null) chunkOverflow[k] = u.overflow;
                    continue;
                }
            }
            if (!onPath && same != null && !same.isUnbuilt() && !same.unbuiltBelow) { // 窓の外を下に持つチャンクは層ごとに窓を照らして使い回す
                kept[k] = same;
                if (consumed == null) consumed = Collections.newSetFromMap(new IdentityHashMap<>());
                consumed.add(same);
            } else {
                rebuild = true;
            }
        }
        Map<BoxNode, List<OofRoute>> inlineHosted = router.throughInlines(); // 行の中のインラインの箱を通る項（BX-313C）
        PrevLayers kidsIdx = rebuild || inlineHosted != null ? PrevLayers.of(before, consumed, true) : null;
        if (prevChunks != null) prevChunks.restart();
        for (int k = 0; k < fcCount; k++) {
            FlowChunk fc = f.flow.chunks[k];
            if (fc.frags.length == 0 && !fc.hasInline()) continue;
            boolean uniform = f.flow.isKeyed(k);
            SceneChunk prev = uniform && prevChunks != null ? prevChunks.get(fc) : null; // 1 つ目の繰り返しと同じ順に引き直す
            if (kept[k] != null) {
                if (!kept[k].isUnbuilt()) {
                    reusedChunks++;
                    if (chunkOverflow != null) chunkOverflow[k] = kept[k].overflow;
                }
                entries.add(new ChunkEntry(kept[k], ox, oy + f.flow.chunkY[k]));
                continue;
            }
            // 組むチャンクの子を 1 段たどる（一様でない・display: contents の子を持つチャンクは子の子の断片も持つので部分木）
            if (uniform) latestBoxes.expand(f.box, fc);
            else latestBoxes.expandSubtree(f.box);
            boolean inline = uniform ? fc.hasInline() : f.box.flow.hasInline(); // 段組みの子は 1 つの塊
            float chunkOx = uniform ? ox : 0f;
            float chunkOy = uniform ? oy + f.flow.chunkY[k] : 0f;
            router.base(chunkOx, chunkOy);
            SceneLayer[] layers;
            if (inline) {
                InlineDrafts in = new InlineDrafts(fc.frags.length, latestBoxes);
                if (uniform) in.cover(fc);
                else in.cover(f.box.flow);
                place(in, lb, fc, uniform ? 0f : ox, uniform ? 0f : oy + f.flow.chunkY[k], SceneInlineBuilder.Frame.HORIZONTAL, first, cbw, kidsIdx, childFlexGrid, childBlocksFloat,
                        wTop - chunkOy, wBot - chunkOy);
                layers = inlineLayers(in, inlineHosted, display, kidsIdx, chunkOx, chunkOy);
            } else {
                layers = new SceneLayer[fc.frags.length];
                for (int i = 0; i < layers.length; i++) {
                    float lx = uniform ? fc.x[i] : ox + fc.x[i];
                    float ly = uniform ? fc.y[i] : oy + f.flow.y(k, i);
                    layers[i] = buildBlock(fc.frags[i], lx, ly, kidsIdx, childFlexGrid, childBlocksFloat, false,
                            wTop - (chunkOy + ly), wBot - (chunkOy + ly));
                }
            }
            // 到達範囲は FlowChunk で決まるので、前回の同じ FlowChunk のチャンクが持っていればその値。無ければ親が求めるときだけ作る
            float[] ov = prev != null ? prev.overflow : null;
            if (ov == null && uniform && chunkReach) ov = ScrollableOverflow.chunk(f, k, overflow, session);
            if (chunkOverflow != null) chunkOverflow[k] = ov;
            int len = layers.length;
            if ((!uniform || inline) && len > SPLIT_OVER) { // 1 つの塊の流れ（flex・grid・表・長い行の連なり）: 描く順のまま 32 個ずつに分けて包含矩形を持たせる（BX-236）
                for (int s = 0; s < len; s += SPLIT) {
                    SceneLayer[] part = Arrays.copyOfRange(layers, s, Math.min(len, s + SPLIT));
                    entries.add(new ChunkEntry(SceneChunk.of(null, part, null), chunkOx, chunkOy));
                }
                continue;
            }
            // 通した流れの外の層を行の中の箱に置いた塊は使い回さない（FlowChunk は通した層を知らない）
            boolean keyed = !(inline && path != null && path[k]) && reusable(fc, before, lb, first);
            SceneChunk built = SceneChunk.of(keyed ? fc : null, layers, ScrollableOverflow.reusable(ov) ? ov : null);
            entries.add(new ChunkEntry(built, chunkOx, chunkOy));
        }
        router.base(0f, 0f);
        if (inlineHosted != null && !inlineHosted.isEmpty()) { // 中身が流れの外の箱だけのインラインの箱しか無い（塊の無い流れ）
            latestBoxes.expandSubtree(f.box);
            InlineDrafts in = new InlineDrafts(f.box.flow.size(), latestBoxes);
            in.cover(f.box.flow);
            entries.add(new ChunkEntry(SceneChunk.of(null, inlineLayers(in, inlineHosted, display, kidsIdx, 0f, 0f)), 0f, 0f));
        }
        BoxNode legend = oofHosting.intoChunks(f, entries, kidsIdx, childFlexGrid, childBlocksFloat);
        if (entries.isEmpty()) return new Flow(SceneChildren.EMPTY, chunkOverflow);
        int n = entries.size();
        SceneChunk[] chunks = new SceneChunk[n];
        float[] cx = new float[n], cy = new float[n];
        for (int i = 0; i < n; i++) {
            ChunkEntry e = entries.get(i);
            chunks[i] = e.chunk;
            cx[i] = e.cx;
            cy[i] = e.cy;
        }
        return new Flow(SceneChildren.of(chunks, cx, cy).withLegend(legend), chunkOverflow);
    }

    /** 塊の並び {@code in} の層: 行の中の箱の矩形を決め、その箱が主の流れの外の層を置く（並びの原点は {@code (ox, oy)}）。 */
    private SceneLayer[] inlineLayers(InlineDrafts in, Map<BoxNode, List<OofRoute>> hosted, Display display, PrevLayers kidsIdx, float ox, float oy) {
        SceneInlineBuilder.fit(in);
        oofHosting.intoInlines(hosted, in, kidsIdx, ox, oy);
        return SceneInlineBuilder.freeze(in.children, display, this);
    }

    /**
     * 流れ {@code f} のチャンク {@code k} を組まないチャンクにする（BX-271）。窓の外でも組む子（{@link SceneNodes#buildsOffWindow}）があれば null。到達範囲は前回の同じ
     * {@code FlowChunk} のチャンク {@code same}（無ければ null）が持っていればその値、無ければ親が求めるときだけ作り、{@code chunkOverflow[k]} へも書く。
     */
    private SceneChunk unbuilt(LayoutFragment f, int k, boolean canReuseChunk, SceneChunk same,
                               boolean childFlexGrid, boolean childBlocksFloat, boolean needOverflow, float[][] chunkOverflow) {
        FlowChunk fc = f.flow.chunks[k];
        BoxNode[] boxes = new BoxNode[fc.frags.length];
        boolean one = fc.sourceCount() == 1;
        if (!one) latestBoxes.expand(f.box, fc); // 塊をまたぐ区画は項目の来た塊を探さず、先に分岐した塊をたどる
        for (int i = 0; i < boxes.length; i++) {
            BoxNode l = fc.frags[i].box, lb = one ? latestBoxes.itemOf(fc.source, l, i) : latestBoxes.of(l);
            if (SceneNodes.buildsOffWindow(lb)) return null;
            boxes[i] = lb;
        }
        float[] ov = same != null ? same.overflow : null;
        if (ov == null && needOverflow) ov = ScrollableOverflow.chunk(f, k, overflow, session);
        if (chunkOverflow != null) chunkOverflow[k] = ov;
        return SceneChunk.unbuilt(canReuseChunk ? fc : null, fc, boxes, ScrollableOverflow.reusable(ov) ? ov : null, unbuiltSource(),
                childFlexGrid, childBlocksFloat);
    }


}
