package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.extension.scene3d.Box3;
import io.github.bulixengine.core.kernel.memory.OffHeapFloatColumn;
import io.github.bulixengine.core.scene3d.ClipsPart;
import io.github.bulixengine.core.scene3d.NodeAim;
import io.github.bulixengine.core.scene3d.NodePart;
import io.github.bulixengine.core.scene3d.Scene3DArena;
import io.github.bulixengine.extension.scene3d.AnimationClip;
import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.Matrix4;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Object3DListener;
import io.github.bulixengine.extension.scene3d.Quaternion;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.SceneNode;
import io.github.bulixengine.extension.scene3d.Vector3;
import java.util.List;
import java.util.Objects;

/**
 * {@link Object3D} の実装: 世界 {@link Scene3DArena} の 1 つのノードの番号と世代だけを持つ取っ手。姿勢・親子・可視・名前はどれも世界に置き、
 * ここには写しを持たない（glTF や動きが変えた値も、そのまま読める）。形の無い物はこの型のまま。
 */
class NodeImpl implements Group {
    final NodeHost host;
    private final int id, generation;
    /** イベントの受け手（無ければ null）。 */
    Listeners listeners;

    NodeImpl(NodeHost host, int id) {
        this.host = host;
        this.id = id;
        this.generation = arena().generation(id);
    }

    final Scene3DArena arena() {
        return host.world().arena();
    }

    /** 生きているか（番号が別のノードに使い回されていれば偽）。 */
    final boolean alive() {
        return !host.world().isClosed() && arena().isAlive(id) && arena().generation(id) == generation;
    }

    /** ノードの番号。捨てた物なら {@link IllegalStateException}。 */
    final int id() {
        if (!alive()) throw new IllegalStateException("この物は捨てたか、場面が終わった");
        return id;
    }

    static float f(double v, String what) {
        float x = (float) v;
        if (!Float.isFinite(x)) throw new IllegalArgumentException(what + ": " + v);
        return x;
    }

    // ---------------------------------------------------------------- 親子

    @Override public Scene getScene() { return host.scene(); }

    @Override
    public SceneNode getParent() {
        int n = id();
        if (arena().isDetached(n)) return null;
        int parent = arena().parentOf(n);
        return parent == Scene3DArena.NULL_NODE ? host.scene() : host.at(parent);
    }

    @Override public void add(Object3D child) { host.attach(child, id()); }

    @Override public void remove(Object3D child) { host.detach(child, id()); }

    @Override
    public void removeFromParent() {
        arena().detach(id());
    }

    @Override public List<Object3D> getChildren() { return host.children(id()); }

    @Override public Object3D getObjectByName(String name) { return host.find(id(), Objects.requireNonNull(name, "name")); }

    @Override
    public void dispose() {
        if (!alive()) return;
        int n = id();
        host.forget(n);
        arena().freeNode(n);
        host.dropPanels();
    }

    @Override public boolean isDisposed() { return !alive(); }

    @Override public String getName() { return Objects.requireNonNullElse(arena().name(id()), ""); }

    @Override public void setName(String name) { arena().setName(id(), Objects.requireNonNull(name, "name")); }

    @Override public boolean isVisible() { return arena().isVisible(id()); }

    @Override public void setVisible(boolean visible) { arena().setVisible(id(), visible); }

    @Override
    public List<AnimationClip> getAnimations() {
        return arena().part(id()) instanceof ClipsPart c ? c.clips().stream().<AnimationClip>map(ClipImpl::new).toList() : List.of();
    }

    // ---------------------------------------------------------------- 姿勢

    private double trs(int component) {
        return arena().localTrs().get(id() * Scene3DArena.TRS_STRIDE + component);
    }

    private double world(int component) {
        return arena().worldMat().get(id * Scene3DArena.MAT_STRIDE + component);
    }

    @Override
    public Vector3 getPosition(Vector3 target) {
        return target.set(trs(Scene3DArena.TRS_POS_X), trs(Scene3DArena.TRS_POS_Y), trs(Scene3DArena.TRS_POS_Z));
    }

    @Override
    public void setPosition(double x, double y, double z) {
        arena().setPosition(id(), f(x, "x"), f(y, "y"), f(z, "z"));
    }

    @Override public void setPosition(Vector3 p) { setPosition(p.x(), p.y(), p.z()); }

    @Override
    public void translate(double x, double y, double z) {
        double qx = trs(Scene3DArena.TRS_ROT_X), qy = trs(Scene3DArena.TRS_ROT_Y), qz = trs(Scene3DArena.TRS_ROT_Z), qw = trs(Scene3DArena.TRS_ROT_W);
        double tx = 2 * (qy * z - qz * y), ty = 2 * (qz * x - qx * z), tz = 2 * (qx * y - qy * x);
        setPosition(trs(Scene3DArena.TRS_POS_X) + x + qw * tx + qy * tz - qz * ty, trs(Scene3DArena.TRS_POS_Y) + y + qw * ty + qz * tx - qx * tz,
                trs(Scene3DArena.TRS_POS_Z) + z + qw * tz + qx * ty - qy * tx);
    }

