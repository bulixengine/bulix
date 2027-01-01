package io.github.bulixengine.demo.voxel;

/** 世界の中の体（箱）: 重力・ブロックとの当たり・水の浮き。遊ぶ人・動物・落ちた品物が使う。 */
final class Body {
    private static final double GRAVITY = 28, GAP = 1e-4, STEP = 0.4;

    /** 足もとの真ん中と速さ（ブロック / 秒）。 */
    double x, y, z, vx, vy, vz;
    /** 横の半分の幅と高さ。 */
    final double half, high;
    /** 地面に立っている・水の中・横が壁でふさがれた。 */
    boolean ground, wet, blocked;
    /** 縁から落ちない（しゃがみ）。 */
    boolean careful;
    private final Chunks chunks;

    Body(Chunks chunks, double half, double high) {
        this.chunks = chunks;
        this.half = half;
        this.high = high;
    }

    void place(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
        vx = vy = vz = 0;
    }

    /** 横の速さを {@code (tx, tz)} へ寄せる（地面では速く、空中では遅く効く）。 */
    void steer(double tx, double tz, double dt) {
        double k = Math.min(1, (ground ? 14 : wet ? 6 : 4) * dt);
        vx += (tx - vx) * k;
        vz += (tz - vz) * k;
    }

    /** {@code dt} 秒進める。地形がまだ無い所では止まったまま。 */
    void step(double dt) {
        if (!chunks.ready((int) Math.floor(x), (int) Math.floor(z))) return;
        wet = chunks.block((int) Math.floor(x), (int) Math.floor(y + Math.min(0.4, high / 2)), (int) Math.floor(z)) == Block.WATER;
        vy = wet ? Math.max(vy - GRAVITY * 0.3 * dt, -2.4) : Math.max(vy - GRAVITY * dt, -50);
        blocked = false;
        double longest = Math.max(Math.abs(vy), Math.max(Math.abs(vx), Math.abs(vz))) * dt;
        int parts = Math.max(1, (int) Math.ceil(longest / STEP)); // 速くてもブロックをすり抜けない
        for (int i = 0; i < parts; i++) part(dt / parts);
    }

    private void part(double dt) {
        boolean edge = careful && ground;
        double to = y + vy * dt;
        ground = false;
        if (hits(x, to, z) && !hits(x, y, z)) {
            ground = vy < 0;
            to = vy < 0 ? Math.floor(to) + 1 + GAP : Math.floor(to + high) - high - GAP;
            vy = 0;
        }
        y = to;
        double nx = x + vx * dt;
        if (hits(nx, y, z) && !hits(x, y, z)) {
            nx = vx > 0 ? Math.floor(nx + half) - half - GAP : Math.floor(nx - half) + 1 + half + GAP;
            vx = 0;
            blocked = true;
        } else if (edge && !hits(nx, y - 0.1, z)) {
            nx = x;
        }
        x = nx;
        double nz = z + vz * dt;
        if (hits(x, y, nz) && !hits(x, y, z)) {
            nz = vz > 0 ? Math.floor(nz + half) - half - GAP : Math.floor(nz - half) + 1 + half + GAP;
            vz = 0;
            blocked = true;
        } else if (edge && !hits(x, y - 0.1, nz)) {
            nz = z;
        }
        z = nz;
    }

    /** 足もとが {@code (px, py, pz)} のとき、固いブロックに重なるか。 */
    boolean hits(double px, double py, double pz) {
        for (int bx = (int) Math.floor(px - half); bx <= (int) Math.floor(px + half); bx++) {
            for (int bz = (int) Math.floor(pz - half); bz <= (int) Math.floor(pz + half); bz++) {
                for (int by = (int) Math.floor(py); by <= (int) Math.floor(py + high); by++) if (Block.solid(chunks.block(bx, by, bz))) return true;
            }
        }
        return false;
    }

    /** ブロック {@code (bx, by, bz)} に重なるか。 */
    boolean overlaps(int bx, int by, int bz) {
        return bx + 1 > x - half && bx < x + half && bz + 1 > z - half && bz < z + half && by + 1 > y && by < y + high;
    }
}
