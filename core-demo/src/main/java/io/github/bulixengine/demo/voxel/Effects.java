package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.function.DoubleConsumer;
import java.util.function.IntPredicate;

/** 世界の中の小さな出来事: 選んだブロックの枠とひび、飛び散る破片、落ちた品物、火のついた TNT。 */
final class Effects {
    private static final int PIECES = 240, DROPS = 64;

    private static final class Drop {
        final int kind;
        final Mesh mesh;
        final Body body;
        double age;

        Drop(int kind, Mesh mesh, Body body) {
            this.kind = kind;
            this.mesh = mesh;
            this.body = body;
        }
    }

    private record Fuse(int x, int y, int z, Mesh mesh, double end) {}

    private final Models models;
    private final Material look;
    private final Chunks chunks;
    private final Random random = new Random(3);
    private final Mesh frame, crack, dust;
    private final BufferGeometry[] cracks = new BufferGeometry[Tiles.CRACKS];
    private final BufferGeometry shards;
    private final ChunkMesh work = new ChunkMesh();
    /** 破片: 位置・速さ・残りの秒・大きさ・絵の中の左上（{@link #WIDE} 個ずつ）と、その絵。 */
    private static final int WIDE = 10;
    private final double[] piece = new double[PIECES * WIDE];
    private final int[] pieceTile = new int[PIECES];
    private int pieces;
    private final List<Drop> drops = new ArrayList<>();
    private final List<Fuse> fuses = new ArrayList<>();

    Effects(Models models, Material look, Chunks chunks) {
        this.models = models;
        this.look = look;
        this.chunks = chunks;
        frame = models.mesh(edges(), models.scene.createMaterial().setColor(0x101010).setUnlit(true).setTransparent(true).setOpacity(0.6), 0, 0, 0);
        Material scratch = models.scene.createMaterial().setUnlit(true).setTransparent(true).setOpacity(0.7).setAlphaTest(0.3).setMap(look.getMap());
        for (int i = 0; i < cracks.length; i++) cracks[i] = models.box(-0.002, -0.002, -0.002, 1.002, 1.002, 1.002, Tiles.id("crack" + i));
        crack = models.mesh(cracks[0], scratch, 0, 0, 0);
        shards = models.scene.createBufferGeometry();
        work.commit(shards);
        dust = models.mesh(shards, look, 0, 0, 0);
        for (Mesh m : new Mesh[] {frame, crack, dust}) {
            m.setCastShadow(false);
            m.setVisible(false);
            models.scene.add(m);
        }
    }

    /** ブロックの 12 本の辺を細い箱で。 */
    private BufferGeometry edges() {
        double t = 0.008, a = -0.003, b = 1.003;
        BufferGeometry out = models.scene.createBufferGeometry();
        for (int axis = 0; axis < 3; axis++) for (int k = 0; k < 4; k++) {
            double[] lo = new double[3], hi = new double[3];
            for (int n = 0, bit = 1; n < 3; n++) {
                boolean along = n == axis, end = !along && (k & bit) != 0;
                lo[n] = along ? a : (end ? b : a) - t;
                hi[n] = along ? b : (end ? b : a) + t;
                if (!along) bit <<= 1;
            }
            models.append(work, lo, hi);
        }
        work.commit(out);
        work.clear();
        return out;
    }

    /** 見ているブロックを枠で囲み、壊れかけならひびを重ねる（{@code progress} は 0〜1）。 */
    void aim(Player.Target at, double progress) {
        boolean cracked = at != null && progress > 0;
        if (frame.isVisible() != (at != null)) frame.setVisible(at != null);
        if (crack.isVisible() != cracked) crack.setVisible(cracked);
        if (at != null) frame.setPosition(at.x(), at.y(), at.z());
        if (!cracked) return;
        BufferGeometry stage = cracks[Math.min(Tiles.CRACKS - 1, (int) (progress * Tiles.CRACKS))];
        if (crack.getGeometry() != stage) crack.setGeometry(stage);
        crack.setPosition(at.x(), at.y(), at.z());
    }

    // ------------------------------------------------------------------ 破片

    private void shard(int tile, double x, double y, double z, double vx, double vy, double vz, double life, double size) {
        if (pieces == PIECES) return;
        int at = pieces * WIDE;
        double[] made = {x, y, z, vx, vy, vz, life, size, random.nextInt(13) / 16.0, random.nextInt(13) / 16.0};
        System.arraycopy(made, 0, piece, at, WIDE);
        pieceTile[pieces++] = tile;
    }