    @Override
    public Quaternion getQuaternion(Quaternion target) {
        return target.set(trs(Scene3DArena.TRS_ROT_X), trs(Scene3DArena.TRS_ROT_Y), trs(Scene3DArena.TRS_ROT_Z), trs(Scene3DArena.TRS_ROT_W));
    }

    @Override public void setQuaternion(Quaternion q) { quaternion(q.x(), q.y(), q.z(), q.w()); }

    private void quaternion(double x, double y, double z, double w) {
        arena().setRotationQuat(id(), f(x, "x"), f(y, "y"), f(z, "z"), f(w, "w"));
    }

    @Override
    public void setRotation(double x, double y, double z) {
        arena().setRotationEulerRadians(id(), f(x, "x"), f(y, "y"), f(z, "z"));
    }

    /** 今の回転 · 軸 {@code (ax, ay, az)} のまわりの {@code angle}。 */
    private void turn(double ax, double ay, double az, double angle) {
        double s = Math.sin(angle / 2), bx = ax * s, by = ay * s, bz = az * s, bw = Math.cos(angle / 2);
        double x = trs(Scene3DArena.TRS_ROT_X), y = trs(Scene3DArena.TRS_ROT_Y), z = trs(Scene3DArena.TRS_ROT_Z), w = trs(Scene3DArena.TRS_ROT_W);
        quaternion(w * bx + x * bw + y * bz - z * by, w * by - x * bz + y * bw + z * bx, w * bz + x * by - y * bx + z * bw, w * bw - x * bx - y * by - z * bz);
    }

    @Override public void rotateX(double angle) { turn(1, 0, 0, angle); }

    @Override public void rotateY(double angle) { turn(0, 1, 0, angle); }

    @Override public void rotateZ(double angle) { turn(0, 0, 1, angle); }

    @Override
    public Vector3 getScale(Vector3 target) {
        return target.set(trs(Scene3DArena.TRS_SCALE_X), trs(Scene3DArena.TRS_SCALE_Y), trs(Scene3DArena.TRS_SCALE_Z));
    }

    @Override
    public void setScale(double x, double y, double z) {
        arena().setScale(id(), f(x, "x"), f(y, "y"), f(z, "z"));
    }

    @Override public void setScale(double scale) { setScale(scale, scale, scale); }

    @Override
    public void lookAt(double x, double y, double z) {
        int n = id();
        host.world().solve();
        NodeAim.lookAt(arena(), n, (float) world(12), (float) world(13), (float) world(14), f(x, "x"), f(y, "y"), f(z, "z"), cameraOrLight(n));
        if (arena().part(n) instanceof NodePart.Camera c) {
            host.world().setPart(n, new NodePart.Camera(c.orthographic(), c.fovYRadians(), c.height(), c.near(), c.far(), (float) x, (float) y, (float) z));
        }
    }

    private boolean cameraOrLight(int n) {
        return arena().part(n) instanceof NodePart.Camera || arena().part(n) instanceof NodePart.Light;
    }

    @Override public void lookAt(Vector3 p) { lookAt(p.x(), p.y(), p.z()); }

    @Override
    public Vector3 getWorldPosition(Vector3 target) {
        id();
        host.world().solve();
        return target.set(world(12), world(13), world(14));
    }

    @Override
    public Matrix4 getWorldMatrix(Matrix4 target) {
        int n = id();
        host.world().solve();
        OffHeapFloatColumn m = arena().worldMat();
        for (int i = 0; i < 16; i++) target.set(i % 4, i / 4, m.get(n * Scene3DArena.MAT_STRIDE + i));
        return target;
    }

    @Override
    public Vector3 getWorldDirection(Vector3 target) {
        int n = id(), sign = cameraOrLight(n) ? -1 : 1;
        host.world().solve();
        return target.set(sign * world(8), sign * world(9), sign * world(10)).normalize();
    }

    @Override public Vector3 localToWorld(Vector3 point) { return point.applyMatrix4(getWorldMatrix(new Matrix4())); }

    @Override public Vector3 worldToLocal(Vector3 point) { return point.applyMatrix4(getWorldMatrix(new Matrix4()).invert()); }

    @Override
    public Box3 getBoundingBox(Box3 target) {
        int top = id();
        host.world().solve();
        target.makeEmpty();
        Scene3DArena a = arena();
        for (int at = top; at != Scene3DArena.NULL_NODE; at = a.next(at, top)) {
            MeshHandle mesh = host.world().geometry().meshOrNull(a.meshId(at));
            if (mesh == null || mesh.isEmpty()) continue;
            int b = at * Scene3DArena.BOUNDS_STRIDE;
            OffHeapFloatColumn c = a.bounds();
            target.union(new Box3(new Vector3(c.get(b), c.get(b + 1), c.get(b + 2)), new Vector3(c.get(b + 3), c.get(b + 4), c.get(b + 5))));
        }
        return target;
    }

    // ---------------------------------------------------------------- イベント

    @Override
    public void addEventListener(String type, Object3DListener listener) {
        id();
        if (listeners == null) listeners = new Listeners();
        host.listen(listeners, type, listener);
    }

    @Override
    public void removeEventListener(String type, Object3DListener listener) {
        if (listeners != null) host.unlisten(listeners, type, listener);
    }
}
