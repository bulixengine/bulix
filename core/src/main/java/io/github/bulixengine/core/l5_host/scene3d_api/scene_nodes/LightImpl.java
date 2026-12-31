package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart.LightKind;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.AmbientLight;
import io.github.bulixengine.extension.scene3d.DirectionalLight;
import io.github.bulixengine.extension.scene3d.Light;
import io.github.bulixengine.extension.scene3d.PointLight;
import io.github.bulixengine.extension.scene3d.Quaternion;
import io.github.bulixengine.extension.scene3d.SpotLight;
import io.github.bulixengine.extension.scene3d.Vector3;

/** ライトの物の実装（設定は世界の {@link NodePart.Light} が持ち、照らす向きはノードの -Z）。 */
public abstract sealed class LightImpl extends NodeImpl implements Light {
    LightImpl(Lease<Scene3DWorld> world, int id) {
        super(world, id);
    }

    static LightImpl of(Lease<Scene3DWorld> world, int id, LightKind kind) {
        return switch (kind) {
            case AMBIENT -> new Ambient(world, id);
            case DIRECTIONAL -> new Directional(world, id);
            case POINT -> new Point(world, id);
            case SPOT -> new Spot(world, id);
        };
    }

    public static NodePart.Light part(LightKind kind, int rgb, double intensity, double range, double inner, double outer) {
        return new NodePart.Light(kind, rgb & 0xFFFFFF, atLeastZero(intensity, "intensity"), atLeastZero(range, "range"), (float) inner, (float) outer);
    }

    public static float atLeastZero(double v, String what) {
        if (!(v >= 0)) throw new IllegalArgumentException(what + ": " + v);
        return f(v, what);
    }

    final NodePart.Light part() { return (NodePart.Light) arena().part(id()); }

    final void set(NodePart.Light l) { world.get().setPart(id(), l); }

    @Override public final int getColor() { return part().rgb(); }

    @Override public final void setColor(int rgb) { set(part().withColor(rgb & 0xFFFFFF)); }

    @Override public final double getIntensity() { return part().intensity(); }

    @Override
    public final void setIntensity(double intensity) {
        set(part().withIntensity(atLeastZero(intensity, "intensity")));
    }

    /** 自分の -Z を {@code (x, y, z)}（親から見た向き）へ向ける。 */
    final void direct(double x, double y, double z) {
        if (!(x * x + y * y + z * z > 0)) throw new IllegalArgumentException("direction: (" + x + ", " + y + ", " + z + ")");
        setQuaternion(new Quaternion().setFromUnitVectors(new Vector3(0, 0, -1), new Vector3(x, y, z)));
    }

    final void range(double range) {
        set(part().withRange(atLeastZero(range, "range")));
    }

    /** 円錐の半角（ラジアン → 度）。 */
    public static double angle(double radians) {
        if (!(radians > 0 && radians <= Math.PI / 2)) throw new IllegalArgumentException("angle: " + radians);
        return Math.toDegrees(radians);
    }

    /** 円錐の半角（ラジアン）と縁のぼけ（0〜1）。 */
    final void cone(double angle, double penumbra) {
        double outer = angle(angle);
        if (!(penumbra >= 0 && penumbra <= 1)) throw new IllegalArgumentException("penumbra: " + penumbra);
        set(part().withCone((float) (outer * (1 - penumbra)), (float) outer));
    }

    static final class Ambient extends LightImpl implements AmbientLight {
        Ambient(Lease<Scene3DWorld> world, int id) {
            super(world, id);
        }
    }

    static final class Directional extends LightImpl implements DirectionalLight {
        Directional(Lease<Scene3DWorld> world, int id) {
            super(world, id);
        }

        @Override public void setDirection(double x, double y, double z) { direct(x, y, z); }

        @Override public boolean isCastShadow() { return part().castShadow(); }

        @Override public void setCastShadow(boolean cast) { set(part().withShadow(cast, part().shadowDistance())); }

        @Override public double getShadowDistance() { return part().shadowDistance(); }

        @Override
        public void setShadowDistance(double distance) {
            if (!(distance > 0)) throw new IllegalArgumentException("distance: " + distance);
            set(part().withShadow(part().castShadow(), f(distance, "distance")));
        }
    }

    static final class Point extends LightImpl implements PointLight {
        Point(Lease<Scene3DWorld> world, int id) {
            super(world, id);
        }

        @Override public double getRange() { return part().range(); }

        @Override public void setRange(double range) { range(range); }
    }

    static final class Spot extends LightImpl implements SpotLight {
        Spot(Lease<Scene3DWorld> world, int id) {
            super(world, id);
        }

        @Override public double getRange() { return part().range(); }

        @Override public void setRange(double range) { range(range); }

        @Override public void setDirection(double x, double y, double z) { direct(x, y, z); }

        @Override public double getAngle() { return Math.toRadians(part().outerDegrees()); }

        @Override public void setAngle(double radians) { cone(radians, getPenumbra()); }

        @Override public double getPenumbra() { return Math.max(0, 1 - part().innerDegrees() / part().outerDegrees()); }

        @Override public void setPenumbra(double penumbra) { cone(getAngle(), penumbra); }
    }
}