    /** ブロックが壊れて飛び散る破片。 */
    void burst(int x, int y, int z, int kind, int count) {
        int tile = Block.of(kind).side();
        for (int i = 0; i < count; i++) {
            double fx = random.nextDouble(), fy = random.nextDouble(), fz = random.nextDouble();
            shard(tile, x + fx, y + fy, z + fz, (fx - 0.5) * 4, fy * 3 + 0.8, (fz - 0.5) * 4, 0.4 + random.nextDouble() * 0.6, 0.05 + random.nextDouble() * 0.05);
        }
    }

    /** 叩いている面から出る破片。 */
    void chip(Player.Target at, int kind) {
        double[] p = {at.x() + 0.1 + random.nextDouble() * 0.8, at.y() + 0.1 + random.nextDouble() * 0.8, at.z() + 0.1 + random.nextDouble() * 0.8};
        if (at.nx() != 0) p[0] = at.x() + 0.5 + at.nx() * 0.56;
        if (at.ny() != 0) p[1] = at.y() + 0.5 + at.ny() * 0.56;
        if (at.nz() != 0) p[2] = at.z() + 0.5 + at.nz() * 0.56;
        shard(Block.of(kind).side(), p[0], p[1], p[2], at.nx() * 1.2 + random.nextDouble() - 0.5, 1.5, at.nz() * 1.2 + random.nextDouble() - 0.5, 0.5, 0.05);
    }

    /** 白い煙。 */
    void puff(double x, double y, double z) {
        for (int i = 0; i < 18; i++) shard(Tiles.id("wool"), x + random.nextDouble() - 0.5, y + random.nextDouble() - 0.5, z + random.nextDouble() - 0.5,
                random.nextDouble() - 0.5, 2.5 + random.nextDouble(), random.nextDouble() - 0.5, 0.7, 0.1);
    }

    private void dust(double dt, double yaw, double pitch) {
        if (pieces == 0) {
            if (dust.isVisible()) dust.setVisible(false);
            return;
        }
        double rx = Math.cos(yaw), rz = -Math.sin(yaw), ux = Math.sin(yaw) * Math.sin(pitch), uy = Math.cos(pitch), uz = Math.cos(yaw) * Math.sin(pitch); // 視点の右と上
        work.clear();
        for (int i = 0; i < pieces; i++) {
            int p = i * WIDE;
            piece[p + 6] -= dt;
            if (piece[p + 6] <= 0) { // 最後の破片で埋める
                pieces--;
                System.arraycopy(piece, pieces * WIDE, piece, p, WIDE);
                pieceTile[i--] = pieceTile[pieces];
                continue;
            }
            piece[p + 4] -= 14 * dt;
            for (int a = 0; a < 3; a++) {
                double to = piece[p + a] + piece[p + 3 + a] * dt;
                double[] q = {piece[p], piece[p + 1], piece[p + 2]};
                q[a] = to;
                if (Block.solid(chunks.block((int) Math.floor(q[0]), (int) Math.floor(q[1]), (int) Math.floor(q[2])))) {
                    piece[p + 3 + a] = 0;
                    if (a == 1) piece[p + 3] = piece[p + 5] = 0;
                } else {
                    piece[p + a] = to;
                }
            }
            int v = work.face(false);
            for (int c = 0; c < 4; c++) {
                double s = piece[p + 7], r = c == 1 || c == 2 ? s : -s, u = c >= 2 ? s : -s;
                work.vertex(v + c, piece[p] + rx * r + ux * u, piece[p + 1] + s + uy * u, piece[p + 2] + rz * r + uz * u, 0, 1, 0,
                        models.atlas.u(pieceTile[i], piece[p + 8] + (r > 0 ? 0.2 : 0)), models.atlas.v(pieceTile[i], piece[p + 9] + (u > 0 ? 0 : 0.2)), 0.85f, 1, 0);
            }
        }
        work.commit(shards);
        dust.setVisible(pieces > 0);
    }

    // ------------------------------------------------------------------ 落ちた品物

    void drop(int kind, double x, double y, double z, double vx, double vy, double vz) {
        if (kind == Block.AIR) return;
        if (drops.size() == DROPS) drops.removeFirst().mesh.dispose();
        Mesh m = models.mesh(models.item(kind), look, x, y, z);
        m.setScale(Block.of(kind).shape() == Block.Shape.CUBE || Block.of(kind).shape() == Block.Shape.CUTOUT ? 0.26 : 0.4);
        models.scene.add(m);
        Body b = new Body(chunks, 0.12, 0.25);
        b.place(x, y, z);
        b.vx = vx;
        b.vy = vy;
        b.vz = vz;
        drops.add(new Drop(kind, m, b));
    }

