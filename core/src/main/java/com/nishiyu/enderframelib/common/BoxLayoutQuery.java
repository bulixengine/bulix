package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.api.dom.DOMRect;
import com.nishiyu.enderframelib.core.css.AtRuleProcessor;
import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.dom.node.LayoutQuery;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.SceneLocation;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.scene.TransformTree;
import com.nishiyu.enderframelib.core.paint.scene.SceneQuery;
import com.nishiyu.enderframelib.core.paint.scene.SceneWindows;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * 直近の描画シーン（{@link DisplayScene}）と {@link PropertyTrees} から {@link LayoutQuery} を答える。
 * スクロールだけの更新では {@link #invalidateDynamic} で動的状態と位置索引だけを捨て、シーン自体は作り直さない。
 */
public final class BoxLayoutQuery implements LayoutQuery {

    private final ScrollState scrollState;
    private final Runnable onScrollChanged;
    /** 今のフレームの変形の木（動いている錨の曲線と利用者の平行移動。当たり判定と同じ値。無ければ静的な木）。 */
    @Nullable
    private final java.util.function.Supplier<TransformTree> transforms;
    /** {@code scroll-behavior: smooth} の箱へのスクロールを減速して進める先（無ければ即時）。 */
    @Nullable
    private final SmoothScrolls smooth;
    private DisplayScene scene;
    private StyleSheet sheet;
    private int viewportW;
    private int viewportH;
    private Map<HtmlNode, SceneLocation> index;

    /**
     * @param onScrollChanged スクロール位置を変えたときに呼ぶ（位置の決め直しと描き直しを求める）
     */
    public BoxLayoutQuery(ScrollState scrollState, Runnable onScrollChanged) {
        this(scrollState, onScrollChanged, null, null);
    }

    /** @param transforms 今のフレームの変形の木（当たり判定と同じ値。補間の途中の {@code transform} を境界の矩形に入れる） */
    public BoxLayoutQuery(ScrollState scrollState, Runnable onScrollChanged, @Nullable java.util.function.Supplier<TransformTree> transforms,
                          @Nullable SmoothScrolls smooth) {
        this.scrollState = scrollState;
        this.onScrollChanged = onScrollChanged;
        this.transforms = transforms;
        this.smooth = smooth;
    }

    /** その箱が {@code scroll-behavior: smooth} で、減速して進める先があるか（CSSOM View §13）。 */
    private boolean smoothFor(HtmlNode node) {
        if (smooth == null) return false;
        // ビューポートはルート要素の scroll-behavior（CSSOM View §13。M8-23）
        SceneLocation box = locatedOf(node instanceof com.nishiyu.enderframelib.core.dom.node.HtmlDocument d
                && d.getDocumentElement() instanceof HtmlNode root ? root : node);
        return box != null && box.style() != null && box.style().typed().visual.scrollBehavior == com.nishiyu.enderframelib.core.css.model.PropertyKeywords.ScrollBehavior.SMOOTH;
    }

    /** 直近のフレームの結果（シーン・シート・ビューポート寸法）に差し替える。 */
    public void update(DisplayScene scene, StyleSheet sheet, int viewportW, int viewportH) {
        this.scene = scene;
        this.sheet = sheet;
        this.viewportW = viewportW;
        this.viewportH = viewportH;
        this.index = null;
    }

    /** スクロール量だけが変わったときに呼ぶ。シーンはそのまま使い回し、位置索引だけを次回の問い合わせで今のスクロール量から組み直す。 */
    public void invalidateDynamic() {
        this.index = null;
    }

    /**
     * 要素 {@code node} とその祖先（文書の根まで）の並び。シーンの問い（{@link SceneQuery#locate}）は組んでいないチャンクに要素がありうるかを
     * この並びと箱の木で決める（DOM を辿るのはホストの側。描画の型は DOM を読まない。M8-8 ②）。
     */
    public static HtmlNode[] pathOf(HtmlNode node) {
        int depth = 0;
        for (HtmlNode n = node; n != null; n = n.parent()) depth++;
        HtmlNode[] out = new HtmlNode[depth];
        int i = 0;
        for (HtmlNode n = node; n != null; n = n.parent()) out[i++] = n;
        return out;
    }

    private SceneLocation locatedOf(HtmlNode node) {
        if (scene == null || node == null) return null;
        PropertyTrees dyn = properties(); // 組むときの量の写し（M4-5a）
        if (index == null) index = SceneQuery.indexElements(scene, dyn);
        SceneLocation at = index.get(node);
        if (at == null && SceneWindows.hasUnbuilt(scene) && !node.isPseudoNode()) {
            // 窓の外の組んでいないチャンクの要素（M3d-1）: そのチャンクだけをその場で組んで引き、同じ索引の寿命の間は覚える
            at = SceneQuery.locate(scene, dyn, pathOf(node));
            if (at != null) index.put(node, at);
        }
        return at;
    }

    /** 今のスクロール量とビューポートと動いている姿勢のフレームの木。 */
    private PropertyTrees properties() {
        return PropertyTrees.of(scrollState.offsets(), viewportW, viewportH, transforms != null ? transforms.get() : null);
    }

    private static boolean positioned(SceneLocation box) {
        com.nishiyu.enderframelib.core.css.model.Position p = box.style() != null ? box.style().typed().box.position : null;
        return p != null && p != com.nishiyu.enderframelib.core.css.model.Position.STATIC;
    }

    @Nullable
    @Override
    public BoxMetrics metrics(HtmlNode node) {
        SceneLocation box = locatedOf(node);
        if (box == null || box.displayNone()) return null;
        HtmlNode offsetParent = null;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            SceneLocation ab = locatedOf(a);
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
                box.style() != null && box.style().facts().borderBox, box.isScrollContainer(), clips(box), box.isCollapsedTable(), offsetParent);
    }

    /** 枠の箱の 4 隅を、自分から根までの変形で前向きに写した外接矩形（変形が 1 つも無ければ箱の矩形のまま）。 */
    @Nullable
    @Override
    public float[] boundingRect(HtmlNode node) {
        SceneLocation box = locatedOf(node);
        if (box == null || box.displayNone()) return null;
        float fx0 = box.x(), fy0 = box.y(), fx1 = box.x() + box.w(), fy1 = box.y() + box.h();
        if (box.layer().columnSlice()) { // 段組の列ごとに切り出した断片: 全部の断片の矩形を合わせる（M3c）
            for (SceneLocation f : SceneQuery.locateAll(scene, properties(), pathOf(node))) {
                fx0 = Math.min(fx0, f.x());
                fy0 = Math.min(fy0, f.y());
                fx1 = Math.max(fx1, f.x() + f.w());
                fy1 = Math.max(fy1, f.y() + f.h());
            }
        }
        double[] xs = {fx0, fx1, fx1, fx0};
        double[] ys = {fy0, fy0, fy1, fy1};
        float[] pose = new float[TransformTree.POSE];
        TransformTree tree = properties().transform;
        boolean transformed = false;
        for (HtmlNode a = node; a != null; a = a.parent()) {
            SceneLocation at = a == node ? box : locatedOf(a);
            if (at == null) continue;
            SceneLayer layer = at.layer();
            if (!tree.local(layer, pose)) continue; // 今の姿勢は変形の木の 1 つの口（当たり判定と同じ。M3d-4）
            TransformTree.forward(xs, ys, at.x(), at.y(), layer.w, layer.h, pose);
            transformed = true;
        }
        if (!transformed) return new float[] {fx0, fy0, fx1 - fx0, fy1 - fy0};
        double x0 = Math.min(Math.min(xs[0], xs[1]), Math.min(xs[2], xs[3])), x1 = Math.max(Math.max(xs[0], xs[1]), Math.max(xs[2], xs[3]));
        double y0 = Math.min(Math.min(ys[0], ys[1]), Math.min(ys[2], ys[3])), y1 = Math.max(Math.max(ys[0], ys[1]), Math.max(ys[2], ys[3]));
        return new float[] {(float) x0, (float) y0, (float) (x1 - x0), (float) (y1 - y0)};
    }

    /**
     * 節の曲線（遷移・キーフレーム）を変形の木の時刻で引いた値（境界の矩形と同じ曲線・同じ時刻）。自分の曲線が文字色を動かしていなければ、色を
     * 継いだ祖先の動いている文字色を継ぐ（描画の文字と同じ規則。文字色の遷移を宣言した祖先より先へは届かない。M9-4 ②）。
     */
    @Nullable
    @Override
    public Moving moving(HtmlNode node) {
        TransformTree tree = properties().transform;
        if (tree.motion().isEmpty()) return null;
        Moving own = ownMoving(node, tree);
        if (own != null && (own.channels() & AnimationSpec.CH_COLOR) != 0) return own;
        SceneLocation box = locatedOf(node);
        if (box == null || box.style() == null) return own;
        int color = box.style().typed().inheritedPaint.color;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            SceneLocation at = locatedOf(a);
            if (at == null || at.style() == null || at.style().typed().inheritedPaint.color != color) break;
            Moving m = ownMoving(a, tree);
            if (m != null && (m.channels() & AnimationSpec.CH_COLOR) != 0) {
                return own != null ? new Moving(own.channels() | AnimationSpec.CH_COLOR, own.opacity(), own.tx(), own.ty(), own.sx(), own.sy(),
                        own.rotateDeg(), own.skewDeg(), m.color(), own.bgColor())
                        : new Moving(AnimationSpec.CH_COLOR, 1f, 0f, 0f, 1f, 1f, 0f, 0f, m.color(), 0);
            }
            if (com.nishiyu.enderframelib.core.css.TransitionStarts.declares(at.style().typed().visual)) break;
        }
        return own;
    }

    /** 節 {@code node} 自身の曲線の値（無い・何も動かしていなければ null）。 */
    @Nullable
    private Moving ownMoving(HtmlNode node, TransformTree tree) {
        com.nishiyu.enderframelib.core.css.MotionCurve c =
                tree.motion().curve(com.nishiyu.enderframelib.core.paint.scene.MotionFrame.keyOf(node.paintHandle(), 0));
        if (c == null) return null;
        SceneLocation box = locatedOf(node);
        if (box == null || box.displayNone() || box.style() == null || box.layer().node != node) return null;
        SceneLayer layer = box.layer();
        AnimationSpec spec = c.animation() != null ? layer.anchorAnimation() : null;
        int channels = c.channelsAt(tree.timeMs(), spec);
        if (channels == 0) return null;
        com.nishiyu.enderframelib.core.css.Style st = box.style().typed();
        var tr = layer.transform;
        Moving[] out = new Moving[1];
        c.sample(tree.timeMs(), com.nishiyu.enderframelib.core.css.Style.num(st.visual.opacity, 1f),
                tr != null ? tr.tx() : 0f, tr != null ? tr.ty() : 0f, tr != null ? tr.sx() : 1f, tr != null ? tr.sy() : 1f,
                tr != null ? tr.rotate() : 0f, tr != null ? tr.skew() : 0f, st.inheritedPaint.color, st.backgroundColor(),
                layer.w, layer.h, spec, true, true,
                (op, tx, ty, sx, sy, rot, skew, col, bg) -> out[0] = new Moving(channels, op, tx, ty, sx, sy, rot, skew, col, bg));
        return out[0];
    }

    private static boolean clips(SceneLocation box) {
        return box.style() != null && (box.style().overflowX().clips() || box.style().overflowY().clips());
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
        BoxMetrics m = metrics(node);
        if (m == null || !m.scrolls()) return;
        float nx = Math.clamp(Float.isNaN(x) ? 0 : x, 0, m.maxScrollX());
        float ny = Math.clamp(Float.isNaN(y) ? 0 : y, 0, m.maxScrollY());
        if (smoothFor(node)) { // 目標だけを置き、ビューの時刻で毎フレーム近づける（読み出しは途中の位置）
            smooth.scrollTo(node, nx, ny, m.maxScrollX(), m.maxScrollY());
            onScrollChanged.run();
            return;
        }
        if (smooth != null) smooth.cancel(node); // 即時のスクロールは、動いている最中の減速を上書きする
        if (nx == scrollState.getScrollX(node) && ny == scrollState.getScrollY(node)) return;
        scrollState.setScroll(node, nx, ny);
        invalidateDynamic();
        onScrollChanged.run();
    }

    @Override
    public void scrollIntoView(HtmlNode node) {
        SceneLocation target = locatedOf(node);
        if (target == null) return;
        float ex = target.x();
        float ey = target.y();
        float ew = target.w();
        boolean changed = false;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            SceneLocation ab = locatedOf(a);
            BoxMetrics m = ab != null ? metrics(a) : null;
            if (m == null || !m.scrolls()) continue;
            float curX = scrollState.getScrollX(a);
            float curY = scrollState.getScrollY(a);
            float top = m.y() + m.bT();
            float left = m.x() + m.bL();
            float right = left + m.clientWidth();
            float nextY = Math.clamp(curY + (ey - top), 0, m.maxScrollY());
            float dx = 0;
            if (ex < left) dx = ex - left;
            else if (ex + ew > right) dx = Math.min(ex + ew - right, ex - left);
            float nextX = Math.clamp(curX + dx, 0, m.maxScrollX());
            if (nextX != curX || nextY != curY) {
                if (smoothFor(a)) smooth.scrollTo(a, nextX, nextY, m.maxScrollX(), m.maxScrollY());
                else scrollState.setScroll(a, nextX, nextY);
                changed = true;
            }
            ex -= nextX - curX;
            ey -= nextY - curY;
        }
        if (changed) {
            invalidateDynamic();
            onScrollChanged.run();
        }
    }

    @Override
    public DOMRect visibleRect(HtmlNode node, @Nullable HtmlNode scrollRoot) {
        BoxMetrics m = metrics(node);
        if (m == null) return DOMRect.EMPTY;
        DOMRect rect = new DOMRect(m.x(), m.y(), m.w(), m.h());
        boolean reachedRoot = scrollRoot == null;
        for (HtmlNode a = node.parent(); a != null && !rect.isEmpty(); a = a.parent()) {
            BoxMetrics am = metrics(a);
            if (am == null) continue;
            if (a == scrollRoot) {
                rect = rect.intersect(new DOMRect(am.x() + am.bL(), am.y() + am.bT(), am.clientWidth(), am.clientHeight()));
                reachedRoot = true;
                break;
            }
            if (am.clips()) {
                rect = rect.intersect(new DOMRect(am.x() + am.bL(), am.y() + am.bT(), am.clientWidth(), am.clientHeight()));
            }
        }
        if (!reachedRoot) return DOMRect.EMPTY;
        if (scrollRoot == null) rect = rect.intersect(new DOMRect(0, 0, viewportW, viewportH));
        return rect;
    }

    @Override
    public boolean matchMedia(String query) {
        return sheet != null && AtRuleProcessor.evaluateMediaQuery(query, sheet.mediaEnvironment());
    }

    @Override
    public int viewportWidth() {
        return viewportW;
    }

    @Override
    public int viewportHeight() {
        return viewportH;
    }
}
