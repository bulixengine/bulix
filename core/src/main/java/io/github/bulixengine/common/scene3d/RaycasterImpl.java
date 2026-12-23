package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.SceneViewport;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.paint.scene.SceneQuery;
import io.github.bulixengine.core.scene3d.Raycaster3D;
import io.github.bulixengine.core.scene3d.Scene3DArena;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Raycaster;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.SceneNode;
import io.github.bulixengine.extension.scene3d.Vector3;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** {@link Raycaster} の実装（レイと、場面の写しから作る {@link Raycaster3D} の索引を持つ）。 */
final class RaycasterImpl implements Raycaster {
    private final Scene scene;
    private final Scene3DWorld world;
    private final NodeHandles handles;
    private final EngineView ui;
    private final Raycaster3D caster = new Raycaster3D();
    /** 始点 xyz・単位の向き xyz。 */
    private final float[] ray = {0, 0, 0, 0, 0, -1};
    private float far = Float.POSITIVE_INFINITY;

    RaycasterImpl(NodeHost host, NodeHandles handles, EngineView ui) {
        this.scene = host.scene();
        this.world = host.world();
        this.handles = handles;
        this.ui = ui;
    }

    @Override
    public Raycaster set(Vector3 origin, Vector3 direction) {
        double len = direction.length();
        if (!(len > 0) || Double.isInfinite(len)) throw new IllegalArgumentException("direction: " + direction);
        float ox = NodeImpl.f(origin.x(), "origin"), oy = NodeImpl.f(origin.y(), "origin"), oz = NodeImpl.f(origin.z(), "origin");
        ray[0] = ox;
        ray[1] = oy;
        ray[2] = oz;
        ray[3] = (float) (direction.x() / len);
        ray[4] = (float) (direction.y() / len);
        ray[5] = (float) (direction.z() / len);
        return this;
    }

    @Override
    public Raycaster setFromCamera(Viewport3D viewport, double x, double y) {
        if (scene.isDisposed()) throw new IllegalStateException("場面は終わった");
        SceneViewport v = ui.scene3d().viewport((HtmlNode) viewport.getElement());
        if (v == null || v.facade() != viewport || v.state().world() != world) throw new IllegalArgumentException("この場面を映していない窓");
        SceneLocation at = v.element().hasNodeId() ? SceneQuery.locateByNodeId(ui.scene(), ui.propertyTrees(), v.element().nodeId()) : null;
        int w = at == null ? 0 : Math.round(at.w() - at.bL() - at.bR() - at.pL() - at.pR()), h = at == null ? 0 : Math.round(at.h() - at.bT() - at.bB() - at.pT() - at.pB());
        if (w <= 0 || h <= 0) throw new IllegalStateException("窓の要素がまだ配置されていない");
        if (!caster.screenRay(v.state().snapshot(), NodeImpl.f(x, "x"), NodeImpl.f(y, "y"), w, h, ray)) {
            throw new IllegalStateException("カメラの写す範囲がつぶれている");
        }
        return this;
    }

    @Override
    public Raycaster setFar(double far) {
        if (!(far > 0)) throw new IllegalArgumentException("far: " + far);
        this.far = (float) far;
        return this;
    }

    @Override
    public List<Intersection> intersect(SceneNode root) {
        if (scene.isDisposed()) throw new IllegalStateException("場面は終わった");
        int top;
        if (root == scene) top = Scene3DArena.NULL_NODE;
        else if (root instanceof NodeImpl n && n.host.scene() == scene) top = n.id();
        else throw new IllegalArgumentException("別の場面の物");
        List<Intersection> out = new ArrayList<>();
        caster.castAll(world.snapshot(), ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], far, h -> {
            if (under(h.node, top)) out.add(handles.intersection(h));
        });
        out.sort(Comparator.comparingDouble(Intersection::distance));
        return List.copyOf(out);
    }

    private boolean under(int id, int top) {
        while (id != top && id != Scene3DArena.NULL_NODE) id = world.arena().parentOf(id);
        return id == top;
    }
}
