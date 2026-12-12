package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.fragment.BoxGeometry;
import com.nishiyu.enderframelib.core.layout.fragment.FlowChunk;
import com.nishiyu.enderframelib.core.layout.fragment.InlineFlow;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutFragment;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutSession;
import com.nishiyu.enderframelib.core.layout.fragment.LineFragment;
import com.nishiyu.enderframelib.core.layout.fragment.PlacedFragment;
import com.nishiyu.enderframelib.core.layout.fragment.WritingModeConverter;
import com.nishiyu.enderframelib.core.layout.fragment.ScrollableOverflow;
import com.nishiyu.enderframelib.core.layout.fragment.TableBorderPaint;
import com.nishiyu.enderframelib.core.layout.fragment.TableBorders;
import com.nishiyu.enderframelib.core.layout.model.ScrollOffsets;
import com.nishiyu.enderframelib.core.layout.model.ScrollPositions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code (LayoutFragment, 最新の BoxNode)} から不変の {@link DisplayScene} を直接作る（M3b-2。計画書 §2.1-3 / §3.4）。
 *
 * <p><b>記憶は 1 層だけ</b>: 鍵は {@link SceneLayer} の {@code (LayoutFragment ==, 最新の BoxNode ==)} と、
 * {@link SceneChunk} の {@code FlowChunk ==}（配下の {@code BoxNode} が最新の木で分岐していないとき）だけ。
 * 描く文脈（絶対位置・クリップ・親 ID）・純粋性述語・台帳の祖先照合・部品除外一覧は持たない。</p>
 *
 * <p><b>見える範囲だけ組む</b>（M3d-1。計画書 §1.12 決定 BI）: スクロールコンテナは今のスクロール量で窓を決め、一様な流れのチャンクのうち窓の外の
 * ものは組まない（{@link SceneChunk#isUnbuilt}。規則は {@link SceneWindows}）。窓は層の入力の一部で、組んでいないチャンクを下に持つ層は
 * 受けた窓が同じときだけ使い回す。</p>
 */
public final class SceneEmitter {
    /**
     * 1 つの塊で並ぶ流れ（レイアウトが 1 つの {@code FlowChunk} に置く flex・grid・表。使い回さない）を、子がこの数を超えたら {@link #SPLIT} 個ずつの
     * チャンクに分ける（M3b-4.26。チャンクの包含矩形でカリングと当たり判定の絞り込みが効く。以前は 3,000 枚のカードが 1 つのチャンクだった）。
     */
    private static final int SPLIT_OVER = 64, SPLIT = 32;
    /**
     * 層の描画命令（{@link SceneLayer#ops}）を作る口（M3b-4a）。描画のパッケージが実装し、{@code V3Frame} が渡す
     * （scene のパッケージは描画のパッケージに依存しない）。層を新しく作ったときだけ呼ぶので、命令は層とともに記憶される。
     */
    @FunctionalInterface
    public interface OpsSource {
        /** 層 {@code layer}（作っている途中。{@link SceneLayer#ops()} は読まない）の命令を、層の断片 {@code runs} を写して作る。 */
        DrawOps ops(SceneLayer layer, DrawOps runs, int viewportW, int viewportH);
    }

    private final LayoutSession session;
    private OpsSource opsSource;
    private DisplayScene prevScene;
    private int prevVw = -1, prevVh = -1;
    /** 組んでいないチャンクを読み手が組む文脈（命令の口とビューポートが同じなら前の値）。 */
    private UnbuiltSource unbuiltSource;

    // ---- 1 回の構築の間だけ使う作業領域 ----
    private final LatestBoxes latestBoxes = new LatestBoxes();
    /** 流れの外の層を描く順の親へ通す作業領域（M9-2 ①）。 */
    private final OofRouter router = new OofRouter();
    private final Map<LayoutFragment, float[]> overflow = new IdentityHashMap<>();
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
        this.opsSource = source;
        invalidate();
    }

    /** 前回のシーンを捨て、次の {@link #emit} で全部の層を作り直す（描画命令が装置の画素比などに依るとき）。 */
    public void invalidate() {
        prevScene = null;
        prevVw = prevVh = -1;
    }

    /** 作っている層 {@code layer} の描画の中身（自分を描かない層・命令の口が無ければ断片だけの {@code runs}）。{@link SceneLayer} のコンストラクタが呼ぶ。 */
    /** 層の包含矩形に命令の塗る範囲を足す作業用の読み手と矩形（M3b-4c-2b-2c。層を作るたびに作らない。このエミッタの作る層だけが使う）。 */
    private final DrawOps.Cursor inkCursor = new DrawOps.Cursor();
    private final float[] inkBounds = new float[4];

    DrawOps.Cursor inkCursor() { return inkCursor; }

    float[] inkBounds() { return inkBounds; }

    DrawOps opsFor(SceneLayer layer, DrawOps runs) {
        if (opsSource == null || !layer.hasSelf()) return runs;
        DrawOps out = opsSource.ops(layer, runs, vw, vh);
        if (out == null) return runs;
        if (out.runCount() != runs.runCount()) throw new IllegalStateException("命令は層の断片を写して作る");
        return out;
    }

    public int builtLayers() { return builtLayers; }
    public int reusedLayers() { return reusedLayers; }
    public int reusedChunks() { return reusedChunks; }

    /** 直近の組み立てで、道の上の重ねの文脈に届かず包含ブロックに置いた流れの外の層の数（{@link OofRouter#misses}。0 が正しい）。 */
    public int routeMisses() { return router.misses(); }

    void countBuilt() {
        builtLayers++;
    }

    /**
     * 前回のシーンとビューポートから、増分で {@link DisplayScene} を組み立てる。{@code scroll} は今のスクロール量（スクロールコンテナの窓を決める。
     * シーンの座標はスクロール 0 のまま）。
     */
    public DisplayScene emit(LayoutFragment rootFrag, BoxNode latestRoot, int viewportW, int viewportH, ScrollPositions scroll) {
        builtLayers = reusedLayers = reusedChunks = 0;
        this.vw = viewportW;
        this.vh = viewportH;
        this.scroll = scroll != null ? scroll : ScrollOffsets.EMPTY;
        router.begin();
        try {
            latestBoxes.pair(latestRoot.layout, latestRoot);
            PrevLayers prev = prevScene != null && prevVw == viewportW && prevVh == viewportH ? PrevLayers.ofRoot(prevScene.root) : null;
            refresh = prev != null && SceneWindows.stale(prevScene, this.scroll);
            SceneLayer root = buildBlock(rootFrag, 0f, 0f, prev, false, false, true, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
            if (prevScene != null && root == prevScene.root && prevVw == viewportW && prevVh == viewportH) {
                return prevScene;
            }
            prevScene = new DisplayScene(root);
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
     * 組んでいないチャンク {@code c} の層を、入力（断片の並びと子ごとの最新の箱）から窓を掛けずに組む（読み手のため。{@link UnbuiltSource#build} が
     * 新しく作った組み立て器で呼ぶ）。
     */
    SceneLayer[] materialize(SceneChunk c, int viewportW, int viewportH) {
        FlowChunk fc = c.input;
        this.vw = viewportW;
        this.vh = viewportH;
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

    private UnbuiltSource unbuiltSource() {
        if (unbuiltSource == null || !unbuiltSource.same(opsSource, vw, vh)) {
            unbuiltSource = new UnbuiltSource(session, opsSource, vw, vh);
        }
        return unbuiltSource;
    }

    /**
     * 断片 {@code f} の層。前回の層は鍵 {@code (断片 ==, 最新の箱 ==)} で使い回す（§2.3 L4a）。親の文脈（flex・grid の子か・浮動を止める親か）は
     * 親の {@code display} だけで決まり、子を引く口 {@code prev}（{@link PrevLayers}）は親の {@code display} が前回と同じときだけ渡すので、鍵が当たった層の文脈は同じ
     * （根の断片は根でしか当たらない。M3b-4c-1c。§1.6 決定 U）。描画される {@code <legend>} は親の値（{@link SceneChildren#legend}）。
     * 鍵のほかの条件は無い（M3b-5b）: ブロックの文字の層は断片を層自身の座標で持ち（{@link SceneLayer#runsFromSelf}）、表の匿名の箱の ID は
     * 箱の値（{@link SceneNodes#anonymousKey}）なので、どちらも鍵だけで使い回す。{@code [wTop, wBot]} は親から受けたスクロールの窓（自分の border-box の
     * 座標。無限なら窓なし）で、組んでいないチャンクを下に持つ前回の層は受けた窓が同じときだけ使い回す（{@link SceneWindows#reusable}。M3d-1）。
     */
    SceneLayer buildBlock(LayoutFragment f, float x, float y, PrevLayers prev,
                          boolean parentInFlexOrGrid, boolean parentBlocksFloat, boolean isRoot, float wTop, float wBot) {
        // 書字方向の根の外の断片（親の軸）は同じ物理の箱の中の断片（根の軸）の層にする（M8-2）
        f = WritingModeConverter.content(f);
        BoxNode b = f.box;
        BoxNode lb = latestBoxes.of(b);
        OofRoute[] in = router.receive(b, x, y); // 道の上の層が受ける通す列（M9-2 ①。鍵の一部）
        SceneLayer old = prev != null ? prev.byFrag(f) : null;
        if (old != null && old.box == lb && SceneWindows.reusable(old, wTop, wBot, refresh) && OofRoute.same(old.routes, in)) {
            OofRoute.markAll(in);
            reusedLayers++;
            if (old.reach != null && old.frag == f) overflow.putIfAbsent(f, old.reach); // 親が到達範囲を求め直しても、この層の中へ下りない
            return old.withPosition(x, y);
        }
        SceneLayer before = old != null ? old : prev == null ? null : prev.byBox(b);
        HtmlNode node = SceneNodes.nodeOf(b);
        ComputedStyle style = new ComputedStyle(lb.style);
        Display display = SceneNodes.displayOf(b, node, style).blockified(style);
        boolean anonymous = b.anonymousTableBox();
        // 出力の境界（M8-2）: 断片は自分の書字方向の論理の軸（幅はインラインの寸法）。層は物理の大きさと縁で作り、子・行の位置を写す
        int wm = f.space.writingMode;
        boolean vertical = WritingModes.isVertical(wm);
        float pw = WritingModeConverter.width(wm, f.width, f.height), ph = WritingModeConverter.height(wm, f.width, f.height);
        SceneInlineBuilder.Frame frame = SceneInlineBuilder.Frame.of(wm, f.width, f.height);
        boolean interactive = node != null && lb.values.interactive();
        boolean isText = b.kind == BoxKind.TEXT;

        float mT, mR, mB, mL, pT, pR, pB, pL, bT, bR, bB, bL;
        float[] collapsedBorders = null;
        float scrollWidth, scrollHeight, lineHeight;
        if (old != null) {
            mT = old.mT; mR = old.mR; mB = old.mB; mL = old.mL;
            pT = old.pT; pR = old.pR; pB = old.pB; pL = old.pL;
            bT = old.bT; bR = old.bR; bB = old.bB; bL = old.bL;
            collapsedBorders = old.collapsedBorders;
            scrollWidth = old.scrollWidth;
            scrollHeight = old.scrollHeight;
            lineHeight = old.lineHeight;
        } else {
            BoxGeometry g = BoxGeometry.physical(b.style, f.space.edgeBase(), session);
            // 左の余白は整形が決めた値（auto の余白を配った後）。縦書きの断片の marginLeft は行の左（物理の上）の余白なので物理の値
            mT = g.mT; mR = g.mR; mB = g.mB; mL = vertical ? g.mL : f.marginLeft;
            pT = g.pT; pR = g.pR; pB = g.pB; pL = g.pL;
            bT = g.bT; bR = g.bR; bB = g.bB; bL = g.bL;
            TableBorders.Edges e = f.space.usedBorders();
            if (TableBorders.collapses(b)) {
                e = TableBorders.ofTable(b, wm, session);
                pT = pR = pB = pL = 0f;
            }
            if (e != null) { // 重ねた枠線は表の論理の辺
                collapsedBorders = WritingModeConverter.physicalEdges(wm, e.top(), e.right(), e.bottom(), e.left());
                bT = collapsedBorders[0]; bR = collapsedBorders[1]; bB = collapsedBorders[2]; bL = collapsedBorders[3];
            }
            if (b.kind == BoxKind.TABLE_ROW || b.kind == BoxKind.TABLE_ROW_GROUP) {
                mT = mR = mB = mL = pT = pR = pB = pL = bT = bR = bB = bL = 0f;
            }
            float[] keep = SceneLayer.sliceKeep(f); // 段組の列で切り出した断片は、切り口の辺の枠線・パディング・余白を持たない（M8-7）
            if (keep != null) {
                mT *= keep[0]; mR *= keep[1]; mB *= keep[2]; mL *= keep[3];
                pT *= keep[0]; pR *= keep[1]; pB *= keep[2]; pL *= keep[3];
                bT *= keep[0]; bR *= keep[1]; bB *= keep[2]; bL *= keep[3];
            }
            scrollWidth = scrollHeight = Float.NaN; // 子を組んでから求める（使い回したチャンクの到達範囲を読む）
            lineHeight = InlineFlow.lineHeight(b.style, session.face(b.style));
        }

        // 枠線を重ねる表の描く形は最新の箱のスタイルで作り直す（描く値だけが変わったセルは整形し直さない。M8-9 ④）
        CollapsedBorders tableBorders = TableBorders.collapses(b) ? CollapsedBorders.of(TableBorderPaint.of(f, lb, session), wm, f.width, f.height)
                : null;

        boolean sameDisplay = before != null && java.util.Objects.equals(before.display, display);
        // 縦書きの流れはチャンクの座標（論理）を写さずに子ごとに物理の位置へ置く
        boolean pureFlow = !isText && !vertical && f.lines == null && SceneNodes.isPureFlow(b, f);
        // 行・流れでない並びの断片は部分木のどこの箱でも指し得る（LatestBoxes）。流れのチャンクは組むときに 1 段ずつたどる
        if (!pureFlow) latestBoxes.expandSubtree(b);
        PrevLayers kidsIdx = sameDisplay && !pureFlow ? PrevLayers.of(before, null, false) : null;
        Display.Inner inner = display != null ? display.inner() : null;
        boolean childFlexGrid = inner == Display.Inner.FLEX || inner == Display.Inner.GRID;
        boolean childBlocksFloat = inner == Display.Inner.FLEX || inner == Display.Inner.GRID || inner == Display.Inner.TABLE
                || inner == Display.Inner.TABLE_ROW_GROUP || inner == Display.Inner.TABLE_ROW;

        float[] reach = null;
        if (isText) {
            if (Float.isNaN(scrollWidth)) {
                float[] ov = reach = ScrollableOverflow.of(f, overflow, session);
                scrollWidth = WritingModeConverter.width(wm, ov[0], ov[1]);
                scrollHeight = WritingModeConverter.height(wm, ov[0], ov[1]);
            }
            SceneInlineBuilder.Draft d = new SceneInlineBuilder.Draft();
            Map<BoxNode, SceneInlineBuilder.Draft> boxes = new IdentityHashMap<>();
            boxes.put(b, d);
            SceneInlineBuilder.lines(d, f.lines, f.insetLeft, f.insetTop, frame, boxes, kidsIdx, null, // 断片は層自身から（SceneLayer#runsFromSelf）
                    this, session, childFlexGrid, childBlocksFloat);
            SceneLayerProps.Computed p = SceneLayerProps.compute(lb, SceneNodes.tagOf(b, node), style, display, pw, ph,
                    bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL,
                    anonymous, interactive, parentInFlexOrGrid, parentBlocksFloat,
                    SceneChildren.EMPTY, isRoot, vw, vh);
            builtLayers++;
            int nid = node == null ? 0 : node.nodeId();
            return new SceneLayer(nid, x, y, pw, ph, p.transform(), p.clip(), p.corners(),
                    p.effects(), p.sticky(), DrawOps.EMPTY, SceneChildren.EMPTY, lb, f, node, style, display,
                    bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL, collapsedBorders, tableBorders, scrollWidth, scrollHeight, lineHeight, reach,
                    d.firstLine, d.firstLineBgRect, d.runs.isEmpty() ? SceneLayer.NO_RUNS : d.runs.toArray(SceneLayer.NO_RUNS),
                    null, p.kind(), p.zIndex(), p.layerFlags(), p.propagatedLayers(), null, this);
        }

        // 子へ渡す窓（M3d-1）: スクロールコンテナは自分のスクロール量で決め、子を動かして描く層と流れでない並びは窓を外す
        boolean scroller = windows && pureFlow && SceneWindows.scrolls(lb.style, b);
        boolean own = scroller || !pureFlow || SceneWindows.movesChildren(lb.style, lb);
        float cTop = Float.NEGATIVE_INFINITY, cBot = Float.POSITIVE_INFINITY;
        if (scroller) {
            float portH = Math.max(0f, f.height - bT - bB), band = SceneWindows.band(portH);
            float sy = node != null && !b.generated() ? scroll.getScrollY(node) : 0f;
            cTop = bT + sy - band;
            cBot = bT + sy + portH + band;
        } else if (!own) {
            cTop = wTop;
            cBot = wBot;
        }
        SceneChildren sceneChildren;
        ComputedStyle firstLine = null;
        float[] firstLineBgRect = null;
        float[][] chunkOverflow = null;
        if (f.oof != null) latestBoxes.expandSubtree(b); // 流れの外の断片と道は部分木のどこの箱でも指し得る
        router.enter(in, f.oof != null ? OofRouter.originate(f, display, frame, latestBoxes) : null, b);
        if (pureFlow) {
            Flow flow = buildChunkedFlow(f, sameDisplay ? before : null, childFlexGrid, childBlocksFloat, Float.isNaN(scrollWidth), cTop, cBot);
            sceneChildren = flow.children();
            chunkOverflow = flow.overflow();
        } else {
            SceneInlineBuilder.Draft d = new SceneInlineBuilder.Draft();
            d.w = pw; d.h = ph;
            d.bT = bT; d.bR = bR; d.bB = bB; d.bL = bL;
            d.pT = pT; d.pR = pR; d.pB = pB; d.pL = pL;
            float cx = f.insetLeft, cy = f.insetTop;
            // 内容のインラインの寸法（% の基準。縦書きでは物理の上下の縁を引く）
            float cbw = vertical ? f.width - bT - pT - pB - bB : f.width - bL - pL - pR - bR;
            Map<BoxNode, SceneInlineBuilder.Draft> textBoxes = new IdentityHashMap<>();
            if (f.lines != null) {
                SceneInlineBuilder.inlineChildren(b, lb, d, textBoxes, cbw, session);
                SceneInlineBuilder.lines(d, f.lines, cx, cy, frame, textBoxes, kidsIdx, lb.firstLine() != null ? lb : null,
                        this, session, childFlexGrid, childBlocksFloat);
            }
            if (f.flow != null) {
                Map<BoxNode, SceneInlineBuilder.Draft> anon = new IdentityHashMap<>();
                java.util.Set<BoxNode> direct = b.flow.hasBlockInInline() ? SceneInlineBuilder.directChildren(b) : null;
                f.flow.forEach((child, x1, y1) -> {
                    if (child.box != null) {
                        SceneInlineBuilder.Draft parent = direct != null && !direct.contains(child.box)
                                ? SceneInlineBuilder.ancestors(b, lb, child.box, d, anon, cbw, false, session) : null;
                        float[] r = frame.rect(cx + x1, cy + y1, child.width, child.height);
                        (parent != null ? parent : d).add(
                                buildBlock(child, r[0], r[1], kidsIdx, childFlexGrid, childBlocksFloat, false,
                                        Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                                r[0], r[1]);
                    } else if (child.lines != null) { // 流れの外の子と空白だけの匿名の塊は行を持たない（M3g-11 で見つけた）
                        for (LineFragment l : child.lines) {
                            for (LineFragment.Piece p : l.pieces()) {
                                SceneInlineBuilder.collectAncestors(b, lb, p.text(), d, anon, cbw, session);
                            }
                            for (LineFragment.Span sp : l.spans()) {
                                SceneInlineBuilder.collectAncestors(b, lb, sp.box(), d, anon, cbw, session);
                            }
                        }
                        SceneInlineBuilder.lines(d, child.lines, cx + x1, cy + y1, frame, anon, kidsIdx, null,
                                this, session, childFlexGrid, childBlocksFloat);
                    }
                });
            }
            for (SceneInlineBuilder.Child c : d.children) {
                if (c.item() instanceof SceneInlineBuilder.Draft cd && !cd.placed && (cd.text || inlineFlow(cd.display))) {
                    SceneInlineBuilder.fitInline(cd);
                }
            }
            BoxNode legend = null;
            OofRoute[] hosted = router.hosted();
            if (f.oof != null || hosted != null) {
                Map<Object, Integer> order = SceneNodes.flowOrder(b, lb);
                for (PlacedFragment p : f.oof != null ? f.oof : NO_PLACED) {
                    if (router.routedAway(p)) continue; // 道の上の重ねの文脈の層が置いた
                    float[] r = frame.rect(p.x(), p.y(), p.frag().width, p.frag().height);
                    SceneLayer placed = buildOof(p, r[0], r[1], kidsIdx, childFlexGrid, childBlocksFloat, null);
                    if (SceneNodes.renderedLegend(b, p)) legend = placed.box;
                    int at = SceneNodes.orderOf(p.via(), placed, order);
                    d.children.add(SceneNodes.orderIndex(d.children, at, order), new SceneInlineBuilder.Child(placed, r[0], r[1]));
                }
                for (OofRoute r : hosted != null ? hosted : OofRoute.NONE) { // 包含ブロックが通した流れの外の層（M9-2 ①）
                    if (r.isPlaced()) continue; // 分割された主の先の断片が置いた
                    SceneLayer placed = hostOof(r, kidsIdx, childFlexGrid, childBlocksFloat);
                    int at = SceneNodes.orderOf(r.next.box, placed, order);
                    d.children.add(SceneNodes.orderIndex(d.children, at, order), new SceneInlineBuilder.Child(placed, r.x, r.y));
                }
            }
            firstLine = d.firstLine;
            firstLineBgRect = d.firstLineBgRect;
            sceneChildren = SceneInlineBuilder.freezeChildren(d.children, display, vw, vh, this).withLegend(legend);
        }
        router.exit();
        OofRoute[] routes = OofRoute.kept(in);

        if (Float.isNaN(scrollWidth)) {
            float[] ov = reach = ScrollableOverflow.of(f, overflow, session, chunkOverflow);
            scrollWidth = WritingModeConverter.width(wm, ov[0], ov[1]);
            scrollHeight = WritingModeConverter.height(wm, ov[0], ov[1]);
        }
        if (sceneChildren.unbuiltBelow) sceneChildren = sceneChildren.withWindow(new SceneWindow(cTop, cBot, own, scroller));
        SceneLayerProps.Computed p = SceneLayerProps.compute(lb, SceneNodes.tagOf(b, node), style, display, pw, ph,
                bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL,
                anonymous, interactive, parentInFlexOrGrid, parentBlocksFloat,
                sceneChildren, isRoot, vw, vh);
        builtLayers++;
        int nid = node == null ? 0 : node.nodeId();
        return new SceneLayer(nid, x, y, pw, ph, p.transform(), p.clip(), p.corners(),
                p.effects(), p.sticky(), DrawOps.EMPTY, sceneChildren, lb, f, node, style, display,
                bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL, collapsedBorders, tableBorders, scrollWidth, scrollHeight, lineHeight, reach,
                firstLine, firstLineBgRect, SceneLayer.NO_RUNS, null, p.kind(), p.zIndex(), p.layerFlags(), p.propagatedLayers(), routes, this);
    }

    private static final PlacedFragment[] NO_PLACED = new PlacedFragment[0];

    private record ChunkEntry(SceneChunk chunk, float cx, float cy) { }

    /** 流れの子の並びと、流れのチャンクごとの子の到達範囲（{@link ScrollableOverflow#chunk}。使い回したチャンクは持っていた値）。 */
    private record Flow(SceneChildren children, float[][] overflow) { }

    /**
     * 純粋な流れの子を組む。チャンクは {@code FlowChunk ==} で前回のものを使い回し（§2.3）、前回の子を引く表は作り直すチャンクの分だけ作る
     * （使い回すチャンクの子は引かれない。M3b-4c-2b-3a）。使い回すチャンクが無ければ子を前回と同じ順に引き、表は外れたときだけ作る
     * （1 つの塊の流れ。{@link PrevLayers}。M3b-4.27b）。{@code before} は親の {@code display} が前回と同じときの前回の層（違えば null）。
     * {@code needOverflow} は親が自分の到達範囲を求めるか（前回の層から写すときは作り直すチャンクの到達範囲を作らない）。
     * {@code [wTop, wBot]} は子へ渡す窓（親の border-box の座標）で、一様なチャンクのうち断片の範囲が窓と交わらないものは組まない（M3d-1）。
     */
    private Flow buildChunkedFlow(LayoutFragment f, SceneLayer before, boolean childFlexGrid, boolean childBlocksFloat,
                                  boolean needOverflow, float wTop, float wBot) {
        int fcCount = f.flow != null ? f.flow.chunks.length : 0;
        List<ChunkEntry> entries = new ArrayList<>(fcCount + (f.oof != null ? f.oof.length : 0));
        float ox = f.insetLeft, oy = f.insetTop;
        Map<FlowChunk, SceneChunk> prevChunks = SceneNodes.chunkIndex(before);
        SceneChunk[] kept = fcCount > 0 ? new SceneChunk[fcCount] : null; // 使い回すチャンクと組まないチャンク
        float[][] chunkOverflow = fcCount > 0 ? new float[fcCount][] : null;
        Set<SceneChunk> consumed = null; // 使い回すチャンク（作るのは当たったときだけ）
        boolean rebuild = f.oof != null || router.hosted() != null || prevChunks == null, windowed = !SceneWindows.unbounded(wTop, wBot);
        for (int k = 0; k < fcCount; k++) {
            FlowChunk fc = f.flow.chunks[k];
            boolean uniform = f.flow.isUniformChunk(k);
            boolean canReuseChunk = uniform && fc.source != null && !latestBoxes.diverged(fc.source);
            SceneChunk same = canReuseChunk && prevChunks != null ? prevChunks.get(fc) : null;
            // 通す列の道の子を含むか、前に含んだチャンクは使い回さず、窓の外でも組む（M9-2 ①）
            boolean onPath = (same != null && same.routed) || router.wants(fc);
            float top = oy + f.flow.chunkY[k];
            if (!onPath && windowed && uniform && !SceneWindows.intersects(top + fc.top, top + fc.bottom, wTop, wBot)) {
                SceneChunk u = same != null && same.isUnbuilt() ? same
                        : unbuilt(f, k, canReuseChunk, prevChunks, childFlexGrid, childBlocksFloat, needOverflow, chunkOverflow);
                if (u != null) { // 窓の外（窓の外でも組む子があれば組む）
                    if (u == same) reusedChunks++;
                    kept[k] = u;
                    if (chunkOverflow[k] == null) chunkOverflow[k] = u.overflow;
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
        PrevLayers kidsIdx = rebuild ? PrevLayers.of(before, consumed, true) : null;
        for (int k = 0; k < fcCount; k++) {
            FlowChunk fc = f.flow.chunks[k];
            boolean uniform = f.flow.isUniformChunk(k);
            boolean canReuseChunk = uniform && fc.source != null && !latestBoxes.diverged(fc.source);
            if (kept[k] != null) {
                if (!kept[k].isUnbuilt()) {
                    reusedChunks++;
                    chunkOverflow[k] = kept[k].overflow;
                }
                entries.add(new ChunkEntry(kept[k], ox, oy + f.flow.chunkY[k]));
                continue;
            }
            // 組むチャンクの子を 1 段たどる（一様でない・display: contents の子を持つチャンクは子の子の断片も持つので部分木）
            if (uniform && !fc.source.hasContents()) latestBoxes.expand(fc.source);
            else latestBoxes.expandSubtree(f.box);
            int len = fc.frags.length;
            SceneLayer[] layers = new SceneLayer[len];
            float chunkOx = uniform ? ox : 0f;
            float chunkOy = uniform ? oy + f.flow.chunkY[k] : 0f;
            router.base(chunkOx, chunkOy);
            for (int i = 0; i < len; i++) {
                float lx = uniform ? fc.x[i] : ox + fc.x[i];
                float ly = uniform ? fc.y[i] : oy + f.flow.y(k, i);
                layers[i] = buildBlock(fc.frags[i], lx, ly, kidsIdx, childFlexGrid, childBlocksFloat, false,
                        wTop - (chunkOy + ly), wBot - (chunkOy + ly));
            }
            // 到達範囲は FlowChunk で決まるので、前回の同じ FlowChunk のチャンクが持っていればその値。無ければ親が求めるときだけ作る
            SceneChunk same = uniform && prevChunks != null ? prevChunks.get(fc) : null;
            float[] ov = same != null ? same.overflow : null;
            if (ov == null && uniform && needOverflow) ov = ScrollableOverflow.chunk(f, k, overflow, session);
            chunkOverflow[k] = ov;
            if (!uniform && len > SPLIT_OVER) { // 1 つの塊の流れ（flex・grid・表）: 描く順のまま 32 個ずつに分けて包含矩形を持たせる（M3b-4.26）
                for (int s = 0; s < len; s += SPLIT) {
                    SceneLayer[] part = Arrays.copyOfRange(layers, s, Math.min(len, s + SPLIT));
                    entries.add(new ChunkEntry(SceneChunk.of(null, part, null), chunkOx, chunkOy));
                }
                continue;
            }
            SceneChunk built = SceneChunk.of(canReuseChunk ? fc : null, layers, ScrollableOverflow.reusable(ov) ? ov : null);
            entries.add(new ChunkEntry(built, chunkOx, chunkOy));
        }
        router.base(0f, 0f);
        BoxNode legend = null;
        OofRoute[] hosted = router.hosted();
        if (f.oof != null || hosted != null) {
            latestBoxes.expandSubtree(f.box); // 流れの外の断片は部分木のどこの箱でも指し得る（窓の外の行の子孫も）
            Map<Object, Integer> order = SceneNodes.flowOrder(f.box, latestBoxes.of(f.box));
            for (PlacedFragment p : f.oof != null ? f.oof : NO_PLACED) {
                if (router.routedAway(p)) continue; // 道の上の重ねの文脈の層が置いた
                SceneLayer placed = buildOof(p, p.x(), p.y(), kidsIdx, childFlexGrid, childBlocksFloat, null);
                if (SceneNodes.renderedLegend(f.box, p)) legend = placed.box;
                insertOof(entries, placed, SceneNodes.orderOf(p.via(), placed, order), order);
            }
            for (OofRoute r : hosted != null ? hosted : OofRoute.NONE) { // 包含ブロックが通した流れの外の層（M9-2 ①）
                if (r.isPlaced()) continue; // 分割された主の先の断片が置いた
                SceneLayer placed = hostOof(r, kidsIdx, childFlexGrid, childBlocksFloat);
                insertOof(entries, placed, SceneNodes.orderOf(r.next.box, placed, order), order);
            }
        }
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

    /**
     * 流れ {@code f} のチャンク {@code k} を組まないチャンクにする（M3d-1）。窓の外でも組む子（{@link SceneNodes#buildsOffWindow}）があれば null。到達範囲は前回の同じ
     * {@code FlowChunk} のチャンクが持っていればその値、無ければ親が求めるときだけ作り、{@code chunkOverflow[k]} へも書く。
     */
    private SceneChunk unbuilt(LayoutFragment f, int k, boolean canReuseChunk, Map<FlowChunk, SceneChunk> prevChunks,
                               boolean childFlexGrid, boolean childBlocksFloat, boolean needOverflow, float[][] chunkOverflow) {
        FlowChunk fc = f.flow.chunks[k];
        BoxNode[] boxes = new BoxNode[fc.frags.length];
        for (int i = 0; i < boxes.length; i++) {
            BoxNode lb = latestBoxes.itemOf(fc.source, fc.frags[i].box, i);
            if (SceneNodes.buildsOffWindow(lb)) return null;
            boxes[i] = lb;
        }
        SceneChunk same = prevChunks != null ? prevChunks.get(fc) : null;
        float[] ov = same != null ? same.overflow : null;
        if (ov == null && needOverflow) ov = ScrollableOverflow.chunk(f, k, overflow, session);
        chunkOverflow[k] = ov;
        return SceneChunk.unbuilt(canReuseChunk ? fc : null, fc, boxes, ScrollableOverflow.reusable(ov) ? ov : null, unbuiltSource(),
                childFlexGrid, childBlocksFloat);
    }

    /** 主として通す列の項 {@code r} の流れの外の層を置く（M9-2 ①。位置は受けた項の値、間のスクロールは層が戻す）。 */
    private SceneLayer hostOof(OofRoute r, PrevLayers kidsIdx, boolean childFlexGrid, boolean childBlocksFloat) {
        r.markPlaced();
        return buildOof(r.placed, r.x, r.y, kidsIdx, childFlexGrid, childBlocksFloat, r.undo);
    }

    /**
     * 流れの外の断片 {@code p} の層（{@code (x, y)} は親の border-box の左上からの物理の位置。{@code undo} は戻すスクロールのコンテナ
     * {@link AnchorScroll#undone}。無ければ null）。
     */
    private SceneLayer buildOof(PlacedFragment p, float x, float y, PrevLayers kidsIdx,
                                boolean childFlexGrid, boolean childBlocksFloat, com.nishiyu.enderframelib.core.dom.node.HtmlNode[] undo) {
        BoxNode cb = p.frag().box;
        boolean tries = (cb != null && cb.style.rare.positionTryFallbacks != null && !cb.style.rare.positionTryFallbacks.isNone()) || p.follow() != null;
        SceneLayer placed = buildBlock(p.frag(), x, y, tries ? null : kidsIdx, childFlexGrid, childBlocksFloat, false,
                Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
        float[] m = p.margins();
        AnchorScroll follow = AnchorScroll.of(p.follow(), undo); // 論理の追従の入力を物理の枠へ（M8-8 ⑤）
        if (m == null && follow == null) return placed;
        float nmT = m != null ? m[0] : placed.mT, nmR = m != null ? m[1] : placed.mR;
        float nmB = m != null ? m[2] : placed.mB, nmL = m != null ? m[3] : placed.mL;
        StickyConstraint sticky = StickyConstraint.of(placed.style.typed(), nmT, nmR, nmB, nmL);
        return new SceneLayer(placed.nodeId, placed.x, placed.y, placed.w, placed.h,
                placed.transform, placed.clip, placed.corners, placed.effects, sticky,
                placed.ops(), placed.children, placed.box, placed.frag, placed.node, placed.style, placed.display,
                placed.bT, placed.bR, placed.bB, placed.bL, placed.pT, placed.pR, placed.pB, placed.pL,
                nmT, nmR, nmB, nmL, placed.collapsedBorders, placed.tableBorders, placed.scrollWidth, placed.scrollHeight, placed.lineHeight, placed.reach,
                placed.firstLine, placed.firstLineBgRect, null, follow, placed.stackingKind, placed.zIndex,
                placed.flags, placed.propagatedLayers, placed.routes, null);
    }

    /** 文書の順の番号 {@code at}（{@link SceneNodes#orderOf}。-1 なら末尾）の流れの外の層 {@code oof} を、チャンクの並びへ差し込む。 */
    private static void insertOof(List<ChunkEntry> entries, SceneLayer oof, int at, Map<Object, Integer> order) {
        if (at < 0) {
            entries.add(new ChunkEntry(SceneChunk.of(null, new SceneLayer[]{oof}), 0f, 0f));
            return;
        }
        for (int k = 0; k < entries.size(); k++) {
            ChunkEntry e = entries.get(k);
            SceneLayer[] ls = e.chunk.layers;
            int hit = -1;
            for (int i = 0; i < ls.length; i++) {
                if (SceneNodes.rankOf(ls[i], order) > at) {
                    hit = i;
                    break;
                }
            }
            if (hit == 0) {
                entries.add(k, new ChunkEntry(SceneChunk.of(null, new SceneLayer[]{oof}), 0f, 0f));
                return;
            }
            if (hit > 0) {
                SceneLayer[] merged = new SceneLayer[ls.length + 1];
                System.arraycopy(ls, 0, merged, 0, hit);
                merged[hit] = oof.withPosition(oof.x - e.cx, oof.y - e.cy);
                System.arraycopy(ls, hit, merged, hit + 1, ls.length - hit);
                entries.set(k, new ChunkEntry(SceneChunk.of(null, merged), e.cx, e.cy));
                return;
            }
        }
        entries.add(new ChunkEntry(SceneChunk.of(null, new SceneLayer[]{oof}), 0f, 0f));
    }

    private static boolean inlineFlow(Display d) {
        return d != null && d.outer() == Display.Outer.INLINE && d.inner() == Display.Inner.FLOW;
    }

}
