package io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.Fog3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LightDesc;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.SceneLook;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import io.github.bulixengine.spi.gpu.description.BlendOp;

/**
 * {@link SoftwareScene3DRasterizer} の画素の色。GL / Vulkan 版（{@code Scene3DShaderSources.SCENE3D_FRAGMENT}）と同じ式で、色はどれも計算の値
 * （{@link WorkingColor}）。
 * 不変で、作業用の配列は呼び手（タイル）が {@link #scratch} で持つ。
 */
final class Scene3DShader {
    /**
     * 頂点から補間する値の並び: ワールド位置 3・法線 3・uv 2・基本色（RGB と不透明さ）4・光（空・ブロック）2・頂点の色（RGB。光る色に掛ける
     * 材質だけが読む）3。
     */
    static final int NORMAL = 3, UV = 6, COLOR = 8, LIGHT = 12, TINT = 14, VALUES = 17;

    private final float lr, lg, lb, lx, ly, lz;
    private final float[] ambient, block;
    private final float eyeX, eyeY, eyeZ, eyeOffset;
    private final float[] extra;
    private final int extraCount;
    private final SceneLook look;
    private final WorkingColor working;
    private final float[] fog;
    /** 背景の不透明さ。 */
    private final float backing;

    Scene3DShader(Scene3DSnapshot world, CameraSpec cam) {
        LightDesc l = world.light();
        this.look = world.look();
        this.working = look.working();
        this.extra = l.extraData().clone();
        this.extraCount = l.extraCount();
        float li = l.intensity();
        this.lr = l.lightR() * li;
        this.lg = l.lightG() * li;
        this.lb = l.lightB() * li;
        this.ambient = new float[] {l.ambientR(), l.ambientG(), l.ambientB()};
        this.block = new float[] {look.blockLight(16), look.blockLight(8), look.blockLight(0)};
        // 光が進む向きの逆（面から光源へ）
        float len = (float) Math.sqrt(l.dirX() * l.dirX() + l.dirY() * l.dirY() + l.dirZ() * l.dirZ());
        this.lx = -l.dirX() / len;
        this.ly = -l.dirY() / len;
        this.lz = -l.dirZ() / len;
        this.eyeX = cam.viewX();
        this.eyeY = cam.viewY();
        this.eyeZ = cam.viewZ();
        this.eyeOffset = cam.viewOffset();
        this.fog = new float[] {look.fogColor(16), look.fogColor(8), look.fogColor(0)};
        this.backing = (look.clearColorArgb() >>> 24) / 255f;
    }

    /** 1 つのタイルの作業用の配列。 */
    static final class Scratch {
        final float[] v = new float[VALUES], texel = new float[8], base = new float[3], lit = new float[3];
        /** 結果: RGB（不透明さを掛けた値。上限なし）と不透明さ。 */
        final float[] out = new float[4];
    }

    /**
     * 三角形の値 {@code values}（{@code at} から 3 頂点ぶん）を重み {@code (f0, f1, f2)} で補間し、色を {@code s.out} へ書く。
     * {@code lod} は画像の縮小した段の選び方（{@code Texture3D.sample}）。アルファテストで捨てるなら偽。
     */
    boolean shade(float[] values, int at, boolean back, MaterialDesc m, float f0, float f1, float f2, float lod, Scratch s) {
        float[] v = s.v, base = s.base, lit = s.lit;
        for (int c = 0, n = m.emissiveVertexColors() ? VALUES : TINT; c < n; c++) v[c] = f0 * values[at + c] + f1 * values[at + VALUES + c] + f2 * values[at + VALUES * 2 + c];
        float alpha = v[COLOR + 3];
        for (int c = 0; c < 3; c++) base[c] = v[COLOR + c];
        if (m.baseColorMap() != null) { // ベースカラー画像を基本色に掛ける（GL 版の uBaseTex と同じ）
            m.baseColorMap().sample(v[UV], v[UV + 1], m.mapRepeat(), lod, working, s.texel);
            for (int c = 0; c < 3; c++) base[c] *= s.texel[c];
            alpha *= s.texel[3];
        }
        if (alpha < (m.cutoffByte() - 0.5f) / 255f) return false;
        if (!m.blended()) alpha = 1f;

        float vx = eyeX - v[0], vy = eyeY - v[1], vz = eyeZ - v[2];
        float distance = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        float[] around = m.lightMap() == null ? null : s.texel; // 頂点の光で引いた、周りの光の色
        if (around != null) m.lightMap().sampleLight(v[LIGHT], v[LIGHT + 1], working, around);
        if (m.unlit()) {
            for (int c = 0; c < 3; c++) lit[c] = around == null ? base[c] : base[c] * around[c];
        } else {
            if (distance > 1e-20f) { vx /= distance; vy /= distance; vz /= distance; }
            light(v, base, around, lit, back, m, vx, vy, vz);
        }
        float fogged = m.fog() ? look.fogAt(fogDistance(v, distance)) : 0;
        BlendOp blend = m.blend();
        for (int c = 0; c < 3; c++) {
            // GL 版は強さ/4 を 8 bit にして ×4 で戻す = 強さそのもの
            float glow = working.channel(m.emissiveRgb(), 16 - 8 * c) * m.emissiveStrength();
            float rgb = lit[c] + (m.emissiveVertexColors() ? glow * v[TINT + c] : glow);
            float far = blend == BlendOp.ADDITIVE ? 0f : blend == BlendOp.MULTIPLY ? 1f : fog[c]; // 足す物は 0、掛ける物は 1 へ寄せる
            s.out[c] = (rgb + (far - rgb) * fogged) * alpha;
        }
        // 足す物は後ろを隠さない。背景が透ける窓では、光の強さの分だけ不透明にする
        s.out[3] = blend != BlendOp.ADDITIVE ? alpha : Math.min(Math.max(s.out[0], Math.max(s.out[1], s.out[2])), 1f) * (1f - backing);
        return true;
    }

