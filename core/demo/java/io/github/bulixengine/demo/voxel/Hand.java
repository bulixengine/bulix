package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Quaternion;
import io.github.bulixengine.extension.scene3d.Vector3;

/** 視点の右下に見える手と、持っている物。壁に刺さらないよう、小さくして目のすぐ前に置く。 */
final class Hand {
    private static final double SWING = 0.28, SIZE = 0.3;

    private final Models models;
    private final Material look;
    private final Group group;
    private final Mesh arm, held;
    private int kind = -1;
    private double swing, drop;

    Hand(Models models, Material map) {
        this.models = models;
        this.look = models.scene.createMaterial().setRoughness(1).setAlphaTest(0.5).setMap(map.getMap()).setFog(false);
        group = models.scene.createGroup();
        group.setScale(SIZE);
        arm = models.mesh(models.box(-0.13, -0.13, -0.8, 0.13, 0.13, 0.35, Tiles.id("skin")), look, 0, 0, 0);
        held = models.mesh(models.item(Block.GRASS), look, 0, 0, 0);
        for (Mesh m : new Mesh[] {arm, held}) {
            m.setCastShadow(false);
            m.setReceiveShadow(false);
            group.add(m);
        }
        models.scene.add(group);
    }

    void swing() { if (swing <= 0.35 * SWING) swing = SWING; }

    void frame(double dt, Player p, int now, double x, double y, double z, double light) {
        if (now != kind) {
            kind = now;
            drop = 1;
            arm.setVisible(kind == Block.AIR);
            held.setVisible(kind != Block.AIR);
            if (kind != Block.AIR) held.setGeometry(models.item(kind));
        }
        swing = Math.max(0, swing - dt);
        drop = Math.max(0, drop - dt * 6);
        double t = swing / SWING, wave = Math.sin(t * Math.PI), sway = p.sway();
        Quaternion view = new Quaternion().setFromAxisAngle(new Vector3(0, 1, 0), p.yaw).multiply(new Quaternion().setFromAxisAngle(new Vector3(1, 0, 0), p.pitch));
        boolean block = kind != Block.AIR && (Block.of(kind).shape() == Block.Shape.CUBE || Block.of(kind).shape() == Block.Shape.CUTOUT);
        Vector3 at = new Vector3(0.86 + sway * 0.8 - wave * 0.35, -0.68 - Math.abs(sway) * 0.6 - drop * 0.6 + wave * 0.12, -1.25 - wave * 0.25).multiply(SIZE).applyQuaternion(view);
        group.setPosition(x + at.x(), y + at.y(), z + at.z());
        group.setQuaternion(view);
        if (kind == Block.AIR) arm.setRotation(0.5 - wave * 0.7, 0.35 + wave * 0.5, 0);
        else if (block) held.setRotation(-wave * 0.9, Math.PI / 4 + wave * 0.4, 0);
        else held.setRotation(-wave * 1.1, -1.05 + wave * 0.5, 0.3);
        held.setScale(block ? 0.4 : 0.6);
        int gray = (int) Math.round(light * 255 / 8) * 8;
        int rgb = Math.min(255, gray) * 0x10101;
        if (look.getColor() != rgb) look.setColor(rgb);
    }
}
