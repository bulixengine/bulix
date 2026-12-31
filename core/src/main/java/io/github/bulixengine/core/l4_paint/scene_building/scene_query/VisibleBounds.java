package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 要素の、祖先の切り抜きとビューポートで切った後の見える範囲（BX-397）。公開のフレームの照会（{@code FrameSnapshot#visibleBounds}）と
 * {@code IntersectionObserver} の 2 つが、この 1 つの式を読む。
 *
 * <p>シーンの道（{@link SceneQuery#pathTo}）を要素から根へたどり、層ごとに、その層の座標のまま切ってから、今の姿勢（{@link TransformTree#local}）で
 * 外へ写す。どの祖先の {@code overflow} が掛かるかは描画・当たり判定と同じ {@link ClipScope} で決める（包含ブロックでない祖先の {@code overflow} は掛からない）。
 * 切り抜きは外接矩形で扱う: 角の丸み・{@code clip-path} の形・回した切り抜きは、見える画素を必ず含む矩形になる。3D の板の中の要素は、板を映す窓へ写して続ける。</p>
 *
 * <p>何が壊れていたか: 観測者の式は DOM の親をたどり、変形を無視して（{@code getBoundingClientRect} は変形を通す）包含ブロックでない祖先の
 * {@code overflow} も掛け、{@code clip-path} は掛けなかった。変形で画面へ入ってきた要素が見えないまま・切られない絶対配置の要素が隠れたままだった。</p>
 */
public final class VisibleBounds {
    /** 範囲の 4 隅（今たどっている層の座標）。 */
    private final double[] xs = new double[4], ys = new double[4];

    private VisibleBounds() { }

    /**
     * 道 {@code path}（根から要素まで）の最後の要素の見える範囲 {@code {x, y, w, h}}（ビューの左上からの CSS px。見えなければ幅・高さ 0）。
     *
     * @param worlds 3D の世界の写し（板の中の要素を写す。無ければ null）
     * @param root   切る祖先の内側の端（観測者の {@code root}。不透明な参照）。null ならビューポート
     * @return 道が空・{@code root} が要素を包まない・板が絵に出ていなければ null
     */
    @Nullable
    public static float[] of(DisplayScene scene, PropertyTrees properties, @Nullable Scene3DSnapshots worlds, List<SceneLocation> path,
                             @Nullable HtmlNode root) {
        if (path.isEmpty()) return null;
        return new VisibleBounds().walk(scene, PropertyTrees.orStatic(scene, properties), worlds, path, root);
    }

    private float[] walk(DisplayScene scene, PropertyTrees trees, Scene3DSnapshots worlds, List<SceneLocation> path, HtmlNode root) {
        float[] box = SceneQuery.borderBox(scene, trees, path);
        set(box[0], box[1], box[2], box[3]);
        float[] pose = new float[TransformTree.POSE];
        boolean cutting = true;
        for (int i = path.size() - 1, last = i; i >= 0; i--) {
            SceneLocation at = path.get(i);
            SceneLayer l = at.layer();
            if (i < last && takesClipOf(path.get(last).layer(), l)) { // 内側の層（last）が受ける切り抜きの出どころ
                if (root != null && l.node() == root) {
                    cut(at.x() + l.bL(), at.y() + l.bT(), at.x() + l.w - l.bR(), at.y() + l.h - l.bB());
                    cutting = false; // 外の切り抜きは見ず、座標だけを写す
                } else if (cutting) {
                    cutChildren(at);
                }
                last = i;
            }
            if (cutting && l.clip() != null) {
                float[] c = l.clip().bounds();
                cut(at.x() + c[0], at.y() + c[1], at.x() + c[2], at.y() + c[3]);
            }
            if (trees.transform.local(l, pose)) TransformTree.forward(xs, ys, at.x(), at.y(), l.w, l.h, pose);
            if (l.def().role() != ElementRole.SCENE_PANEL) continue;
            path = leavePanel(scene, trees, worlds, l.nodeId());
            if (path == null) return null;
            last = path.size() - 1; // 窓の層から、その文書の中の道を続ける
            SceneLocation window = path.get(last);
            SceneLayer w = window.layer();
            if (cutting) {
                cut(window.x() + w.bL() + w.pL(), window.y() + w.bT() + w.pT(), window.x() + w.w - w.bR() - w.pR(), window.y() + w.h - w.bB() - w.pB());
            }
            i = last + 1;
        }
        if (root != null) return cutting ? null : TransformTree.hull(xs, ys);
        cut(0, 0, trees.viewportW(), trees.viewportH());
        return TransformTree.hull(xs, ys);
    }

    /** 層 {@code inner} が受ける切り抜きの出どころが、祖先 {@code outer} か（{@link ClipScope}）。 */
    private static boolean takesClipOf(SceneLayer inner, SceneLayer outer) {
        return switch (ClipScope.of(inner)) {
            case FLOW -> true;
            case CONTAINING_BLOCK -> ClipScope.containsOof(outer, inner.isFixed());
            case VIEWPORT -> false;
        };
    }

    /** 祖先 {@code at} の子の切り抜き（枠の内側の辺。{@code SceneHitGeometry#withinChildClip} と同じ辺で、角の丸みは見ない）。 */
    private void cutChildren(SceneLocation at) {
        SceneLayer l = at.layer();
        if (l.def().role() == ElementRole.DOCUMENT || l.def().role() == ElementRole.TEXT || !l.clipsX() && !l.clipsY()) return;
        double far = Double.POSITIVE_INFINITY;
        cut(l.clipsX() ? at.x() + l.bL() : -far, l.clipsY() ? at.y() + l.bT() : -far,
                l.clipsX() ? at.x() + l.w - l.bR() : far, l.clipsY() ? at.y() + l.h - l.bB() : far);
    }

    /** 板 {@code panel} の中の 4 隅を、板を映す窓の文書の座標へ写し、窓までの道を返す（板が絵に出ていなければ null）。 */
    @Nullable
    private List<SceneLocation> leavePanel(DisplayScene scene, PropertyTrees trees, Scene3DSnapshots worlds, int panel) {
        ViewportSnapshot shown = worlds == null ? null : worlds.viewportOf(panel);
        List<SceneLocation> way = shown == null ? List.of() : SceneQuery.pathTo(scene, trees, (int) shown.id(), null);
        if (way.isEmpty()) return null;
        SceneLocation window = way.get(way.size() - 1);
        double[] p = new double[2];
        for (int i = 0; i < xs.length; i++) {
            if (!PanelHits.toScreen(window.layer(), window.x(), window.y(), shown, panel, xs[i], ys[i], p)) return null;
            xs[i] = p[0];
            ys[i] = p[1];
        }
        return way;
    }

    /** 今の範囲の外接矩形を矩形で切る（交わらなければ大きさ 0）。 */
    private void cut(double x0, double y0, double x1, double y1) {
        float[] r = TransformTree.hull(xs, ys);
        double l = Math.max(r[0], x0), t = Math.max(r[1], y0), w = Math.min(r[0] + r[2], x1) - l, h = Math.min(r[1] + r[3], y1) - t;
        boolean seen = w > 0 && h > 0;
        set(l, t, seen ? w : 0, seen ? h : 0);
    }

    private void set(double x, double y, double w, double h) {
        xs[0] = xs[3] = x;
        xs[1] = xs[2] = x + w;
        ys[0] = ys[1] = y;
        ys[2] = ys[3] = y + h;
    }
}
