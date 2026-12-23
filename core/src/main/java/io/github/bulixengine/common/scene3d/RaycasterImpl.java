package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.common.view.Scene3DWorlds;
import io.github.bulixengine.common.view.ViewportSpace;
import io.github.bulixengine.extension.scene3d.Ray;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.SceneViewport;
import io.github.bulixengine.core.dom.node.HtmlNode;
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
import java.util.function.IntPredicate;

/** {@link Raycaster} の実装（レイと範囲だけを持つ。境界箱の木は、場面のイベントの当たりと同じ {@link Scene3DWorlds#caster} のもの）。 */
final class RaycasterImpl implements Raycaster {
    private final Scene scene;
    private final Scene3DWorld world;
    private final NodeHandles handles;
    private final EngineView ui;
    /** 始点 xyz・単位の向き xyz。 */
    private final float[] ray = {0, 0, 0, 0, 0, -1};
    private float near, far = Float.POSITIVE_INFINITY;
    /** 今の問いの根のノードと、その子孫だけを通す条件。 */
    private int top;
    private final IntPredicate under = this::under;
    private final Raycaster3D.Hit hit = new Raycaster3D.Hit();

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
        // 要素が持つ窓をそのまま読む（別のビューの窓の要素を、このビューで引かない。引くと持ち主が替わる）。世界は 1 つのビューの中だけにある
        SceneViewport v = viewport.getElement() instanceof HtmlNode e && e.attachment() instanceof SceneViewport s ? s : null;
        if (v == null || v.facade() != viewport || v.state().world() != world) throw new IllegalArgumentException("この場面を映していない窓");
        int[] size = ViewportSpace.size(ui, v);
        if (size == null) throw new IllegalStateException("窓の要素がまだ配置されていない");
        if (caster().screenRay(v.state().snapshot(), NodeImpl.f(x, "x"), NodeImpl.f(y, "y"), size[0], size[1], ray) == 0f) {
            throw new IllegalStateException("カメラの写す範囲がつぶれている");
        }
        return this;
    }

    private Raycaster3D caster() { return ui.scene3d().caster(world); }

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

    private void aim(SceneNode root) {
        if (scene.isDisposed()) throw new IllegalStateException("場面は終わった");
        if (root == scene) top = Scene3DArena.NULL_NODE;
        else if (root instanceof NodeImpl n && n.host.scene() == scene) top = n.id();
        else throw new IllegalArgumentException("別の場面の物");
    }

    @Override
    public List<Intersection> intersect(SceneNode root) {
        aim(root);
        List<Intersection> out = new ArrayList<>();
        caster().all(world.snapshot(), ray, near, far, under, h -> out.add(handles.intersection(h)));
        out.sort(Comparator.comparingDouble(Intersection::distance));
        return List.copyOf(out);
    }

    @Override
    public Intersection intersectFirst(SceneNode root) {
        aim(root);
        return caster().first(world.snapshot(), ray, near, far, under, hit) ? handles.intersection(hit) : null;
    }

    @Override
    public boolean intersectsAny(SceneNode root) {
        aim(root);
        return caster().any(world.snapshot(), ray, near, far, under);
    }

    private boolean under(int id) {
        while (id != top && id != Scene3DArena.NULL_NODE) id = world.arena().parentOf(id);
        return id == top;
    }
}
