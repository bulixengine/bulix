package io.github.bulixengine.core.l5_host.scene3d_api;

import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeImpl;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.SceneViewport;
import io.github.bulixengine.core.l5_host.live_view.ViewportSpace;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Ray;
import io.github.bulixengine.extension.scene3d.Raycaster;
import io.github.bulixengine.extension.scene3d.SceneNode;
import io.github.bulixengine.extension.scene3d.Vector3;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;

/** {@link Raycaster} の実装: レイと範囲だけを持つ（境界箱の木は、場面のイベントの当たりと同じ {@code Scene3DWorld#caster} のもの）。 */
final class RaycasterImpl implements Raycaster {
    private final Lease<Scene3DWorld> world;
    /** 始点 xyz・単位の向き xyz。 */
    private final float[] ray = {0, 0, 0, 0, 0, -1};
    private float near, far = Float.POSITIVE_INFINITY;
    /** 今の問いの根のノードと、その子孫だけを通す条件。 */
    private int top;
    private final IntPredicate under = this::under;
    private final Raycaster3D.Hit hit = new Raycaster3D.Hit();

    RaycasterImpl(Lease<Scene3DWorld> world) {
        this.world = world;
        world.get(); // 終わった場面からは作らない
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
        SceneParts p = SceneParts.of(world);
        // 要素が持つ窓をそのまま読む（別のビューの窓の要素を、このビューで引かない。引くと持ち主が替わる）。世界は 1 つのビューのもの
        SceneViewport v = viewport.getElement() instanceof HtmlNode e && e.attachment() instanceof SceneViewport s ? s : null;
        if (v == null || v.facade() != viewport || v.state().world() != p.world) throw new IllegalArgumentException("この場面を映していない窓");
        int[] size = ViewportSpace.size(p.ui, v);
        if (size == null) throw new IllegalStateException("窓の要素がまだ配置されていない");
        if (v.state().snapshot().ray(NodeImpl.f(x, "x"), NodeImpl.f(y, "y"), size[0], size[1], ray) == 0f) {
            throw new IllegalStateException("カメラの写す範囲がつぶれている");
        }
        return this;
    }

    @Override
    public Ray getRay(Ray target) { return target.set(new Vector3(ray[0], ray[1], ray[2]), new Vector3(ray[3], ray[4], ray[5])); }

    @Override
    public Raycaster setNear(double near) {
        if (!(near >= 0) || Double.isInfinite(near)) throw new IllegalArgumentException("near: " + near);
        this.near = (float) near;
        return this;
    }

    @Override
    public Raycaster setFar(double far) {
        if (!(far > 0)) throw new IllegalArgumentException("far: " + far);
        this.far = (float) far;
        return this;
    }

    /** 問いの根を {@code root} にして、場面の中身を返す。 */
    private SceneParts aim(SceneNode root) {
        SceneParts p = SceneParts.of(world);
        if (root == p.scene()) top = Scene3DArena.NULL_NODE;
        else if (root instanceof NodeImpl n && n.world == world) top = n.id();
        else throw new IllegalArgumentException("別の場面の物");
        return p;
    }

    @Override
    public List<Intersection> intersect(SceneNode root) {
        SceneParts p = aim(root);
        List<Intersection> out = new ArrayList<>();
        p.world.caster().all(p.world.snapshot(), ray, near, far, under, h -> out.add(p.handles.intersection(h)));
        out.sort(Comparator.comparingDouble(Intersection::distance));
        return List.copyOf(out);
    }

    @Override
    public Intersection intersectFirst(SceneNode root) {
        SceneParts p = aim(root);
        return p.world.caster().first(p.world.snapshot(), ray, near, far, under, hit) ? p.handles.intersection(hit) : null;
    }

    @Override
    public boolean intersectsAny(SceneNode root) {
        SceneParts p = aim(root);
        return p.world.caster().any(p.world.snapshot(), ray, near, far, under);
    }

    private boolean under(int id) {
        Scene3DArena a = world.get().arena();
        while (id != top && id != Scene3DArena.NULL_NODE) id = a.parentOf(id);
        return id == top;
    }
}
