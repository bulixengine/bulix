package io.github.bulixengine.common.view;

import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.core.css.AtRuleProcessor;
import io.github.bulixengine.core.css.StyleSheet;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.dom.node.LayoutQuery;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.DisplayScene;
import io.github.bulixengine.core.paint.scene.PanelHits;
import io.github.bulixengine.core.paint.scene.PropertyTrees;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.paint.scene.TransformTree;
import io.github.bulixengine.core.paint.scene.SceneQuery;
import io.github.bulixengine.core.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.scene3d.ViewportSnapshot;
import org.jetbrains.annotations.Nullable;

/**
 * CSSOM View の問い（{@link LayoutQuery}）に答える。答える面は {@link Frame}（{@link EngineView#queryFrame}。M8-21・決定 DP）: 論理のスレッドの
 * 上の問いには、ビューが未反映の変更（DOM・スタイル・対話状態）をフレームと同じ経路で組んでから今のシーンと木を渡し、ほかのスレッドの問いには
 * 確定したフレームのシーンと木を渡す。要素の位置は全層の索引を作らず、根から問いの要素への道を節の番号の範囲で絞って引く（{@link SceneQuery#locate}。
 * 費用は道の深さ × 道の上のチャンクの数で、文書の大きさに比例しない）。シーンも索引も持たない（問いごとに面を読む）。
 */
public final class BoxLayoutQuery implements LayoutQuery {

    /**
     * 問いに答える面: シーンと、そのスクロール量・ビューポート・今の変形（補間の途中の姿勢と利用者の平行移動。当たり判定と同じ値）の木と、
     * メディアクエリを評価するシート（無ければ null）と、3D のワールドの写し（板の中の要素の画面の位置を答える。P6c）。
     */
    public record Frame(DisplayScene scene, PropertyTrees trees, @Nullable StyleSheet sheet, Scene3DSnapshots worlds) { }

    private final ScrollState scrollState;
    private final Runnable onScrollChanged;
    /** 問いに答える面（まだシーンが無ければ null を返す）。 */
    private final java.util.function.Supplier<Frame> frames;
    /** {@code scroll-behavior: smooth} の箱へのスクロールを減速して進める先（無ければ即時）。 */
    @Nullable
    private final SmoothScrolls smooth;

    /**
     * @param onScrollChanged スクロール位置を変えたときに呼ぶ（スクロール量だけの位置の決め直しと描き直しを求める）
     * @param frames          問いに答える面
     */
    public BoxLayoutQuery(ScrollState scrollState, Runnable onScrollChanged, java.util.function.Supplier<Frame> frames, @Nullable SmoothScrolls smooth) {
        this.scrollState = scrollState;
        this.onScrollChanged = onScrollChanged;
        this.frames = frames;
        this.smooth = smooth;
    }

