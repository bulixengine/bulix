package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.extension.scene3d.AmbientLight;
import io.github.bulixengine.extension.scene3d.DirectionalLight;
import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Quaternion;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Vector3;

/** 空と光: 太陽・月・星・雲、上ほど濃い空、昼と夜の色。どれも視点に付いて動き、霧は掛からない。 */
final class Sky {
    /** 1 日の長さ（秒）と、始まりの時刻（0 = 日の出、0.25 = 昼、0.5 = 日の入り）。 */
    private static final double DAY = 600, START = 0.13;
    /** 光と色を変える間隔（秒）。 */
    private static final double TICK = 0.25;
    private static final int CLOUDS = 48, CELL = 12, LEVEL = 104;
    private static final int[] HORIZON = {0xB9D4F5, 0x0A0E1C}, ZENITH = {0x5B93E8, 0x04060E}, DEEP = {0x1B3F7A, 0x0A1730};
    private static final int SUNSET = 0xF2A067;

    private final Scene scene;
    private final double near, far;
    final DirectionalLight sun;
    private final AmbientLight air;
    private final Group turning, clouds;
    private final Mesh dome;
    private final Material domeLook, starLook, cloudLook;
    private final ChunkMesh work = new ChunkMesh();
    private long tick = -1;
    private boolean wasUnder;

    /** @param sight 見える遠さ（ブロック） */
    Sky(Scene scene, double sight) {
        this.scene = scene;
        this.near = sight * 0.6;
        this.far = sight * 0.98;
        sun = scene.createDirectionalLight(0xFFFFFF, 1);
        sun.setCastShadow(true);
        sun.setShadowDistance(56);
        scene.add(sun);
        air = scene.createAmbientLight(0xFFFFFF, 1);
        scene.add(air);
        scene.setBlockLight(0xFFB868, 0.95);

        domeLook = look().setDoubleSided(true).setTransparent(true);
        dome = dome();
        scene.add(dome);
        turning = scene.createGroup();
        scene.add(turning);
        starLook = look().setTransparent(true).setOpacity(0);
        turning.add(shape(this::stars, starLook));
        turning.add(shape(() -> square(380, 32, 0xFFF6C8), look()));
        turning.add(shape(() -> square(-380, 20, 0xDDE4F2), look()));
        cloudLook = look().setTransparent(true).setOpacity(0.78);
        clouds = scene.createGroup();
        scene.add(clouds);
        Mesh first = shape(this::clouds, cloudLook);
        for (int i = 0; i < 9; i++) {
            Mesh m = i == 0 ? first : scene.createMesh(first.getGeometry(), cloudLook);
            m.setCastShadow(false);
            m.setPosition((i % 3 - 1) * CLOUDS * CELL, 0, (i / 3 - 1) * CLOUDS * CELL);
            clouds.add(m);
        }
    }

    private Material look() { return scene.createMaterial().setUnlit(true).setFog(false); }

    private Mesh shape(Runnable build, Material look) {
        work.clear();
        build.run();
        var geometry = scene.createBufferGeometry();
        work.commit(geometry);
        Mesh m = scene.createMesh(geometry, look);
        m.setCastShadow(false);
        return m;
    }

    // ------------------------------------------------------------------ 形

    /** 上半分の球。地平線では透け（背景 = 霧の色が見える）、真上ほど濃い。 */
    private Mesh dome() {
        return shape(() -> {
            for (int ring = 0; ring < 8; ring++) for (int k = 0; k < 24; k++) {
                int v = work.face(false);
                for (int c = 0; c < 4; c++) {
                    double up = (ring + (c >= 2 ? 1 : 0)) / 8.0 * Math.PI / 2, round = (k + (c == 1 || c == 2 ? 1 : 0)) / 24.0 * 2 * Math.PI;
                    point(v + c, Math.cos(up) * Math.cos(round) * 900, Math.sin(up) * 900, Math.cos(up) * Math.sin(round) * 900, 0xFFFFFF, Math.min(1, Math.sin(up) * 1.5));
                }
            }
        }, domeLook);
    }

