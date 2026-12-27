package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.box.BoxKind;
import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.box.Display;
import io.github.bulixengine.core.css.ComputedStyle;
import io.github.bulixengine.core.css.WritingModes;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.layout.fragment.BoxGeometry;
import io.github.bulixengine.core.layout.fragment.FlowChunk;
import io.github.bulixengine.core.layout.fragment.InlineFlow;
import io.github.bulixengine.core.layout.fragment.LayoutFragment;
import io.github.bulixengine.core.layout.fragment.LayoutSession;
import io.github.bulixengine.core.layout.fragment.LineFragment;
import io.github.bulixengine.core.layout.fragment.LinePiece;
import io.github.bulixengine.core.layout.fragment.WritingModeConverter;
import io.github.bulixengine.core.layout.fragment.ScrollableOverflow;
import io.github.bulixengine.core.layout.fragment.TableBorderPaint;
import io.github.bulixengine.core.layout.fragment.TableBorders;
import io.github.bulixengine.core.layout.model.ScrollOffsets;
import io.github.bulixengine.core.layout.model.ScrollPositions;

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
    private boolean viewportScrollbars = true;
    private int prevVw = -1, prevVh = -1;
    /** 組んでいないチャンクを読み手が組む文脈（命令の口とビューポートが同じなら前の値）。 */
    private UnbuiltSource unbuiltSource;

    // ---- 1 回の構築の間だけ使う作業領域 ----
    private final LatestBoxes latestBoxes = new LatestBoxes();
    /** 流れの外の層を描く順の親へ通す作業領域（M9-2 ①）。 */
    private final OofRouter router = new OofRouter();
    private final OofHosting oofHosting = new OofHosting(this, router, latestBoxes);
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

    /** ビューポートのスクロールバーを描くか（{@link DisplayScene#viewportScrollbars}。変えれば次の {@link #emit} が新しいシーンを返す）。 */
    public void viewportScrollbars(boolean on) {
        viewportScrollbars = on;
    }

    /** 前回のシーンを捨て、次の {@link #emit} で全部の層を作り直す（描画命令が装置の画素比などに依るとき）。 */
    public void invalidate() {
        prevScene = null;
        prevVw = prevVh = -1;
    }

    /** 層の包含矩形に命令の塗る範囲を足す作業用の読み手と矩形（M3b-4c-2b-2c。層を作るたびに作らない。このエミッタの作る層だけが使う）。 */
    private final DrawOps.Cursor inkCursor = new DrawOps.Cursor();
    private final float[] inkBounds = new float[4];

    DrawOps.Cursor inkCursor() { return inkCursor; }

    float[] inkBounds() { return inkBounds; }

    /** 作っている層 {@code layer} の描画の中身（自分を描かない層・命令の口が無ければ断片だけの {@code runs}）。{@link SceneLayer} のコンストラクタが呼ぶ。 */
    DrawOps opsFor(SceneLayer layer, DrawOps runs) {
        if (opsSource == null || !layer.hasNode()) return runs; // 節を出す箱は錨の命令を持つ（自分を描かない節の箱も。M9-2G）
        // 文書の根の箱（ビューポート）は自分を描かない: 走査はキャンバスを描く（M8-23 でビューポートの大きさの箱になり、作るだけの命令が毎回の組み直しで掛かった）
        if (layer.def.role() == io.github.bulixengine.core.dom.element.ElementRole.DOCUMENT) return runs;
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

    /** 直近の組み立てで、流れの外の層を振り分け・差し込むために比べた回数（M9-2B。子と項の数に比例する）。 */
    public long routeVisits() { return router.visits(); }

    /** 直近の組み立てで、流れの外の層の項の列と表に確保した要素の枠の数（M9-2B。項の数に比例する）。 */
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
        this.vw = viewportW;
        this.vh = viewportH;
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
        OofRoute[] originated = null; // 道の上の層へ通す自分の流れの外の断片（M9-2 ①）
        if (f.oof != null && !isText) {
            latestBoxes.expandSubtree(b); // 流れの外の断片と道は部分木のどこの箱でも指し得る
            originated = OofRouter.originate(f, display, frame, latestBoxes);
        }
        // 流れは文字を含んでも塊ごとに組む（M8-24）。行だけの箱と縦書きは子の全てを 1 度に組む
        boolean chunked = !isText && !vertical && f.lines == null;
        // 行の中の断片は部分木のどこの箱でも指し得る（LatestBoxes）。流れのチャンクは組むときに 1 段ずつたどる
        if (!chunked) latestBoxes.expandSubtree(b);
        PrevLayers kidsIdx = sameDisplay && !chunked ? PrevLayers.of(before, null, false) : null;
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
            SceneInlineBuilder.Draft text = new SceneInlineBuilder.Draft();
            SceneInlineBuilder.lines(new InlineDrafts(text, session), lb, f.lines, f.insetLeft, f.insetTop, frame, kidsIdx, null, // 断片は層自身から（SceneLayer#runsFromSelf）
                    0f, this, session, childFlexGrid, childBlocksFloat);
            SceneLayerProps.Computed p = SceneLayerProps.compute(lb, SceneNodes.defOf(b), style, display, pw, ph,
                    bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL,
                    anonymous, interactive, parentInFlexOrGrid, parentBlocksFloat,
                    SceneChildren.EMPTY, isRoot, vw, vh);
            builtLayers++;
            return new SceneLayer(x, y, pw, ph, p.transform(), p.clip(), p.corners(),
                    p.effects(), p.sticky(), DrawOps.EMPTY, SceneChildren.EMPTY, lb, f, node, style, display,
                    bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL, collapsedBorders, tableBorders, scrollWidth, scrollHeight, lineHeight, reach,
                    text.runs.isEmpty() ? SceneLayer.NO_RUNS : text.runs.toArray(SceneLayer.NO_RUNS),
                    null, p.kind(), p.zIndex(), p.layerFlags(), p.propagatedLayers(), null, this);
        }

        // 子へ渡す窓（M3d-1）: スクロールコンテナは自分のスクロール量で決め、子を動かして描く層と流れでない並びは窓を外す
        boolean scroller = windows && chunked && SceneWindows.scrolls(lb.style, b);
        boolean own = scroller || !chunked || SceneWindows.movesChildren(lb.style) || lb.def.role() == io.github.bulixengine.core.dom.element.ElementRole.SCENE_PANEL; // 3D の板は 2D の位置に描かない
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
        float[][] chunkOverflow = null;
        router.enter(in, originated, b);
        int awayFlag = OofRouter.withBase(originated) ? SceneLayer.FLAG_PLACES_OOF_AWAY : 0; // 子の原点を位置の基準にする（M9-2C）
        // 内容のインラインの寸法（% の基準。縦書きでは物理の上下の縁を引く）
        float cbw = vertical ? f.width - bT - pT - pB - bB : f.width - bL - pL - pR - bR;
        if (chunked) {
            Flow flow = buildChunkedFlow(f, lb, display, cbw, sameDisplay ? before : null, childFlexGrid, childBlocksFloat, Float.isNaN(scrollWidth), cTop, cBot);
            sceneChildren = flow.children();
            chunkOverflow = flow.overflow();
        } else {
            InlineDrafts kids = new InlineDrafts(b.flow.size(), latestBoxes, cbw, session);
            if (f.lines != null) kids.all(b, lb);
            else kids.cover(b.flow);
            Map<BoxNode, List<OofRoute>> inlineHosted = router.throughInlines(); // 行の中のインラインの箱を通る項（M9-2C）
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
            sceneChildren = SceneInlineBuilder.freezeChildren(kids.children, display, vw, vh, this).withLegend(legend);
        }
        router.exit();
        OofRoute[] routes = OofRoute.kept(in);

        if (Float.isNaN(scrollWidth)) {
            float[] ov = reach = ScrollableOverflow.of(f, overflow, session, chunkOverflow);
            scrollWidth = WritingModeConverter.width(wm, ov[0], ov[1]);
            scrollHeight = WritingModeConverter.height(wm, ov[0], ov[1]);
        }
        if (sceneChildren.unbuiltBelow) sceneChildren = sceneChildren.withWindow(new SceneWindow(cTop, cBot, own, scroller));
        SceneLayerProps.Computed p = SceneLayerProps.compute(lb, SceneNodes.defOf(b), style, display, pw, ph,
                bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL,
                anonymous, interactive, parentInFlexOrGrid, parentBlocksFloat,
                sceneChildren, isRoot, vw, vh);
        builtLayers++;
        return new SceneLayer(x, y, pw, ph, p.transform(), p.clip(), p.corners(),
                p.effects(), p.sticky(), DrawOps.EMPTY, sceneChildren, lb, f, node, style, display,
                bT, bR, bB, bL, pT, pR, pB, pL, mT, mR, mB, mL, collapsedBorders, tableBorders, scrollWidth, scrollHeight, lineHeight, reach,
                SceneLayer.NO_RUNS, null, p.kind(), p.zIndex(), p.layerFlags() | awayFlag, p.propagatedLayers(), routes, this);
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
        if (before == null || before.box == lb || !fc.hasInline()) return true;
        for (LayoutFragment c : fc.frags) {
            if (c.box != null || c.lines == null) continue;
            if (c == first || before.box.firstLine() != lb.firstLine()) return false;
            for (LineFragment l : c.lines) if (l.cut() != null) return false;
        }
        return true;
    }

    /**
     * 流れの子を塊ごとに組む。チャンクは {@code FlowChunk ==} で前回のものを使い回し（§2.3）、前回の子を引く表は作り直すチャンクの分だけ作る
     * （使い回すチャンクの子は引かれない。M3b-4c-2b-3a）。使い回すチャンクが無ければ子を前回と同じ順に引き、表は外れたときだけ作る
     * （1 つの塊の流れ。{@link PrevLayers}。M3b-4.27b）。{@code before} は親の {@code display} が前回と同じときの前回の層（違えば null）。
     * {@code needOverflow} は親が自分の到達範囲を求めるか（前回の層から写すときは作り直すチャンクの到達範囲を作らない）。
     * {@code [wTop, wBot]} は子へ渡す窓（親の border-box の座標）で、箱だけの塊のうち断片の範囲が窓と交わらないものは組まない（M3d-1）。
     * 行を含む塊の層も塊の原点からの座標で持つので、前の行の高さが変わっても、後ろの塊は位置だけを替えて使い回す（M8-24。以前は流れに文字が
     * 1 つでもあれば、持ち主の全ての子を組み直した）。
     */
    private Flow buildChunkedFlow(LayoutFragment f, BoxNode lb, Display display, float cbw, SceneLayer before, boolean childFlexGrid,
                                  boolean childBlocksFloat, boolean needOverflow, float wTop, float wBot) {
        int fcCount = f.flow != null ? f.flow.chunks.length : 0;
        ArrayList<ChunkEntry> entries = new ArrayList<>(fcCount + (f.oof != null ? f.oof.length : 0));
        float ox = f.insetLeft, oy = f.insetTop;
        SceneNodes.ChunkIndex prevChunks = SceneNodes.chunkIndex(before);
        SceneChunk[] kept = fcCount > 0 ? new SceneChunk[fcCount] : null; // 使い回すチャンクと組まないチャンク
        // チャンクごとの到達範囲は 2 つ以上のチャンクの流れだけ持つ（1 つなら親が流れの子をその場でたどる。{@link ScrollableOverflow#of}。M8-22:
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
            // 通す列の道の子を含むか、前に含んだチャンクは使い回さず、窓の外でも組む（M9-2 ①）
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
        Map<BoxNode, List<OofRoute>> inlineHosted = router.throughInlines(); // 行の中のインラインの箱を通る項（M9-2C）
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
                InlineDrafts in = new InlineDrafts(fc.frags.length, latestBoxes, cbw, session);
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
            if ((!uniform || inline) && len > SPLIT_OVER) { // 1 つの塊の流れ（flex・grid・表・長い行の連なり）: 描く順のまま 32 個ずつに分けて包含矩形を持たせる（M3b-4.26）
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
            InlineDrafts in = new InlineDrafts(f.box.flow.size(), latestBoxes, cbw, session);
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
        return SceneInlineBuilder.freeze(in.children, display, vw, vh, this);
    }

    /**
     * 流れ {@code f} のチャンク {@code k} を組まないチャンクにする（M3d-1）。窓の外でも組む子（{@link SceneNodes#buildsOffWindow}）があれば null。到達範囲は前回の同じ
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