    /** その箱が {@code scroll-behavior: smooth} で、減速して進める先があるか（CSSOM View §13）。 */
    private boolean smoothFor(Frame f, HtmlNode node) {
        if (smooth == null) return false;
        // ビューポートはルート要素の scroll-behavior（CSSOM View §13。M8-23）
        SceneLocation box = locatedOf(f, node instanceof io.github.bulixengine.core.dom.node.HtmlDocument d
                && d.getDocumentElement() instanceof HtmlNode root ? root : node);
        return box != null && box.style() != null && box.style().typed().visual.scrollBehavior == io.github.bulixengine.core.css.model.PropertyKeywords.ScrollBehavior.SMOOTH;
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

    /**
     * シーン {@code scene} の上の要素 {@code node} の解決済みの位置・大きさ（無ければ null）。節の番号はホストの側で読んで渡す（描画の型は DOM を
     * 読まない。番号の無い節は絞らずに探す）。
     */
    @Nullable
    public static SceneLocation locate(DisplayScene scene, PropertyTrees trees, HtmlNode node) {
        if (scene == null || node == null) return null;
        return SceneQuery.locate(scene, trees, pathOf(node), numberOf(node));
    }

    /** {@code node} の層の全部（段組の列ごとに切り出した断片。{@code Inspector} の断片。M6f-4C）。 */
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
        io.github.bulixengine.core.css.model.Position p = box.style() != null ? box.style().typed().box.position : null;
        return p != null && p != io.github.bulixengine.core.css.model.Position.STATIC;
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
                box.style() != null && box.style().facts().borderBox, box.isScrollContainer(), clips(box), box.isCollapsedTable(), offsetParent);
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
        if (box.layer().columnSlice()) { // 段組の列ごとに切り出した断片: 全部の断片の矩形を合わせる（M3c）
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
     * 継いだ祖先の動いている文字色を継ぐ（描画の文字と同じ規則。文字色の遷移を宣言した祖先より先へは届かない。M9-4 ②）。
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
        int color = box.style().typed().inheritedPaint.color;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            SceneLocation at = locatedOf(f, a);
            if (at == null || at.style() == null || at.style().typed().inheritedPaint.color != color) break;
            Moving m = ownMoving(f, a, tree);
            if (m != null && (m.channels() & AnimationSpec.CH_COLOR) != 0) {
                return own != null ? new Moving(own.channels() | AnimationSpec.CH_COLOR, own.opacity(), own.tx(), own.ty(), own.sx(), own.sy(),
                        own.rotateDeg(), own.skewDeg(), m.color(), own.bgColor())
                        : new Moving(AnimationSpec.CH_COLOR, 1f, 0f, 0f, 1f, 1f, 0f, 0f, m.color(), 0);
            }
            if (io.github.bulixengine.core.css.TransitionStarts.declares(at.style().typed().visual)) break;
        }
        return own;
    }

    /** 節 {@code node} 自身の曲線の値（無い・何も動かしていなければ null）。 */
    @Nullable
    private static Moving ownMoving(Frame f, HtmlNode node, TransformTree tree) {
        io.github.bulixengine.core.css.MotionCurve c =
                tree.motion().curve(io.github.bulixengine.core.paint.scene.MotionFrame.keyOf(node.paintHandle(), 0));
        if (c == null) return null;
        SceneLocation box = locatedOf(f, node);
        if (box == null || box.displayNone() || box.style() == null || box.layer().node != node) return null;
        SceneLayer layer = box.layer();
        AnimationSpec spec = c.animation() != null ? layer.anchorAnimation() : null;
        int channels = c.channelsAt(tree.timeMs(), spec);
        if (channels == 0) return null;
        io.github.bulixengine.core.css.Style st = box.style().typed();
        var tr = layer.transform;
        Moving[] out = new Moving[1];
        c.sample(tree.timeMs(), io.github.bulixengine.core.css.Style.num(st.visual.opacity, 1f),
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
        Frame f = frames.get();
        BoxMetrics m = metrics(f, node);
        if (m == null || !m.scrolls()) return;
        float nx = Math.clamp(Float.isNaN(x) ? 0 : x, 0, m.maxScrollX());
        float ny = Math.clamp(Float.isNaN(y) ? 0 : y, 0, m.maxScrollY());
        if (smoothFor(f, node)) { // 目標だけを置き、ビューの時刻で毎フレーム近づける（読み出しは途中の位置）
            smooth.scrollTo(node, nx, ny, m.maxScrollX(), m.maxScrollY());
            onScrollChanged.run();
            return;
        }
        if (smooth != null) smooth.cancel(node); // 即時のスクロールは、動いている最中の減速を上書きする
        if (nx == scrollState.getScrollX(node) && ny == scrollState.getScrollY(node)) return;
        scrollState.setScroll(node, nx, ny);
        onScrollChanged.run();
    }

    @Override
    public void scrollIntoView(HtmlNode node) {
        Frame f = frames.get();
        SceneLocation target = locatedOf(f, node);
        if (target == null) return;
        float ex = target.x();
        float ey = target.y();
        float ew = target.w(), eh = target.h();
        boolean changed = false;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            if (a.is(ElementRole.SCENE_PANEL)) { // ここから外は、板を写した画面の矩形を、板を映す窓の祖先で寄せる（P6c）
                double[] xs = {ex, ex + ew, ex + ew, ex}, ys = {ey, ey, ey + eh, ey + eh};
                a = leavePanel(f, a, xs, ys);
                if (a == null) break;
                float[] r = TransformTree.hull(xs, ys);
                ex = r[0];
                ey = r[1];
                ew = r[2];
                eh = r[3];
            }
            BoxMetrics m = metrics(f, a);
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
                if (smoothFor(f, a)) smooth.scrollTo(a, nextX, nextY, m.maxScrollX(), m.maxScrollY());
                else scrollState.setScroll(a, nextX, nextY);
                changed = true;
            }
            ex -= nextX - curX;
            ey -= nextY - curY;
        }
        if (changed) onScrollChanged.run();
    }

    /** 見えている部分（{@code x, y, w, h}。祖先の切り取りと {@code scrollRoot}・ビューポートで切る）。見えなければ幅・高さ 0。並べていなければ null。 */
    @Nullable
    @Override
    public float[] visibleRect(HtmlNode node, @Nullable HtmlNode scrollRoot) {
        Frame f = frames.get();
        BoxMetrics m = metrics(f, node);
        if (m == null) return null;
        float[] rect = {m.x(), m.y(), m.w(), m.h()};
        boolean reachedRoot = scrollRoot == null;
        for (HtmlNode a = node.parent(); a != null && !empty(rect); a = a.parent()) {
            BoxMetrics am = metrics(f, a);
            if (am == null) continue;
            if (a == scrollRoot) {
                intersect(rect, am.x() + am.bL(), am.y() + am.bT(), am.clientWidth(), am.clientHeight());
                reachedRoot = true;
                break;
            }
            if (am.clips()) intersect(rect, am.x() + am.bL(), am.y() + am.bT(), am.clientWidth(), am.clientHeight());
            if (a.is(ElementRole.SCENE_PANEL) && !empty(rect)) {
                double[] xs = {rect[0], rect[0] + rect[2], rect[0] + rect[2], rect[0]}, ys = {rect[1], rect[1], rect[1] + rect[3], rect[1] + rect[3]};
                HtmlNode viewport = leavePanel(f, a, xs, ys);
                if (viewport == null) return new float[]{rect[0], rect[1], 0f, 0f};
                rect = TransformTree.hull(xs, ys);
                BoxMetrics vm = metrics(f, viewport);
                if (vm != null) intersect(rect, vm.x() + vm.bL(), vm.y() + vm.bT(), vm.clientWidth(), vm.clientHeight()); // 窓の外は映らない
                a = viewport;
                if (a == scrollRoot) {
                    reachedRoot = true;
                    break;
                }
            }
        }
        if (!reachedRoot) return null;
        if (scrollRoot == null) intersect(rect, 0, 0, f.trees().viewportW(), f.trees().viewportH());
        return rect;
    }

    private static boolean empty(float[] r) {
        return r[2] <= 0 || r[3] <= 0;
    }

    /** {@code r} を矩形との交わりにする（交わらなければ幅・高さ 0。左上は交わりの左上）。 */
    private static void intersect(float[] r, float x, float y, float w, float h) {
        float l = Math.max(r[0], x), t = Math.max(r[1], y);
        float rr = Math.min(r[0] + r[2], x + w), b = Math.min(r[1] + r[3], y + h);
        r[0] = l;
        r[1] = t;
        r[2] = rr > l && b > t ? rr - l : 0;
        r[3] = rr > l && b > t ? b - t : 0;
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
    static HtmlNode leavePanel(Frame f, HtmlNode panel, double[] xs, double[] ys) {
        ViewportSnapshot shown = panel.hasNodeId() ? f.worlds().viewportOf(panel.nodeId()) : null;
        SceneLayer layer = shown == null ? null : f.scene().layerByNodeId((int) shown.id());
        HtmlNode viewport = layer == null ? null : layer.element();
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
    static boolean transform(Frame f, HtmlNode a, double[] xs, double[] ys) {
        SceneLocation at = locate(f.scene(), f.trees(), a);
        float[] pose = new float[TransformTree.POSE];
        if (at == null || !f.trees().transform.local(at.layer(), pose)) return false; // 今の姿勢は変形の木の 1 つの口（当たり判定と同じ。M3d-4）
        TransformTree.forward(xs, ys, at.x(), at.y(), at.layer().w, at.layer().h, pose);
        return true;
    }
}
