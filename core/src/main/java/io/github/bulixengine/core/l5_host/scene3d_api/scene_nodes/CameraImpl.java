package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.Camera;
import io.github.bulixengine.extension.scene3d.OrthographicCamera;
import io.github.bulixengine.extension.scene3d.PerspectiveCamera;

/** カメラの物の実装（設定は世界の {@link NodePart.Camera} が持つ）。 */
public abstract sealed class CameraImpl extends NodeImpl implements Camera {
    CameraImpl(Lease<Scene3DWorld> world, int id) {
        super(world, id);
    }

    final NodePart.Camera part() { return (NodePart.Camera) arena().part(id()); }

    final void set(NodePart.Camera c, float fov, float height, float near, float far) {
        world.get().setPart(id(), new NodePart.Camera(c.orthographic(), fov, height, near, far, c.targetX(), c.targetY(), c.targetZ()));
    }

    /** 透視投影の画角（度 → ラジアン）。 */
    public static float fov(double degrees) {
        if (!(degrees > 0 && degrees < 180)) throw new IllegalArgumentException("fov: " + degrees);
        return (float) Math.toRadians(degrees);
    }

    public static float height(double height) {
        if (!(height > 0)) throw new IllegalArgumentException("height: " + height);
        return f(height, "height");
    }

    public static void checkClipping(boolean orthographic, double near, double far) {
        f(near, "near");
        f(far, "far");
        if (!(far > near) || !orthographic && !(near > 0)) throw new IllegalArgumentException("near " + near + ", far " + far);
    }

    @Override public final double getNear() { return part().near(); }

    @Override public final double getFar() { return part().far(); }

    @Override
    public final void setClipping(double near, double far) {
        NodePart.Camera c = part();
        checkClipping(c.orthographic(), near, far);
        set(c, c.fovYRadians(), c.height(), (float) near, (float) far);
    }

    @Override public final void orbit(double yaw, double pitch) { world.get().orbit(id(), f(yaw, "yaw"), f(pitch, "pitch")); }

    @Override public final void dolly(double factor) { world.get().zoom(id(), f(factor, "factor")); }

    static final class Perspective extends CameraImpl implements PerspectiveCamera {
        Perspective(Lease<Scene3DWorld> world, int id) {
            super(world, id);
        }

        @Override public double getFov() { return Math.toDegrees(part().fovYRadians()); }

        @Override
        public void setFov(double degrees) {
            NodePart.Camera c = part();
            set(c, fov(degrees), c.height(), c.near(), c.far());
        }
    }

    static final class Orthographic extends CameraImpl implements OrthographicCamera {
        Orthographic(Lease<Scene3DWorld> world, int id) {
            super(world, id);
        }

        @Override public double getHeight() { return part().height(); }

        @Override
        public void setHeight(double height) {
            NodePart.Camera c = part();
            set(c, c.fovYRadians(), height(height), c.near(), c.far());
        }
    }
}
