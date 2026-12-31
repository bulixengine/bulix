package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PanelFace;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.PanelProjection;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneNodeSearch;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import java.util.ArrayList;
import java.util.List;

/**
 * 3D の板（BX-213J）の中の当たり判定: 点が窓 {@code <viewport-3d>} の中に落ちたら、点を通るレイが板の面と交わる所を板の座標へ写し、手前の板から順に、
 * 板の層を根にしたシーンの {@link SceneHitTest} で当てる。何にも当たらない板（{@code pointer-events: none}）は奥へ通し、板の手前にメッシュが
 * あれば当たらない（場面の当たり）。
 *
 * <p>板の要素は文書の左上（0, 0）に置いて組んであるので、板の中の位置は板の座標がそのまま文書の座標になる（{@link SceneQuery#locate} の値と
 * そのまま比べられる）。1 枚の板を何枚の窓が映していても、当たりは点が通った窓（{@link SceneHit#viewport}）で決まり、点の無い問い
 * （{@link #localCoords}・{@link #toScreen}）は {@code Scene3DSnapshots#viewportOf} の窓で写す。板の中に置いた窓は板を映さないので、入れ子は 1 段で
 * 終わる。状態は持たない。</p>
 */
public final class PanelHits {
    private PanelHits() { }

    /** 窓の層の中身を写すカメラと、内容ボックス（層の中の位置と大きさ）。 */
    private record View(ViewportSnapshot shown, CameraSpec camera, float x, float y, float w, float h) {
        /** 窓 {@code shown} の、層 {@code l} の中の写し方（板を映さない・つぶれていれば null）。 */
        static View of(SceneLayer l, ViewportSnapshot shown) {
            if (shown == null || !shown.panels() || shown.world().panelCount() == 0) return null;
            float x = l.bL() + l.pL(), y = l.bT() + l.pT(), w = l.w - x - l.bR() - l.pR(), h = l.h - y - l.bB() - l.pB();
            return w > 0f && h > 0f ? new View(shown, shown.cameraInto(new CameraSpec(), Math.round(w), Math.round(h)), x, y, w, h) : null;
        }

        PanelProjection projection(int node) { return new PanelProjection(shown.world(), node, camera, w, h); }
    }

    /** 点の下の板 1 枚: 板の中の点と、視点からの距離。 */
    private record Under(PanelFace panel, double x, double y, float t) { }

    /**
     * 窓の層 {@code l}（位置 {@code (lx, ly)}）の点 {@code (px, py)} の、板の中の当たり（無ければ null）。ホイールの的を集める問いでは、的を
     * {@code s} へ足して null。
     */
    static SceneHit through(SceneLayer l, float lx, float ly, double px, double py, HitScratch s) {
        View v = View.of(l, s.ctx.worlds().get(l.nodeId()));
        if (v == null) return null;
        double cx = px - lx - v.x, cy = py - ly - v.y;
        if (cx < 0 || cy < 0 || cx >= v.w || cy >= v.h) return null;
        float[] ray = new float[6];
        if (v.camera.ray(2 * cx / v.w - 1, 1 - 2 * cy / v.h, ray) == 0f) return null;
        Scene3DSnapshot world = v.shown.world();
        List<Under> under = new ArrayList<>(2);
        double[] at = new double[2];
        for (int k = 0; k < world.panelCount(); k++) {
            PanelProjection p = v.projection(world.panelNode(k));
            if (!p.toPanel(cx, cy, at) || at[0] < 0 || at[1] < 0 || at[0] >= p.panel().width() || at[1] >= p.panel().height()) continue;
            float t = p.along(at[0], at[1], ray);
            if (t >= 0f) under.add(new Under(p.panel(), at[0], at[1], t));
        }
        if (under.isEmpty()) return null;
        under.sort((a, b) -> Float.compare(a.t, b.t));
        for (Under u : under) {
            SceneLayer layer = SceneNodeSearch.first(s.scene.root, u.panel.number());
            if (layer == null) continue;
            DisplayScene inner = new DisplayScene(layer, false);
            SceneHitTest.Context ctx = inside(layer, s);
            SceneHit hit = SceneHitTest.hitTest(inner, ctx, u.x, u.y);
            if (hit == null) continue;
            if (Raycaster3D.blocked(world, ray, u.t)) return null;
            if (!s.scrollMode) return hit.through(l.nodeId());
            for (SceneHit h : SceneHitTest.scrollContainersAt(inner, ctx, u.x, u.y)) s.addScrollHit(h.through(l.nodeId()));
            return null;
        }
        return null;
    }

    /** 板の層 {@code panel} を根にしたシーンを問う文脈（ビューポートは板の大きさ）。 */
    private static SceneHitTest.Context inside(SceneLayer panel, HitScratch s) {
        return SceneHitTest.Context.of(PropertyTrees.of(s.scroll.offsets(), panel.w, panel.h, s.dyn.transform), s.ctx.accept(), s.ctx.allowCull(),
                s.ctx.worlds());
    }

    /**
     * 問うた画面の点の、板の層 {@code panel} の中の要素 {@code target} での局所座標（板が絵に出ていない・その中に無ければ null）。点は板の外でも
     * よい（板の面を外へ延ばした所として写す。押したまま板の外へ引くドラッグが続く）。
     */
    static SceneHit localCoords(SceneLayer panel, HtmlNode target, int number, HitScratch s) {
        if (SceneNodeSearch.first(panel, number) == null) return null; // 番号の範囲だけが重なる板へ下りない（窓そのものを問うときに巡らない）
        ViewportSnapshot shown = s.ctx.worlds().viewportOf(panel.nodeId());
        SceneLayer l = shown == null ? null : SceneNodeSearch.first(s.scene.root, (int) shown.id());
        View v = l == null ? null : View.of(l, shown);
        if (v == null) return null;
        SceneHit in = SceneHitTest.localCoords(s.scene, s.ctx, l.source().element(), l.nodeId(), s.askedX, s.askedY); // 窓そのものの変形・スクロールを戻す
        double[] at = new double[2];
        if (in == null || !v.projection(shown.nodeOfPanel(panel.nodeId())).toPanel(in.localX() - v.x, in.localY() - v.y, at)) return null;
        SceneHit hit = SceneHitTest.localCoords(new DisplayScene(panel, false), inside(panel, s), target, number, at[0], at[1]);
        return hit == null ? null : hit.through(shown.id());
    }

    /**
     * 板 {@code number} の中の文書の座標 {@code (x, y)} が写る、窓 {@code shown} の層 {@code l}（位置 {@code (lx, ly)}）の点を {@code out} へ。視点の
     * 後ろ・板が絵に出ていなければ偽。
     */
    public static boolean toScreen(SceneLayer l, float lx, float ly, ViewportSnapshot shown, int number, double x, double y, double[] out) {
        View v = View.of(l, shown);
        int node = v == null ? -1 : shown.nodeOfPanel(number);
        if (node < 0 || !v.projection(node).toScreen(x, y, out)) return false;
        out[0] += lx + v.x;
        out[1] += ly + v.y;
        return true;
    }
}
