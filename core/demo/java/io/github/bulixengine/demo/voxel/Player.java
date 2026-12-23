package io.github.bulixengine.demo.voxel;

import java.util.Set;

/** 遊ぶ人: 向き・歩き・跳ね・泳ぎ・体力と、見ているブロック。 */
final class Player {
    static final double EYE = 1.62, SIGHT = 70;
    static final int FULL = 20;
    private static final double WALK = 4.3, SPRINT = 5.7, SNEAK = 1.4, JUMP = 8.6, TURN = 0.003;
    static final double REACH = 5;

    /** 見ているブロックと、当たった面の向き。 */
    record Target(int x, int y, int z, int nx, int ny, int nz) {
        boolean same(Target t) { return t != null && t.x == x && t.y == y && t.z == z; }
    }

    final Body body;
    private final Chunks chunks;
    double yaw, pitch;
    /** 体力と満腹度（0〜20）。 */
    int health = FULL, food = FULL;
    boolean autoJump = true, sprinting;
    /** 画角（走ると少し広がる）と、歩いた長さ（手と視点の揺れ）。 */
    double sight = SIGHT, strode;
    private double bob, crouch, top, tired, healing;

    Player(Chunks chunks) {
        this.chunks = chunks;
        this.body = new Body(chunks, 0.3, 1.8);
    }

    void stand(double x, double y, double z, double yaw, double pitch) {
        body.place(x, y, z);
        this.yaw = yaw;
        this.pitch = pitch;
        top = y;
        bob = crouch = 0;
        sight = SIGHT;
    }

    void turn(double dx, double dy) {
        yaw -= dx * TURN;
        pitch = Math.clamp(pitch - dy * TURN, -1.55, 1.55);
    }

    double eyeY() { return body.y + EYE - crouch * 0.3 + Math.abs(Math.sin(strode * 1.6)) * 0.07 * bob; }

    /** 視点の横揺れ（左右、ブロック）。 */
    double sway() { return Math.cos(strode * 1.6) * 0.05 * bob; }

    double[] direction() {
        return new double[] {-Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), -Math.cos(yaw) * Math.cos(pitch)};
    }

    /**
     * {@code held} のキーで {@code dt} 秒動く。
     *
     * @return 落ちて受けた傷（0 なら無し）
     */
    int step(double dt, Set<String> held, boolean dashing) {
        double ahead = on(held, "KeyW") - on(held, "KeyS"), side = on(held, "KeyD") - on(held, "KeyA"), length = Math.max(1, Math.hypot(ahead, side));
        boolean sneak = held.contains("ShiftLeft"), jump = held.contains("Space");
        sprinting = dashing && ahead > 0 && !sneak && food > 6;
        double speed = (sneak ? SNEAK : sprinting ? SPRINT : WALK) * (body.wet ? 0.55 : 1) / length;
        body.careful = sneak;
        body.steer((-Math.sin(yaw) * ahead + Math.cos(yaw) * side) * speed, (-Math.cos(yaw) * ahead - Math.sin(yaw) * side) * speed, dt);
        if (body.wet && jump) body.vy = Math.min(body.vy + 22 * dt, 3.2);
        else if (body.ground && (jump || autoJump && !sneak && body.blocked && (ahead != 0 || side != 0) && clear(ahead, side))) body.vy = JUMP;
        double fromX = body.x, fromZ = body.z;
        boolean climbing = body.wet;
        body.step(dt);
        if (climbing && body.blocked && jump) body.vy = 6; // 岸へ上がる
        double moved = Math.hypot(body.x - fromX, body.z - fromZ);
        double ease = Math.min(1, 10 * dt);
        if (body.ground) strode += moved;
        bob += ((body.ground && moved > 0.5 * dt ? 1 : 0) - bob) * ease;
        crouch += ((sneak ? 1 : 0) - crouch) * ease;
        sight += ((sprinting && moved > 0 ? SIGHT + 8 : SIGHT) - sight) * ease;
        live(dt, moved);
        return fall();
    }

    private static int on(Set<String> held, String key) { return held.contains(key) ? 1 : 0; }

    /** 進む先が 1 段だけの段差か（跳べば上がれる）。 */
    private boolean clear(double ahead, double side) {
        double dx = -Math.sin(yaw) * ahead + Math.cos(yaw) * side, dz = -Math.cos(yaw) * ahead - Math.sin(yaw) * side, n = Math.hypot(dx, dz) / 0.4;
        return !body.hits(body.x + dx / n, body.y + 1.05, body.z + dz / n) && !body.hits(body.x, body.y + 1.05, body.z);
    }

    /** 走ると腹が減り、満腹なら体力が戻る。 */
    private void live(double dt, double moved) {
        tired += moved * (sprinting ? 0.02 : 0.004);
        if (tired >= 1) {
            tired--;
            food = Math.max(0, food - 1);
        }
        healing = health < FULL && food >= 14 ? healing + dt : 0;
        if (healing < 2) return;
        healing = 0;
        health++;
        tired += 0.4;
    }

    private int fall() {
        if (body.ground || body.wet) {
            int hurt = body.wet ? 0 : (int) Math.max(0, Math.ceil(top - body.y - 3.2));
            top = body.y;
            health = Math.max(0, health - hurt);
            return hurt;
        }
        top = Math.max(top, body.y);
        return 0;
    }

    /** 真ん中の線が最初に通るブロック（水は通り抜ける。届かなければ null）。 */
    Target look() {
        double[] d = direction(), p = {body.x, body.y + EYE - crouch * 0.3, body.z}, next = new double[3], step = new double[3];
        int[] at = new int[3], way = new int[3], face = new int[3];
        for (int a = 0; a < 3; a++) {
            at[a] = (int) Math.floor(p[a]);
            way[a] = d[a] > 0 ? 1 : -1;
            step[a] = d[a] == 0 ? Double.MAX_VALUE : Math.abs(1 / d[a]);
            next[a] = d[a] == 0 ? Double.MAX_VALUE : (d[a] > 0 ? at[a] + 1 - p[a] : p[a] - at[a]) * step[a];
        }
        for (double far = 0; far <= REACH; ) {
            int kind = chunks.block(at[0], at[1], at[2]);
            if (kind != Block.AIR && kind != Block.WATER) return new Target(at[0], at[1], at[2], face[0], face[1], face[2]);
            int a = next[0] < next[1] ? next[0] < next[2] ? 0 : 2 : next[1] < next[2] ? 1 : 2;
            far = next[a];
            next[a] += step[a];
            at[a] += way[a];
            face[0] = face[1] = face[2] = 0;
            face[a] = -way[a];
        }
        return null;
    }
}
