package io.github.bulixengine.core.l5_host.live_view.node_geometry;

import io.github.bulixengine.core.l2_document.css.computed_style.DeclaredMotion;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.IntoView;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.SmoothScrolls;
import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import io.github.bulixengine.core.l2_document.css.stylesheet.AtRuleProcessor;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.ClipScope;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.PanelHits;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.Transform2D;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.VisibleBounds;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * CSSOM View の問い（{@link LayoutQuery}）に答える。答える面は {@link Frame}（{@code EngineView#queryFrame}。BX-352・決定 DP）: 論理のスレッドの
 * 上の問いには、ビューが未反映の変更（DOM・スタイル・対話状態）をフレームと同じ経路で組んでから今のシーンと木を渡し、ほかのスレッドの問いには
 * 確定したフレームのシーンと木を渡す。要素の位置は全層の索引を作らず、根から問いの要素への道を節の番号の範囲で絞って引く（{@link SceneQuery#locate}。
 * 費用は道の深さ × 道の上のチャンクの数で、文書の大きさに比例しない）。シーンも索引も持たない（問いごとに面を読む）。
 */
public final class BoxLayoutQuery implements LayoutQuery {

    /**
     * 問いに答える面: シーンと、そのスクロール量・ビューポート・今の変形（補間の途中の姿勢と利用者の平行移動。当たり判定と同じ値）の木と、
     * メディアクエリを評価するシート（無ければ null）と、3D のワールドの写し（板の中の要素の画面の位置を答える。BX-213J）。
     */
    public record Frame(DisplayScene scene, PropertyTrees trees, @Nullable StyleSheet sheet, Scene3DSnapshots worlds) { }

    /** 点に描かれた物を引く口（ビューの {@link ViewNodes} のうち、ここで使う分）。 */
    interface HitTest {
        @Nullable
        SceneHit hitTest(double pixelX, double pixelY);
    }

    private final ScrollState scrollState;
    private final Runnable onScrollChanged;
    /** 問いに答える面（まだシーンが無ければ null を返す）。 */
    private final java.util.function.Supplier<Frame> frames;
    /** {@code scroll-behavior: smooth} の箱へのスクロールを減速して進める先（無ければ即時）。 */
    @Nullable
    private final SmoothScrolls smooth;
    /** 点に当てる先（ビューの無い試験では null。{@code elementFromPoint} は何にも当たらない）。 */
    @Nullable
    private final HitTest hits;
    /** 範囲の文字の矩形を答える先（ビューの無い試験では null。{@code Range} の矩形は空）。 */
    @Nullable
    private final InputAnswers input;

    /**
     * @param onScrollChanged スクロール位置を変えたときに呼ぶ（スクロール量だけの位置の決め直しと描き直しを求める）
     * @param frames          問いに答える面
     * @param hits            点に当てる先（{@code elementFromPoint}）
     * @param input           入力の部品が答える口（{@code Range} の矩形）
     */
    public BoxLayoutQuery(ScrollState scrollState, Runnable onScrollChanged, java.util.function.Supplier<Frame> frames, @Nullable SmoothScrolls smooth,
                          @Nullable HitTest hits, @Nullable InputAnswers input) {
        this.scrollState = scrollState;
        this.onScrollChanged = onScrollChanged;
        this.frames = frames;
        this.smooth = smooth;
        this.hits = hits;
        this.input = input;
    }

    @Override
    public List<float[]> rangeRects(HtmlNode start, int startOffset, HtmlNode end, int endOffset) {
        TextRects by = input == null ? null : input.textRects();
        return by == null ? List.of() : by.rangeRects(start, startOffset, end, endOffset);
    }

    @Override
    @Nullable
    public HtmlNode nodeAt(double x, double y) {
        if (hits == null || frames.get() == null) return null; // 未反映の変更を組んでから当てる
        SceneHit hit = hits.hitTest(x, y);
        return hit == null ? null : hit.node();
    }

    /** その箱が {@code scroll-behavior: smooth} で、減速して進める先があるか（CSSOM View §13）。 */
    private boolean smoothFor(Frame f, HtmlNode node) {
        if (smooth == null) return false;
        // ビューポートはルート要素の scroll-behavior（CSSOM View §13。BX-356）
        SceneLocation box = locatedOf(f, node instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument d
                && d.getDocumentElement() instanceof HtmlNode root ? root : node);
        return box != null && box.style() != null && box.style().visual.scrollBehavior == io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.ScrollBehavior.SMOOTH;
    }

    /**
     * 要素 {@code node} とその祖先（文書の根まで）の並び。シーンの問い（{@link SceneQuery#locate}）は組んでいないチャンクに要素がありうるかを
     * この並びと箱の木で決める（DOM を辿るのはホストの側。描画の型は DOM を読まない。BX-330 ②）。
     */
    public static HtmlNode[] pathOf(HtmlNode node) {
        int depth = 0;
        for (HtmlNode n = node; n != null; n = n.parent()) depth++;
        HtmlNode[] out = new HtmlNode[depth];
        int i = 0;
        for (HtmlNode n = node; n != null; n = n.parent()) out[i++] = n;
        return out;
    }

    /**
     * シーン {@code scene} の上の要素 {@code node} の解決済みの位置・大きさ（無ければ null）。節の番号はホストの側で読んで渡す（描画の型は DOM を
     * 読まない。番号の無い節は絞らずに探す）。
     */
    @Nullable
    public static SceneLocation locate(DisplayScene scene, PropertyTrees trees, HtmlNode node) {
        if (scene == null || node == null) return null;
        return SceneQuery.locate(scene, trees, pathOf(node), numberOf(node));
    }

    /** {@code node} の層の全部（段組の列ごとに切り出した断片。{@code Inspector} の断片。BX-362C）。 */
    public static java.util.List<SceneLocation> locateAll(DisplayScene scene, PropertyTrees trees, HtmlNode node) {
        if (scene == null || node == null) return java.util.List.of();
        return SceneQuery.locateAll(scene, trees, pathOf(node), numberOf(node));
    }

    /** 節の番号（番号を振らずに読む。無ければ 0: シーンの問いは番号の範囲で絞らない）。 */
    private static int numberOf(HtmlNode node) {
        return node.hasNodeId() ? node.nodeId() : 0;
    }

    @Nullable
    private static SceneLocation locatedOf(@Nullable Frame f, HtmlNode node) {
        return f == null ? null : locate(f.scene(), f.trees(), node);
    }

    private static boolean positioned(SceneLocation box) {
        io.github.bulixengine.core.l2_document.css.keyword_types.Position p = box.style() != null ? box.style().box.position : null;
        return p != null && p != io.github.bulixengine.core.l2_document.css.keyword_types.Position.STATIC;
    }

    @Override
    public void settle() {
        frames.get();
    }

    @Nullable
    @Override
    public BoxMetrics metrics(HtmlNode node) {
        return metrics(frames.get(), node);
    }

    @Nullable
    private static BoxMetrics metrics(@Nullable Frame f, HtmlNode node) {
        SceneLocation box = locatedOf(f, node);
        if (box == null || box.displayNone()) return null;
        HtmlNode offsetParent = null;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            SceneLocation ab = locatedOf(f, a);
            if (ab != null && positioned(ab)) {
                offsetParent = a;
                break;
            }
        }
        return new BoxMetrics(box.x(), box.y(), box.w(), box.h(),
                box.bL(), box.bT(), box.bR(), box.bB(),
                box.pL(), box.pT(), box.pR(), box.pB(),
                box.mL(), box.mT(), box.mR(), box.mB(),
                box.scrollWidth(), box.scrollHeight(),
                box.style() != null && box.style().facts.borderBox, box.isScrollContainer(), clips(box), box.hasUsedEdges(), box.isCollapsedTable(), offsetParent);
    }

    /**
     * 枠の箱の 4 隅を、自分から根までの変形で前向きに写した外接矩形（変形が 1 つも無ければ箱の矩形のまま）。3D の板の中の要素は、板を写した画面の外接矩形
     * （板が絵に出ていなければ、板の中の位置の大きさ 0 の矩形）。
     */
    @Nullable
    @Override
    public float[] boundingRect(HtmlNode node) {
        Frame frame = frames.get();
        SceneLocation box = locatedOf(frame, node);
        if (box == null || box.displayNone()) return null;
        float fx0 = box.x(), fy0 = box.y(), fx1 = box.x() + box.w(), fy1 = box.y() + box.h();
        if (box.layer().columnSlice()) { // 段組の列ごとに切り出した断片: 全部の断片の矩形を合わせる（BX-185）
            for (SceneLocation f : SceneQuery.locateAll(frame.scene(), frame.trees(), pathOf(node), numberOf(node))) {
                fx0 = Math.min(fx0, f.x());
                fy0 = Math.min(fy0, f.y());
                fx1 = Math.max(fx1, f.x() + f.w());
                fy1 = Math.max(fy1, f.y() + f.h());
            }
        }
        double[] xs = {fx0, fx1, fx1, fx0};
        double[] ys = {fy0, fy0, fy1, fy1};
        boolean transformed = false;
        for (HtmlNode a = node; a != null; ) {
            transformed |= transform(frame, a, xs, ys);
            if (!a.is(ElementRole.SCENE_PANEL)) {
                a = a.parent();
                continue;
            }
            a = leavePanel(frame, a, xs, ys);
            if (a == null) return new float[] {fx0, fy0, 0f, 0f};
            transformed = true;
        }
        return transformed ? TransformTree.hull(xs, ys) : new float[] {fx0, fy0, fx1 - fx0, fy1 - fy0};
    }

    /**
     * 節の曲線（遷移・キーフレーム）を変形の木の時刻で引いた値（境界の矩形と同じ曲線・同じ時刻）。自分の曲線が文字色を動かしていなければ、色を
     * 継いだ祖先の動いている文字色を継ぐ（描画の文字と同じ規則。文字色の遷移を宣言した祖先より先へは届かない。BX-329 ②）。
     */
    @Nullable
    @Override
    public Moving moving(HtmlNode node) {
        Frame f = frames.get();
        if (f == null) return null;
        TransformTree tree = f.trees().transform;
        if (tree.motion().isEmpty()) return null;
        Moving own = ownMoving(f, node, tree);
        if (own != null && (own.channels() & AnimationSpec.CH_COLOR) != 0) return own;
        SceneLocation box = locatedOf(f, node);
        if (box == null || box.style() == null) return own;
        int color = box.style().inheritedPaint.color;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            SceneLocation at = locatedOf(f, a);
            if (at == null || at.style() == null || at.style().inheritedPaint.color != color) break;
            Moving m = ownMoving(f, a, tree);
            if (m != null && (m.channels() & AnimationSpec.CH_COLOR) != 0) {
                return own != null ? new Moving(own.channels() | AnimationSpec.CH_COLOR, own.opacity(), own.tx(), own.ty(), own.sx(), own.sy(),
                        own.rotateDeg(), own.skewDeg(), m.color(), own.bgColor())
                        : new Moving(AnimationSpec.CH_COLOR, 1f, 0f, 0f, 1f, 1f, 0f, 0f, m.color(), 0);
            }
            if (DeclaredMotion.transitions(at.style().visual)) break;
        }
        return own;
    }

    /** 節 {@code node} 自身の曲線の値（無い・何も動かしていなければ null）。 */
    @Nullable
    private static Moving ownMoving(Frame f, HtmlNode node, TransformTree tree) {
        io.github.bulixengine.core.l2_document.css.animation.MotionCurve c =
                tree.motion().curve(io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame.keyOf(node.paintHandle(), 0));
        if (c == null) return null;
        SceneLocation box = locatedOf(f, node);
        if (box == null || box.displayNone() || box.style() == null || box.layer().node() != node) return null;
        SceneLayer layer = box.layer();
        AnimationSpec spec = c.animation() != null ? layer.anchorAnimation() : null;
        int channels = c.channelsAt(tree.timeMs(), spec);
        if (channels == 0) return null;
        io.github.bulixengine.core.l2_document.css.computed_style.Style st = box.style();
        var tr = layer.transform();
        Moving[] out = new Moving[1];
        c.sample(tree.timeMs(), io.github.bulixengine.core.l2_document.css.computed_style.Style.num(st.visual.opacity, 1f),
                tr != null ? tr.tx() : 0f, tr != null ? tr.ty() : 0f, tr != null ? tr.sx() : 1f, tr != null ? tr.sy() : 1f,
                tr != null ? tr.rotate() : 0f, tr != null ? tr.skew() : 0f, st.inheritedPaint.color, st.backgroundColor(),
                Transform2D.refW(layer), Transform2D.refH(layer), spec, true, true,
                (op, tx, ty, sx, sy, rot, skew, col, bg) -> out[0] = new Moving(channels, op, tx, ty, sx, sy, rot, skew, col, bg));
        return out[0];
    }

    private static boolean clips(SceneLocation box) {
        return box.style() != null && (box.style().facts.overflowX.clips() || box.style().facts.overflowY.clips());
    }

    @Override
    public float scrollLeft(HtmlNode node) {
        return scrollState.getScrollX(node);
    }

    @Override
    public float scrollTop(HtmlNode node) {
        return scrollState.getScrollY(node);
    }

    @Override
    public void scrollTo(HtmlNode node, float x, float y) {
        Frame f = frames.get();
        BoxMetrics m = metrics(f, node);
        if (m == null || !m.scrolls()) return;
        if (move(f, node, Math.clamp(Float.isNaN(x) ? 0 : x, 0, m.maxScrollX()), Math.clamp(Float.isNaN(y) ? 0 : y, 0, m.maxScrollY()), m, "auto")) onScrollChanged.run();
    }

    /**
     * 箱 {@code node} を {@code (x, y)}（範囲に丸めてある）へ動かす。{@code behavior} が {@code "auto"} なら箱の {@code scroll-behavior} に従う。減速して動かすなら目標だけを
     * 置き、ビューの時刻で毎フレーム近づける（読み出しは途中の位置）。即時のスクロールは、動いている最中の減速を上書きする。動くか。
     */
    private boolean move(Frame f, HtmlNode node, float x, float y, BoxMetrics m, String behavior) {
        boolean there = x == scrollState.getScrollX(node) && y == scrollState.getScrollY(node);
        if (smooth != null && (behavior.equals("smooth") || behavior.equals("auto") && smoothFor(f, node))) {
            if (there && smooth.target(node) == null) return false;
            smooth.scrollTo(node, x, y, m.maxScrollX(), m.maxScrollY());
            return true;
        }
        if (smooth != null) smooth.cancel(node);
        if (there) return false;
        scrollState.setScroll(node, x, y);
        return true;
    }

    @Override
    public void scrollIntoView(HtmlNode node, ScrollIntoViewOptions options) {
        Frame f = frames.get();
        SceneLocation target = locatedOf(f, node);
        if (target == null || target.displayNone()) return;
        IntoView alignX = IntoView.of(options, target.style(), true), alignY = IntoView.of(options, target.style(), false);
        double left = target.x(), top = target.y(), right = left + target.w(), bottom = top + target.h();
        double[] xs = {left, right, right, left}, ys = {top, top, bottom, bottom}; // 要素の 4 隅。外へ出るたびに、出た箱の変形を通す
        boolean moved = false;
        for (HtmlNode a = node; ; ) {
            transform(f, a, xs, ys);
            a = a.is(ElementRole.SCENE_PANEL) ? leavePanel(f, a, xs, ys) : scroller(f, a); // 板から外は、板を映す窓の中の、板を写した矩形で続ける（BX-213J）
            if (a == null) break;
            BoxMetrics m = metrics(f, a);
            if (m == null || !m.scrolls()) continue;
            float[] r = TransformTree.hull(xs, ys);
            float fromX = scrollState.getScrollX(a), fromY = scrollState.getScrollY(a);
            float x = SmoothScrolls.snap(fromX + alignX.shift(r[0], r[2], m.x() + m.bL(), m.clientWidth()), m.maxScrollX());
            float y = SmoothScrolls.snap(fromY + alignY.shift(r[1], r[3], m.y() + m.bT(), m.clientHeight()), m.maxScrollY());
            moved |= move(f, a, x, y, m, options.getBehavior());
            for (int i = 0; i < xs.length; i++) {
                xs[i] -= x - fromX;
                ys[i] -= y - fromY;
            }
        }
        if (moved) onScrollChanged.run();
    }

    /**
     * 要素 {@code a} をスクロールで動かしうる、すぐ外側の祖先: 流れの中なら親、絶対配置と固定配置なら包含ブロック（その間のスクロールの箱は {@code a} を動かさない）。
     * 画面に固定した箱なら null。
     */
    @Nullable
    private static HtmlNode scroller(Frame f, HtmlNode a) {
        SceneLocation at = locatedOf(f, a);
        if (at == null || at.node() != a || !at.layer().isAbsolute()) return a.parent();
        boolean fixed = at.layer().isFixed();
        for (HtmlNode up = a.parent(); up != null; up = up.parent()) {
            if (up.parent() == null) return fixed ? null : up;
            SceneLocation box = locatedOf(f, up);
            if (box != null && !at.layer().isTopLayer() && ClipScope.containsOof(box.layer(), fixed)) return up;
        }
        return null;
    }

    /** 見えている部分（{@link VisibleBounds}）。見えなければ幅・高さ 0。並べていない・{@code scrollRoot} が要素を包まなければ null。 */
    @Nullable
    @Override
    public float[] visibleRect(HtmlNode node, @Nullable HtmlNode scrollRoot) {
        Frame f = frames.get();
        if (f == null || !node.hasNodeId()) return null;
        java.util.List<SceneLocation> path = SceneQuery.pathTo(f.scene(), f.trees(), node.nodeId(), node);
        if (path.isEmpty() || path.get(path.size() - 1).displayNone()) return null;
        return VisibleBounds.of(f.scene(), f.trees(), f.worlds(), path, scrollRoot);
    }

    @Override
    public boolean matchMedia(String query) {
        Frame f = frames.get();
        return f != null && f.sheet() != null && AtRuleProcessor.evaluateMediaQuery(query, f.sheet().mediaEnvironment());
    }

    @Override
    public int viewportWidth() {
        Frame f = frames.get();
        return f != null ? (int) f.trees().viewportW() : 0;
    }

    @Override
    public float devicePixelRatio() {
        Frame f = frames.get();
        return f != null && f.sheet() != null ? f.sheet().mediaEnvironment().resolution() : 1f;
    }

    @Override
    public int viewportHeight() {
        Frame f = frames.get();
        return f != null ? (int) f.trees().viewportH() : 0;
    }

    /**
     * 板 {@code panel} の中の文書の座標の点の列を、板を映す窓（{@code Scene3DSnapshots#viewportOf}）の要素の文書の座標へ写し、その要素を返す（外側の
     * 祖先はそこから続く）。板が絵に出ていなければ null。
     */
    public static HtmlNode leavePanel(Frame f, HtmlNode panel, double[] xs, double[] ys) {
        ViewportSnapshot shown = panel.hasNodeId() ? f.worlds().viewportOf(panel.nodeId()) : null;
        SceneLayer layer = shown == null ? null : f.scene().layerByNodeId((int) shown.id());
        HtmlNode viewport = layer == null ? null : layer.source().element();
        SceneLocation at = viewport == null ? null : locate(f.scene(), f.trees(), viewport);
        if (at == null) return null;
        double[] p = new double[2];
        for (int i = 0; i < xs.length; i++) {
            if (!PanelHits.toScreen(at.layer(), at.x(), at.y(), shown, panel.nodeId(), xs[i], ys[i], p)) return null;
            xs[i] = p[0];
            ys[i] = p[1];
        }
        return viewport;
    }

    /** 点の列を、要素 {@code a} の今の変形で前向きに写す（変形が無ければ何もしない）。写したか。 */
    public static boolean transform(Frame f, HtmlNode a, double[] xs, double[] ys) {
        SceneLocation at = locate(f.scene(), f.trees(), a);
        float[] pose = new float[TransformTree.POSE];
        if (at == null || !f.trees().transform.local(at.layer(), pose)) return false; // 今の姿勢は変形の木の 1 つの口（当たり判定と同じ。BX-280）
        TransformTree.forward(xs, ys, at.x(), at.y(), at.layer().w, at.layer().h, pose);
        return true;
    }
}
