package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import java.util.Random;

/** 草原の動物: 地面を歩き、草を食べ、近くの人を見て、叩かれると逃げる。遠く離れた動物は、人の近くの草地へ移す。 */
final class Herd {
    private static final int COUNT = 14;
    private static final double FAR = 72;

    private static final class Animal {
        final Group group;
        final Mesh[] legs = new Mesh[4];
        final Mesh head;
        final Body body;
        final double speed, high;
        double yaw, wantedYaw, until, stride, swing, fear, flash;
        boolean walking, grazing, alive;
        int hits;

        Animal(Group group, Mesh head, Body body, double speed, double high) {
            this.group = group;
            this.head = head;
            this.body = body;
            this.speed = speed;
            this.high = high;
        }
    }

    private final Models models;
    private final Material look, hurt;
    private final Chunks chunks;
    private final Random random = new Random(5);
    private final Animal[] all = new Animal[COUNT];

    Herd(Models models, Material look, Material hurt, Chunks chunks) {
        this.models = models;
        this.look = look;
        this.hurt = hurt;
        this.chunks = chunks;
        BufferGeometry[][] shapes = {
                shapes("pig", "pig_face", "pig", 0.62, 0.55, 1.0, 0.5, 0.24, 0.38), shapes("wool", "sheep_face", "hoof", 0.66, 0.66, 1.05, 0.42, 0.2, 0.55),
                shapes("cow", "cow_face", "hoof", 0.7, 0.66, 1.2, 0.5, 0.24, 0.65), shapes("chicken", "chicken_face", "sandstone", 0.4, 0.4, 0.5, 0.28, 0.07, 0.28)};
        double[][] size = {{0.62, 0.55, 1.0, 0.24, 0.38}, {0.66, 0.66, 1.05, 0.2, 0.55}, {0.7, 0.66, 1.2, 0.24, 0.65}, {0.4, 0.4, 0.5, 0.07, 0.28}};
        for (int i = 0; i < COUNT; i++) all[i] = build(shapes[i % 4], size[i % 4], i % 4 == 3 ? 1.1 : 1.3);
    }

    /** 体（足の上が原点）・頭（首が原点）・足（付け根が原点）。 */
    private BufferGeometry[] shapes(String skin, String face, String leg, double wide, double tall, double deep, double head, double thick, double long_) {
        int s = Tiles.id(skin), f = Tiles.id(face), l = Tiles.id(leg), h = s;
        return new BufferGeometry[] {models.box(-wide / 2, 0, -deep / 2, wide / 2, tall, deep / 2, s), models.box(-head / 2, -head / 2, -0.05, head / 2, head / 2, head - 0.05, h, h, f, h, h, h),
                models.box(-thick / 2, -long_, -thick / 2, thick / 2, 0, thick / 2, l)};
    }

    private Animal build(BufferGeometry[] shape, double[] size, double speed) {
        Group g = models.scene.createGroup();
        double leg = size[4], wide = size[0], deep = size[2];
        g.add(models.mesh(shape[0], look, 0, leg, 0));
        Mesh head = models.mesh(shape[1], look, 0, leg + size[1] * 0.95, deep / 2);
        g.add(head);
        Animal a = new Animal(g, head, new Body(chunks, Math.min(0.42, wide / 2), leg + size[1] * 1.2), speed, leg + size[1]);
        for (int k = 0; k < 4; k++) {
            a.legs[k] = models.mesh(shape[2], look, (k % 2 == 0 ? -1 : 1) * (wide / 2 - size[3] / 2), leg, (k < 2 ? 1 : -1) * (deep / 2 - size[3] * 0.7));
            g.add(a.legs[k]);
        }
        g.setVisible(false);
        models.scene.add(g);
        return a;
    }

    /** 人のまわりの草の上へ置く（良い所が無ければ、次のフレームでまた探す）。 */
    private void settle(Animal a, Body player, double nearest, double farthest) {
        double way = random.nextDouble() * 2 * Math.PI, far = nearest + random.nextDouble() * (farthest - nearest);
        int x = (int) Math.floor(player.x + Math.cos(way) * far), z = (int) Math.floor(player.z + Math.sin(way) * far);
        if (!chunks.ready(x, z)) return;
        int y = chunks.floor(x, Terrain.HEIGHT - 1, z);
        if (chunks.block(x, y - 1, z) != Block.GRASS || a.body.hits(x + 0.5, y + 0.01, z + 0.5)) return;
        a.body.place(x + 0.5, y + 0.01, z + 0.5);
        a.yaw = a.wantedYaw = way;
        a.alive = true;
        a.hits = 0;
        a.fear = a.flash = a.until = 0;
        paint(a, look);
        a.group.setVisible(true);
    }

