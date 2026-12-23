package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.TextureAtlas;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * 視点のまわりの塊の世界。
 *
 * <p>塊は 2 段で作る: 地形を埋め（{@link Terrain#generate}）、まわり 8 個がそろったら光を広げて形を組む（{@link Mesher}）。どちらも {@code builders} で
 * 動かし、終わったら論理の側へ戻す。このクラスの状態と場面は論理の側だけが触り、塊のブロックの配列は一度できたら書き換えない（変えるときは
 * 写しに替える）ので、組んでいるスレッドは写さずに読める。形へ取り込む数はフレームごとに限り、一度に大量の形が届いて 1 フレームの GPU への
 * 転送が膨らむことも無い。</p>
 */
final class Chunks {
    /** 地上にいる間に、空の光の届かない面を映す近さ（塊）と、同時に動かす仕事の数。 */
    private static final int DEEP = 3, JOBS = 6;

    /** 塊 1 つ。{@code blocks} は地形を埋めるまで null。 */
    private static final class Chunk {
        final int cx, cz;
        byte[] blocks;
        Mesh ground, deep, water;
        long groundPrint, deepPrint, waterPrint;
        /** 変更の番号と、組んだ形の番号（違えば組み直す）。 */
        int wanted = 1, built;
        boolean busy;
        /** 光の届かない面があるが、まだ見えないので形にしていない。 */
        boolean deepLater;

        Chunk(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }
    }

    private final Scene scene;
    private final Material groundLook, waterLook;
    private final TextureAtlas atlas;
    private final int radius, perFrame;
    private final Executor builders;
    private final Consumer<Runnable> logic;
    /** 地面・水の塊を集めた物（レイは地面だけに当てる）。 */
    final Group land, sea;
    private final Map<Long, Chunk> loaded = new HashMap<>();
    /** 利用者が変えたブロック（塊 → 塊の中の位置 → 種類）。塊を外しても残る。 */
    private final Map<Long, Map<Integer, Integer>> edits = new HashMap<>();
    private final ArrayDeque<Mesher> idle = new ArrayDeque<>();
    private int centerX = Integer.MIN_VALUE, centerZ;
    private int commits, running;
    private boolean below;
    /** このフレームで、まだ組み始めてよい形の数。 */
    private int allowed;
    /** 最後に引いた塊（ブロックは同じ塊を続けて引くことが多い）。 */
    private Chunk recent;

    /** @param perFrame 1 フレームに組み始める形の数 */
    Chunks(Scene scene, TextureAtlas atlas, Material groundLook, Material waterLook, int radius, Executor builders, int perFrame, Consumer<Runnable> logic) {
        this.scene = scene;
        this.atlas = atlas;
        this.groundLook = groundLook;
        this.waterLook = waterLook;
        this.radius = radius;
        this.builders = builders;
        this.logic = logic;
        this.land = scene.createGroup();
        this.sea = scene.createGroup();
        scene.add(land);
        scene.add(sea);
        this.perFrame = this.allowed = perFrame;
        for (int i = 0; i < Math.min(perFrame, JOBS); i++) idle.add(new Mesher());
    }

    private static long key(int cx, int cz) { return (long) cx << 32 | cz & 0xFFFFFFFFL; }

    /** 形へ取り込んだ回数。 */
    int commits() { return commits; }

    /** 映す塊の数。 */
    int count() {
        int n = 0;
        for (Chunk c : loaded.values()) if (shown(c)) n++;
        return n;
    }

    /** 映す塊のうち、まだ組み終えていない数。 */
    int pending() {
        int n = 0;
        for (Chunk c : loaded.values()) if (shown(c) && c.built != c.wanted) n++;
        return n;
    }

    /** 今ある塊が映している形の数。 */
    int shapes() {
        int n = 0;
        for (Chunk c : loaded.values()) for (Mesh m : new Mesh[] {c.ground, c.deep, c.water}) if (m != null && m.isVisible()) n++;
        return n;
    }

    // ------------------------------------------------------------------ ブロック

    private Chunk chunk(int cx, int cz) {
        if (recent == null || recent.cx != cx || recent.cz != cz) recent = loaded.get(key(cx, cz));
        return recent;
    }

    /** この列の地形がもうあるか。 */
    boolean ready(int x, int z) {
        Chunk c = chunk(x >> 4, z >> 4);
        return c != null && c.blocks != null;
    }

    /** ブロックの種類（まだ無い塊は空気）。 */
    int block(int x, int y, int z) {
        Chunk c = chunk(x >> 4, z >> 4);
        return c == null || c.blocks == null || y < 0 || y >= Terrain.HEIGHT ? Block.AIR : c.blocks[Terrain.at(x & 15, y, z & 15)];
    }

    /** 立てる高さ（{@code from} から下へ見て、最初の固いブロックの上）。 */
    int floor(int x, int from, int z) {
        for (int y = Math.min(from, Terrain.HEIGHT - 1); y >= 0; y--) if (Block.solid(block(x, y, z))) return y + 1;
        return 0;
    }

    void set(int x, int y, int z, int kind) {
        if (y < 0 || y >= Terrain.HEIGHT) return;
        int cx = x >> 4, cz = z >> 4, at = Terrain.at(x & 15, y, z & 15);
        Chunk c = chunk(cx, cz);
        if (c != null && c.blocks != null && c.blocks[at] == kind) return; // まだ埋めていない塊なら、今の種類は分からない
        edits.computeIfAbsent(key(cx, cz), k -> new HashMap<>()).put(at, kind);
        if (c == null || c.blocks == null) return; // 埋めるときに重ねる
        c.blocks = c.blocks.clone();
        c.blocks[at] = (byte) kind;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) { // 光は隣の塊まで届く（形が変わらなければ取り込まない）
            Chunk near = loaded.get(key(cx + dx, cz + dz));
            if (near != null) near.wanted++;
        }
    }

    // ------------------------------------------------------------------ 足す・外す・組む

    /** 視点が地下にあるか（地下なら、洞窟の面を遠くまで映す）。 */
    void below(boolean now) {
        if (below == now) return;
        below = now;
        for (Chunk c : loaded.values()) show(c);
    }

    /** フレームの頭で: 視点が {@code (x, z)} にある。届く塊を足し、遠い塊を外し、変わった塊を組み始める。 */
    void frame(double x, double z) {
        allowed = perFrame;
        around((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        pump();
    }

    private void around(int cx, int cz) {
        if (cx == centerX && cz == centerZ || radius < 0) return;
        centerX = cx;
        centerZ = cz;
        recent = null;
        for (Iterator<Chunk> it = loaded.values().iterator(); it.hasNext(); ) {
            Chunk c = it.next();
            if (far(c.cx, c.cz) > radius + 3) {
                it.remove();
                drop(c.ground);
                drop(c.deep);
                drop(c.water);
            } else {
                show(c);
            }
        }
        for (int dx = -radius - 2; dx <= radius + 2; dx++) for (int dz = -radius - 2; dz <= radius + 2; dz++) {
            int nx = cx + dx, nz = cz + dz; // 映す塊の 1 つ外まで地形を埋める（光と面に要る）
            if (Math.hypot(dx, dz) <= radius + 1.5) loaded.computeIfAbsent(key(nx, nz), k -> new Chunk(nx, nz));
        }
    }

    private double far(int cx, int cz) { return Math.hypot(cx - centerX, cz - centerZ); }

    private boolean shown(Chunk c) { return far(c.cx, c.cz) <= radius; }

    /** 半径の外に残した塊は隠す（通って来た道に依らず、同じ所からは同じ世界が見える）。 */
    private void show(Chunk c) {
        boolean near = shown(c);
        if (c.ground != null) c.ground.setVisible(near);
        if (c.water != null) c.water.setVisible(near);
        boolean seen = deepSeen(c);
        if (c.deep != null) c.deep.setVisible(seen);
        if (!seen || !c.deepLater) return;
        c.deepLater = false;
        c.wanted++;
    }

    private boolean deepSeen(Chunk c) { return shown(c) && (below || far(c.cx, c.cz) <= DEEP); }

    private static void drop(Mesh mesh) {
        if (mesh == null) return;
        BufferGeometry shape = mesh.getGeometry();
        mesh.dispose();
        if (shape != null) shape.dispose();
    }

    /** 空いている仕事を、近い塊から割り当てる（利用者が変えた塊を先に）。 */
    private void pump() {
        while (running < JOBS) {
            Chunk next = null;
            double best = Double.MAX_VALUE;
            for (Chunk c : loaded.values()) {
                if (c.busy || c.blocks != null && (c.built == c.wanted || allowed == 0 || idle.isEmpty() || !shown(c))) continue;
                double score = far(c.cx, c.cz) - (c.built > 0 ? 1000 : c.blocks == null ? 1.5 : 0);
                if (score < best && (c.blocks == null || surrounded(c))) {
                    best = score;
                    next = c;
                }
            }
            if (next == null) return;
            next.busy = true;
            running++;
            if (next.blocks == null) fill(next);
            else mesh(next);
        }
    }

    private boolean surrounded(Chunk c) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            Chunk near = loaded.get(key(c.cx + dx, c.cz + dz));
            if (near == null || near.blocks == null) return false;
        }
        return true;
    }

    private void fill(Chunk c) {
        builders.execute(() -> {
            byte[] made = Terrain.generate(c.cx, c.cz);
            logic.accept(() -> {
                edits.getOrDefault(key(c.cx, c.cz), Map.of()).forEach((at, kind) -> made[at] = (byte) (int) kind);
                c.blocks = made;
                done(c);
            });
        });
    }

    private void mesh(Chunk c) {
        allowed--;
        Mesher job = idle.poll();
        int revision = c.wanted;
        byte[][] around = new byte[9][];
        for (int k = 0; k < 9; k++) around[k] = loaded.get(key(c.cx + k / 3 - 1, c.cz + k % 3 - 1)).blocks;
        builders.execute(() -> {
            job.build(around, atlas);
            long ground = job.ground.print(), dark = job.deep.print(), water = job.water.print();
            logic.accept(() -> {
                long deep = dark;
                if (!scene.isDisposed() && loaded.get(key(c.cx, c.cz)) == c && revision == c.wanted) { // 外した・その後に変わった塊は捨てて組み直す
                    boolean first = c.built == 0;
                    c.built = revision;
                    boolean needed = deepSeen(c);
                    c.deepLater = !needed && deep != 0;
                    if (c.deepLater) { // 地表と同じくらいの量があるので、見える所に来るまで GPU へ送らない
                        drop(c.deep);
                        c.deep = null;
                        deep = 0;
                    }
                    if (first || ground != c.groundPrint || deep != c.deepPrint || water != c.waterPrint) commits++;
                    if (ground != c.groundPrint) c.ground = put(c, c.ground, job.ground, land, groundLook);
                    if (deep != c.deepPrint && (deep != 0 || c.deep != null)) c.deep = put(c, c.deep, job.deep, land, groundLook);
                    if (water != c.waterPrint) c.water = put(c, c.water, job.water, sea, waterLook);
                    show(c);
                    c.groundPrint = ground;
                    c.deepPrint = deep;
                    c.waterPrint = water;
                }
                idle.add(job);
                done(c);
            });
        });
    }

    private void done(Chunk c) {
        c.busy = false;
        running--;
        if (!scene.isDisposed()) pump();
    }

    private Mesh put(Chunk c, Mesh mesh, ChunkMesh built, Group parent, Material look) {
        if (mesh != null) {
            built.commit(mesh.getGeometry());
            return mesh;
        }
        BufferGeometry shape = scene.createBufferGeometry();
        built.commit(shape);
        Mesh made = scene.createMesh(shape, look);
        made.setPosition(c.cx * Terrain.SIZE, 0, c.cz * Terrain.SIZE);
        if (parent == sea) made.setCastShadow(false);
        parent.add(made);
        return made;
    }
}