    /** 霧の濃さを決める距離（{@link Fog3D}。{@code away} は視点からの直線の距離）。 */
    private float fogDistance(float[] v, float away) {
        if (look.fog() != Fog3D.CYLINDER || eyeOffset != 0f) return away - eyeOffset;
        float dx = eyeX - v[0], dz = eyeZ - v[2];
        return Math.max((float) Math.sqrt(dx * dx + dz * dz), Math.abs(eyeY - v[1]));
    }

    /** Cook-Torrance（GGX・Smith 相関・Schlick）の直接光と簡易の環境光（{@code around} が null でなければその色）を {@code lit} へ書く。 */
    private void light(float[] v, float[] base, float[] around, float[] lit, boolean back, MaterialDesc m, float vx, float vy, float vz) {
        float px = v[0], py = v[1], pz = v[2], nx = v[NORMAL], ny = v[NORMAL + 1], nz = v[NORMAL + 2];
        float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl > 1e-20f) { nx /= nl; ny /= nl; nz /= nl; }
        if (back) { nx = -nx; ny = -ny; nz = -nz; }
        float ndv = Math.max(nx * vx + ny * vy + nz * vz, 1e-4f);
        float metallic = m.metallic();
        float roughness = Math.min(1f, Math.max(m.roughness(), 0.05f));
        float a2 = roughness * roughness * roughness * roughness;
        float sky = v[LIGHT], near = v[LIGHT + 1];
        lit[0] = lit[1] = lit[2] = 0f;
        addLight(lit, nx, ny, nz, vx, vy, vz, lx, ly, lz, lr * sky, lg * sky, lb * sky, base, metallic, a2, ndv);
        // 追加ライト（ポイント / スポット）: 逆二乗減衰に範囲の窓、スポットは縁を smoothstep
        for (int e = 0; e < extraCount; e++) {
            int eo = e * LightDesc.VEC4_PER_EXTRA * 4;
            float tx = extra[eo] - px, ty = extra[eo + 1] - py, tz = extra[eo + 2] - pz;
            float d2 = tx * tx + ty * ty + tz * tz;
            float dl = Math.max((float) Math.sqrt(d2), 1e-4f);
            float ex = tx / dl, ey = ty / dl, ez = tz / dl;
            float range = extra[eo + 3];
            float q = d2 / (range * range);
            float win = Math.min(1f, Math.max(1f - q * q, 0f));
            float att = win * win / Math.max(d2, 0.01f);
            float outer = extra[eo + 11];
            if (outer > -1.5f) {
                float cosD = -(ex * extra[eo + 8] + ey * extra[eo + 9] + ez * extra[eo + 10]);
                float st = Math.min(1f, Math.max((cosD - outer) / (extra[eo + 7] - outer), 0f));
                att *= st * st * (3f - 2f * st);
            }
            addLight(lit, nx, ny, nz, vx, vy, vz, ex, ey, ez,
                    extra[eo + 4] * att, extra[eo + 5] * att, extra[eo + 6] * att, base, metallic, a2, ndv);
        }
        float fe = (float) Math.pow(1f - ndv, 5.0), envK = Math.max(1f - roughness, 0f);
        for (int k = 0; k < 3; k++) {
            float fz = 0.04f + (base[k] - 0.04f) * metallic;
            float fEnv = fz + (Math.max(envK, fz) - fz) * fe;
            lit[k] += (around != null ? around[k] : ambient[k] * sky + block[k] * near) * (base[k] * (1f - metallic) + fEnv * (1f - roughness * 0.5f));
        }
    }

    /** 1 灯ぶんを {@code lit} へ足す。{@code (rr,rg,rb)} は面に届く光（減衰済み）。GL 版の {@code efDirect} と同じ式。 */
    private static void addLight(float[] lit, float nx, float ny, float nz, float vx, float vy, float vz,
                                 float lx, float ly, float lz, float rr, float rg, float rb,
                                 float[] base, float metallic, float a2, float ndv) {
        float ndl = Math.max(nx * lx + ny * ly + nz * lz, 0f);
        float hx = lx + vx, hy = ly + vy, hz = lz + vz;
        float hl = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hl > 1e-20f) { hx /= hl; hy /= hl; hz /= hl; }
        float ndh = Math.max(nx * hx + ny * hy + nz * hz, 0f);
        float vdh = Math.max(vx * hx + vy * hy + vz * hz, 0f);
        float dd = ndh * ndh * (a2 - 1f) + 1f;
        float d = a2 / ((float) Math.PI * dd * dd);
        float vis = 0.5f / (ndl * (float) Math.sqrt(ndv * ndv * (1f - a2) + a2)
                + ndv * (float) Math.sqrt(ndl * ndl * (1f - a2) + a2));
        float fw = (float) Math.pow(1f - vdh, 5.0);
        float spec = d * vis * (float) Math.PI;
        for (int k = 0; k < 3; k++) {
            float fz = 0.04f + (base[k] - 0.04f) * metallic;
            float f = fz + (1f - fz) * fw;
            float kd = (1f - f) * (1f - metallic);
            lit[k] += (kd * base[k] + spec * f) * (k == 0 ? rr : k == 1 ? rg : rb) * ndl;
        }
    }
}