    void frame(double time, double dt, Body player, boolean first) {
        for (Animal a : all) {
            if (a.alive && Math.hypot(a.body.x - player.x, a.body.z - player.z) > FAR) {
                a.alive = false;
                a.group.setVisible(false);
            }
            if (!a.alive) settle(a, player, first ? 6 : 24, first ? 34 : 56);
            if (a.alive) live(a, time, dt, player);
        }
    }

    private void live(Animal a, double time, double dt, Body player) {
        double away = Math.hypot(a.body.x - player.x, a.body.z - player.z);
        a.fear = Math.max(0, a.fear - dt);
        if (time > a.until) { // 次にすることを決める
            a.walking = a.fear > 0 || random.nextInt(5) < 2;
            a.grazing = !a.walking && random.nextInt(3) == 0;
            a.wantedYaw = a.yaw + (random.nextDouble() - 0.5) * 3;
            a.until = time + (a.fear > 0 ? 0.6 : 1.5 + random.nextDouble() * 4);
        }
        if (a.walking && a.body.blocked && a.body.ground) {
            if (random.nextInt(3) > 0) a.body.vy = 8.6; // 段を跳ぶか、向きを変える
            else a.wantedYaw += 2;
        }
        double turn = Math.IEEEremainder(a.wantedYaw - a.yaw, 2 * Math.PI);
        a.yaw += Math.clamp(turn, -4 * dt, 4 * dt);
        double pace = a.walking ? a.speed * (a.fear > 0 ? 2.6 : 1) : 0, fromX = a.body.x, fromZ = a.body.z;
        a.body.steer(Math.sin(a.yaw) * pace, Math.cos(a.yaw) * pace, dt);
        if (a.body.wet) a.body.vy = Math.min(a.body.vy + 16 * dt, 1.6);
        a.body.step(dt);
        double moved = Math.hypot(a.body.x - fromX, a.body.z - fromZ);
        a.stride += moved * 3.4 / Math.sqrt(a.high);
        a.swing += ((moved > 0.2 * dt ? 0.7 : 0) - a.swing) * Math.min(1, 8 * dt);
        double leg = Math.sin(a.stride) * a.swing;
        for (int k = 0; k < 4; k++) a.legs[k].setRotation(k == 0 || k == 3 ? leg : -leg, 0, 0);
        double facing = Math.IEEEremainder(Math.atan2(player.x - a.body.x, player.z - a.body.z) - a.yaw, 2 * Math.PI);
        boolean watch = away < 7 && Math.abs(facing) < 1.3 && !a.grazing;
        a.head.setRotation(a.grazing ? 0.9 + 0.08 * Math.sin(time * 9) : 0, watch ? Math.clamp(facing, -0.9, 0.9) : 0, 0);
        a.group.setPosition(a.body.x, a.body.y, a.body.z);
        a.group.setRotation(0, a.yaw, 0);
        if (a.flash > 0 && (a.flash -= dt) <= 0) paint(a, look);
    }

    private static void paint(Animal a, Material with) {
        for (var part : a.group.getChildren()) ((Mesh) part).setMaterial(with);
    }

    /** 視点 {@code (x, y, z)} から向き {@code d} に {@code reach} までで、いちばん近い動物の距離（いなければ負）。{@code hit} なら叩く。 */
    double strike(double x, double y, double z, double[] d, double reach, boolean hit, Effects effects) {
        Animal best = null;
        double nearest = reach;
        for (Animal a : all) {
            if (!a.alive) continue;
            double along = (a.body.x - x) * d[0] + (a.body.y + a.high * 0.6 - y) * d[1] + (a.body.z - z) * d[2];
            double off = Math.sqrt(Math.max(0, sq(a.body.x - x - d[0] * along) + sq(a.body.y + a.high * 0.6 - y - d[1] * along) + sq(a.body.z - z - d[2] * along)));
            if (along > 0 && along < nearest && off < a.high * 0.55) {
                nearest = along;
                best = a;
            }
        }
        if (best == null) return -1;
        if (hit) hurt(best, d, effects);
        return nearest;
    }

    private static double sq(double v) { return v * v; }

    private void hurt(Animal a, double[] d, Effects effects) {
        a.body.vx += d[0] * 7;
        a.body.vz += d[2] * 7;
        if (a.body.ground) a.body.vy = 5;
        a.fear = 4;
        a.until = 0;
        a.wantedYaw = Math.atan2(d[0], d[2]);
        a.yaw = a.wantedYaw;
        a.flash = 0.3;
        paint(a, hurt);
        if (++a.hits < 4) return;
        a.alive = false;
        a.group.setVisible(false);
        effects.puff(a.body.x, a.body.y + a.high / 2, a.body.z);
        effects.drop(Block.MEAT, a.body.x, a.body.y + 0.4, a.body.z, 0, 3, 0);
    }
}
