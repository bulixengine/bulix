package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.scene3d.CameraSpec;
import io.github.bulixengine.core.scene3d.PanelPart;
import io.github.bulixengine.core.scene3d.PanelProjection;
import io.github.bulixengine.core.scene3d.Raycaster3D;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import io.github.bulixengine.core.scene3d.Scene3DSnapshots;
import java.util.List;

/**
 * 3D の板（{@code <ui-panel-3d>}。P6c）の中の当たり判定: 点が {@code <scene-3d>} の中に落ちたら、点を通るレイが板の面と交わる所を板の座標へ写し、
 * 手前の板から順に、板の層を根にしたシーンの {@link SceneHitTest} で当てる。何にも当たらない板（{@code pointer-events: none}）は奥へ
 * 通し、板の手前にメッシュがあれば当たらない（場面の当たり）。
 *
 * <p>板の中の位置は、板が場面の内容ボックスの左上に置いてあるとみなした文書の座標で答える（レイアウトが置いた位置と同じ。
 * {@link SceneQuery#locate} の値とそのまま比べられる）。状態は持たない。</p>
 */
public final class PanelHits {
    private PanelHits() { }

    /** 場面の層 {@code l} の中身を写すカメラと内容ボックス（場面の世界が無い・つぶれていれば null）。 */
    private record View(Scene3DSnapshot world, CameraSpec camera, float w, float h) {
        static View of(SceneLayer l, Scene3DSnapshots worlds) {
            Scene3DSnapshot world = l.def.role() == ElementRole.SCENE && worlds.size() > 0 ? worlds.get(l.nodeId) : null;
            float w = l.w - insetX(l) - l.bR - l.pR, h = l.h - insetY(l) - l.bB - l.pB;
            if (world == null || world.panelCount() == 0 || !(w > 0f) || !(h > 0f)) return null;
            return new View(world, world.cameraInto(new CameraSpec(), Math.round(w), Math.round(h)), w, h);
        }

        PanelProjection projection(int node) { return new PanelProjection(world, node, camera, w, h); }
    }

    static float insetX(SceneLayer l) { return l.bL + l.pL; }

    static float insetY(SceneLayer l) { return l.bT + l.pT; }

    /** 点の下の板 1 枚: 板の中の点と、視点からの距離。 */
    private record Under(PanelPart panel, double x, double y, float t) { }

    /**
     * 場面の層 {@code l}（位置 {@code (lx, ly)}）の点 {@code (px, py)} の、板の中の当たり（無ければ null）。ホイールの的を集める問いでは、的を
     * {@code s} へ足して null。
     */
    static SceneHit through(SceneLayer l, float lx, float ly, double px, double py, HitScratch s) {
        View v = View.of(l, s.ctx.worlds());
        if (v == null) return null;
        float ox = lx + insetX(l), oy = ly + insetY(l);
        double cx = px - ox, cy = py - oy;
        if (cx < 0 || cy < 0 || cx >= v.w || cy >= v.h) return null;
        float[] ray = new float[6];
        if (!new Raycaster3D().screenRay(v.world, (float) (2 * cx / v.w - 1), (float) (1 - 2 * cy / v.h), Math.round(v.w), Math.round(v.h), ray)) return null;
        List<Under> under = new java.util.ArrayList<>(2);
        double[] at = new double[2];
        for (int k = 0; k < v.world.panelCount(); k++) {
            PanelProjection p = v.projection(v.world.panelNode(k));
            if (!p.toPanel(cx, cy, at) || at[0] < 0 || at[1] < 0 || at[0] >= p.panel().width() || at[1] >= p.panel().height()) continue;
            float t = p.along(at[0], at[1], ray);
            if (t >= 0f) under.add(new Under(p.panel(), at[0], at[1], t));
        }
        if (under.isEmpty()) return null;
        under.sort((a, b) -> Float.compare(a.t, b.t));
        for (Under u : under) {
            SceneLayer layer = SceneNodeSearch.first(l, u.panel.number());
            if (layer == null) continue;
            DisplayScene inner = new DisplayScene(layer, false);
            SceneHitTest.Context ctx = SceneHitTest.Context.of(PropertyTrees.of(s.scroll.offsets(), u.panel.width(), u.panel.height(), s.dyn.transform),
                    s.ctx.accept(), s.ctx.allowCull(), s.ctx.worlds());
            SceneHit hit = SceneHitTest.hitTest(inner, ctx, u.x, u.y);
            if (hit == null) continue;
            if (Raycaster3D.blocked(v.world, ray, u.t)) return null;
            if (!s.scrollMode) return moved(hit, ox, oy);
            for (SceneHit h : SceneHitTest.scrollContainersAt(inner, ctx, u.x, u.y)) s.addScrollHit(moved(h, ox, oy));
            return null;
        }
        return null;
    }

    private static SceneHit moved(SceneHit h, float dx, float dy) {
        return new SceneHit(h.layer(), h.localX(), h.localY(), h.scrollbarPart(), h.absX() + dx, h.absY() + dy, h.run());
    }

    /**
     * 場面の層 {@code l}（位置 {@code (lx, ly)}）の点 {@code (px, py)} を、板 {@code number} の面の点（板の外へも続く）の文書の座標へ写して
     * {@code out} へ。板が絵に出ていない・面の点が無ければ偽。
     */
    static boolean toLayout(SceneLayer l, float lx, float ly, int number, double px, double py, Scene3DSnapshots worlds, double[] out) {
        PanelProjection p = projection(l, number, worlds);
        float ox = lx + insetX(l), oy = ly + insetY(l);
        if (p == null || !p.toPanel(px - ox, py - oy, out)) return false;
        out[0] += ox;
        out[1] += oy;
        return true;
    }

    /** {@link #toLayout} の逆: 板 {@code number} の中の文書の座標 {@code (x, y)} が写る、場面の層の点。視点の後ろなら偽。 */
    public static boolean toScene(SceneLayer l, float lx, float ly, int number, double x, double y, Scene3DSnapshots worlds, double[] out) {
        PanelProjection p = projection(l, number, worlds);
        float ox = lx + insetX(l), oy = ly + insetY(l);
        if (p == null || !p.toScreen(x - ox, y - oy, out)) return false;
        out[0] += ox;
        out[1] += oy;
        return true;
    }

    private static PanelProjection projection(SceneLayer l, int number, Scene3DSnapshots worlds) {
        View v = View.of(l, worlds);
        if (v == null) return null;
        for (int k = 0; k < v.world.panelCount(); k++) {
            int node = v.world.panelNode(k);
            if (v.world.panel(node).number() == number) return v.projection(node);
        }
        return null;
    }
}