    private void point(int v, double x, double y, double z, int rgb, double alpha) {
        work.vertex(v, x, y, z, 0, 1, 0, 0, 0, 1, 1, 0);
        work.tint(v, (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, (float) alpha);
    }

    /** x 軸の上（{@code at}）に、原点を向いた四角を足す。 */
    private void square(double at, double half, int rgb) {
        int v = work.face(false);
        double s = Math.signum(at);
        for (int c = 0; c < 4; c++) point(v + c, at, c < 2 ? -half : half, (c == 1 || c == 2 ? half : -half) * s, rgb, 1);
    }

    private void stars() {
        for (int i = 0; i < 420; i++) {
            double a = Terrain.hash(i, 1, 0, 61) % 6283 / 1000.0, h = Terrain.hash(i, 2, 0, 61) % 2000 / 1000.0 - 1, r = Math.sqrt(1 - h * h);
            double x = r * Math.cos(a), z = r * Math.sin(a), size = 0.7 + Terrain.hash(i, 3, 0, 61) % 10 * 0.09;
            double ux = -Math.sin(a), uz = Math.cos(a), wx = -h * Math.cos(a), wy = r, wz = -h * Math.sin(a); // 見る向きに直交する 2 つ
            int v = work.face(false);
            for (int c = 0; c < 4; c++) {
                double p = (c == 1 || c == 2 ? size : -size), q = c >= 2 ? size : -size;
                point(v + c, x * 420 + ux * p + wx * q, h * 420 + wy * q, z * 420 + uz * p + wz * q, 0xFFFFFF, 1);
            }
        }
    }

    private static boolean cloudy(int x, int z) {
        x = Math.floorMod(x, CLOUDS);
        z = Math.floorMod(z, CLOUDS);
        double wrapX = Math.sin(x * 2 * Math.PI / CLOUDS), wrapX2 = Math.cos(x * 2 * Math.PI / CLOUDS); // 端でつながる雑音
        double wrapZ = Math.sin(z * 2 * Math.PI / CLOUDS), wrapZ2 = Math.cos(z * 2 * Math.PI / CLOUDS);
        double n = Terrain.noise(wrapX * 2.6 + wrapZ * 3.1 + 40, wrapX2 * 2.6 + wrapZ2 * 3.1 + 40, 71) + 0.35 * Terrain.noise(wrapX * 7 - wrapZ2 * 6 + 40, wrapX2 * 7 + wrapZ * 6 + 40, 72);
        return n > 0.78;
    }

    /** 雲の升を 1 つの形に（隣の雲との間の壁は作らない）。 */
    private void clouds() {
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int x = 0; x < CLOUDS; x++) for (int z = 0; z < CLOUDS; z++) {
            if (!cloudy(x, z)) continue;
            double px = x * CELL, pz = z * CELL, high = 4;
            quad(0xE6ECF4, px, 0, pz, CELL, 0, 0, 0, 0, CELL);
            quad(0xFFFFFF, px, high, pz + CELL, CELL, 0, 0, 0, 0, -CELL);
            for (int[] s : sides) {
                if (cloudy(x + s[0], z + s[1])) continue;
                double ax = px + (s[0] > 0 || s[1] < 0 ? CELL : 0), az = pz + (s[0] > 0 || s[1] > 0 ? CELL : 0); // 外から見て左の下
                quad(s[0] != 0 ? 0xF0F4F9 : 0xF7FAFD, ax, 0, az, s[1] * CELL, 0, -s[0] * CELL, 0, high, 0);
            }
        }
    }

    private void quad(int rgb, double x, double y, double z, double rx, double ry, double rz, double ux, double uy, double uz) {
        int v = work.face(false);
        for (int c = 0; c < 4; c++) {
            int r = c == 1 || c == 2 ? 1 : 0, u = c >= 2 ? 1 : 0;
            point(v + c, x + rx * r + ux * u, y + ry * r + uy * u, z + rz * r + uz * u, rgb, 1);
        }
    }

    // ------------------------------------------------------------------ 時刻

    private static double clock(double time) { return (time / DAY + START) % 1; }

    /** 時刻の表示（日の出が 6 時）。 */
    static String watch(double time) {
        int minutes = (int) (clock(time) * 1440 + 360) % 1440;
        return minutes / 60 + ":" + (minutes % 60 < 10 ? "0" : "") + minutes % 60;
    }

    /** {@code time} の時計を {@code hour} 時（{@link #watch}）へ合わせるために足す秒。 */
    static double until(double time, double hour) { return (Math.floorMod((long) Math.round((hour - 6) * 1000), 24_000L) / 24_000.0 - START + 1) % 1 * DAY - time % DAY; }

    /** 視点 {@code (x, y, z)}・始まりから {@code time} 秒の空にする。 */
    void frame(double time, double x, double y, double z, boolean under) {
        dome.setPosition(x, y - 40, z);
        turning.setPosition(x, y, z);
        double span = CLOUDS * CELL, drift = time * 1.2;
        clouds.setPosition(Math.floor((x - drift) / span) * span + drift, LEVEL, Math.floor(z / span) * span);
        long now = (long) (time / TICK);
        if (now == tick && under == wasUnder) return;
        tick = now;
        wasUnder = under;
        double angle = clock(now * TICK) * 2 * Math.PI, up = Math.sin(angle);
        double day = Math.clamp((up + 0.12) / 0.34, 0, 1), dusk = Math.max(0, 1 - Math.abs(up) * 4);
        day = day * day * (3 - 2 * day);
        turning.setQuaternion(new Quaternion().setFromAxisAngle(new Vector3(1, 0, 0), 0.337).multiply(new Quaternion().setFromAxisAngle(new Vector3(0, 0, 1), angle)));
        boolean night = up < -0.02;
        double c = night ? -Math.cos(angle) : Math.cos(angle), s = Math.max(night ? -up : up, 0.18);
        sun.setDirection(-c, -s, -s * 0.35);
        sun.setColor(mix(night ? 0x8FA8E0 : 0xFFF3DC, 0xFFB070, night ? 0 : dusk));
        sun.setIntensity(night ? 0.14 * Math.min(1, -up * 4) : 0.75 * Math.min(1, Math.max(0, up) * 5));
        air.setColor(mix(0x8CA0D8, 0xE4EEFF, day));
        air.setIntensity(0.1 + 0.46 * day);
        int haze = mix(mix(HORIZON[1], HORIZON[0], day), SUNSET, dusk * 0.55);
        if (under) {
            int deep = mix(DEEP[1], DEEP[0], day);
            scene.setBackground(0xFF000000 | deep);
            scene.setFog(deep, 1, 22);
        } else {
            scene.setBackground(0xFF000000 | haze);
            scene.setFog(haze, near, far);
        }
        dome.setVisible(!under);
        turning.setVisible(!under);
        clouds.setVisible(!under);
        domeLook.setColor(mix(ZENITH[1], ZENITH[0], day));
        starLook.setOpacity(Math.round((1 - day) * 200) / 255.0);
        cloudLook.setColor(mix(mix(0x20263A, 0xFFFFFF, day), 0xFFC7A0, dusk * 0.6));
    }

    static int mix(int a, int b, double t) {
        int out = 0;
        for (int shift = 0; shift <= 16; shift += 8) out |= (int) Math.round((a >> shift & 255) + ((b >> shift & 255) - (a >> shift & 255)) * t) << shift;
        return out;
    }
}