    /** ブロックを壊したときに、その中から少し跳ねて出る。 */
    void spill(int kind, int x, int y, int z) {
        drop(kind, x + 0.3 + random.nextDouble() * 0.4, y + 0.3, z + 0.3 + random.nextDouble() * 0.4, random.nextDouble() * 2 - 1, 3, random.nextDouble() * 2 - 1);
    }

    // ------------------------------------------------------------------ TNT

    /** 火をつける（ブロックは消え、同じ所で光って膨らむ）。 */
    void ignite(int x, int y, int z, double time, double after) {
        chunks.set(x, y, z, Block.AIR);
        Mesh m = models.mesh(models.item(Block.TNT), look, x + 0.5, y + 0.5, z + 0.5);
        models.scene.add(m);
        fuses.add(new Fuse(x, y, z, m, time + after));
    }

    private void fuses(double time, Body player, DoubleConsumer blast) {
        for (Fuse f : List.copyOf(fuses)) {
            double left = f.end - time;
            f.mesh.setScale(left < 0.25 ? 1.25 - left : 1 + 0.03 * Math.max(0, Math.sin(time * 20)));
            if (left > 0) continue;
            fuses.remove(f);
            f.mesh.dispose();
            explode(f, time);
            double far = Math.sqrt(Math.pow(player.x - f.x - 0.5, 2) + Math.pow(player.y + 0.9 - f.y - 0.5, 2) + Math.pow(player.z - f.z - 0.5, 2));
            if (far > 7) continue;
            double push = (7 - far) * 1.8 / Math.max(0.5, far);
            player.vx += (player.x - f.x - 0.5) * push;
            player.vz += (player.z - f.z - 0.5) * push;
            player.vy += (7 - far) * 1.4;
            blast.accept((7 - far) * 2.2);
        }
    }

    private void explode(Fuse f, double time) {
        int r = 4;
        for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) {
            int x = f.x + dx, y = f.y + dy, z = f.z + dz, kind = chunks.block(x, y, z);
            if (Math.sqrt(dx * dx + dy * dy + dz * dz) > 2.6 + random.nextDouble() * 1.3 || kind == Block.AIR || kind == Block.WATER || kind == Block.BEDROCK) continue;
            if (kind == Block.TNT) {
                ignite(x, y, z, time, 0.2 + random.nextDouble() * 0.4);
                continue;
            }
            chunks.set(x, y, z, Block.AIR);
            if (random.nextInt(5) == 0) burst(x, y, z, kind, 4);
            if (random.nextInt(6) == 0) spill(Block.of(kind).drop(), x, y, z);
        }
        for (int i = 0; i < 4; i++) puff(f.x + random.nextDouble() * 4 - 1.5, f.y + random.nextDouble() * 3 - 1, f.z + random.nextDouble() * 4 - 1.5);
    }

    // ------------------------------------------------------------------ フレーム

    /**
     * @param take  近くの品物を受け取る（入らなければ偽）
     * @param blast 爆発で受けた傷
     */
    void frame(double time, double dt, Player player, IntPredicate take, DoubleConsumer blast) {
        for (Iterator<Drop> it = drops.iterator(); it.hasNext(); ) {
            Drop d = it.next();
            d.age += dt;
            double dx = player.body.x - d.body.x, dy = player.body.y + 0.7 - d.body.y, dz = player.body.z - d.body.z, far = Math.sqrt(dx * dx + dy * dy + dz * dz);
            boolean pull = d.age > 0.7 && far < 1.9;
            if (pull && far < 0.9 && take.test(d.kind) || d.age > 180) {
                d.mesh.dispose();
                it.remove();
                continue;
            }
            if (pull) {
                d.body.vx = dx / far * 7;
                d.body.vy = dy / far * 7;
                d.body.vz = dz / far * 7;
            } else {
                d.body.steer(0, 0, dt);
            }
            d.body.step(dt);
            d.mesh.setPosition(d.body.x, d.body.y + 0.2 + 0.06 * Math.sin(d.age * 2.6), d.body.z);
            d.mesh.setRotation(0, d.age * 1.4, 0);
        }
        fuses(time, player.body, blast);
        dust(dt, player.yaw, player.pitch);
    }
}
