package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * 描画器が読むライトの組: 主ライト（指向性 1 灯）・環境光・追加ライト（ポイント / スポット。{@link #MAX_EXTRA} 灯まで）。色はどれも計算の値
 * （{@link WorkingColor} で直してから入れる）。作りたての既定のライトは線形の光の量で、{@link #work} が計算の値にする。
 */
public final class LightDesc {
    private float dirX = -0.4f;
    private float dirY = -0.8f;
    private float dirZ = -0.45f;
    private float lightR = 1.0f;
    private float lightG = 0.956f;
    private float lightB = 0.888f;
    private float intensity = 1.0f;
    private boolean castShadow;
    private float shadowDistance;
    private float ambientR = 0.064f;
    private float ambientG = 0.073f;
    private float ambientB = 0.101f;

    /** 追加ライト（ポイント / スポット）の最大数。シェーダーの配列長（{@code uExtra} = 3 × この数の vec4）と一致させる。 */
    public static final int MAX_EXTRA = 8;
    /** 1 灯あたりの vec4 の数: (位置, 範囲) / (色×強さ, 内側 cos) / (向き, 外側 cos。ポイントは -2)。 */
    public static final int VEC4_PER_EXTRA = 3;
    /** ポイントライトを表す、外側 cos 欄の印（cos は -1 以上なのでスポットと混ざらない）。 */
    public static final float POINT_MARK = -2f;

    private final float[] extra = new float[MAX_EXTRA * VEC4_PER_EXTRA * 4];
    private int extraCount;

    /** 世界に直射のライトがあり、点けたり消したりできるか（{@code Scene3DWorld} が、写すときに書く）。 */
    boolean switchable;

    public boolean switchable() { return switchable; }

    public void switchable(boolean v) { switchable = v; }

    /** 既定のライトのまま（どこもライトを書いていない）。 */
    private boolean defaults = true;
    /** 変更の知らせ先（{@code Scene3DWorld}）。 */
    private final Runnable changed;

    public LightDesc() {
        this(() -> { });
    }

    public LightDesc(Runnable changed) {
        this.changed = changed;
        normalizeDirection();
    }

    public void setDirection(float x, float y, float z) {
        this.dirX = x;
        this.dirY = y;
        this.dirZ = z;
        normalizeDirection();
        edited();
    }

    private void normalizeDirection() {
        float len = (float) Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        if (len > 1e-6f) {
            dirX /= len;
            dirY /= len;
            dirZ /= len;
        } else {
            dirX = 0.0f;
            dirY = -1.0f;
            dirZ = 0.0f;
        }
    }

    public void setColor(float r, float g, float b, float intensity) {
        this.lightR = r;
        this.lightG = g;
        this.lightB = b;
        this.intensity = intensity;
        edited();
    }

    /** 主ライトが影を落とすかと、影を描く視点からの距離。 */
    public void setShadow(boolean casts, float distance) {
        this.castShadow = casts;
        this.shadowDistance = distance;
        edited();
    }

    public void setAmbient(float r, float g, float b) {
        this.ambientR = r;
        this.ambientG = g;
        this.ambientB = b;
        edited();
    }

    private void edited() {
        defaults = false;
        changed.run();
    }

    /** 作りたての既定のライトのままか（ライトを 1 つも書いていない場面。API のライトがあれば、この既定は使わない）。 */
    public boolean isDefault() { return defaults; }

    /** 既定のライトの色（線形の光の量）を、計算の値にする。 */
    public void work(WorkingColor in) {
        lightR = in.ofLinear(lightR);
        lightG = in.ofLinear(lightG);
        lightB = in.ofLinear(lightB);
        ambientR = in.ofLinear(ambientR);
        ambientG = in.ofLinear(ambientG);
        ambientB = in.ofLinear(ambientB);
    }

    /**
     * ポイントライトを足す。強さは {@code color × intensity}、{@code range} は光が 0 になる距離（逆二乗減衰に窓をかける）。
     * 満杯（{@link #MAX_EXTRA}）なら {@code false}。
     */
    public boolean addPoint(float x, float y, float z, float r, float g, float b, float intensity, float range) {
        return addExtra(x, y, z, r, g, b, intensity, range, 0f, 0f, 0f, 0f, 0f, true);
    }

    /**
     * スポットライトを足す。{@code (dx,dy,dz)} は光が進む向き、{@code innerDeg} 以内は全強度、{@code outerDeg} で 0 になる（半角・度）。
     */
    public boolean addSpot(float x, float y, float z, float dx, float dy, float dz, float r, float g, float b,
                           float intensity, float range, float innerDeg, float outerDeg) {
        float outer = (float) Math.cos(Math.toRadians(Math.min(Math.max(outerDeg, 0.1f), 89.9f)));
        float inner = (float) Math.cos(Math.toRadians(Math.min(Math.max(innerDeg, 0f), 89.9f)));
        inner = Math.max(inner, outer + 1e-3f); // 縁の補間が 0 割りにならない
        return addExtra(x, y, z, r, g, b, intensity, range, dx, dy, dz, inner, outer, false);
    }

    private boolean addExtra(float x, float y, float z, float r, float g, float b, float intensity, float range,
                             float dx, float dy, float dz, float cosInner, float cosOuter, boolean point) {
        if (extraCount >= MAX_EXTRA) return false;
        int o = extraCount * VEC4_PER_EXTRA * 4;
        extra[o] = x; extra[o + 1] = y; extra[o + 2] = z; extra[o + 3] = Math.max(range, 1e-3f);
        extra[o + 4] = r * intensity; extra[o + 5] = g * intensity; extra[o + 6] = b * intensity; extra[o + 7] = cosInner;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!point) {
            if (len > 1e-6f) { dx /= len; dy /= len; dz /= len; } else { dx = 0f; dy = -1f; dz = 0f; }
        }
        extra[o + 8] = dx; extra[o + 9] = dy; extra[o + 10] = dz; extra[o + 11] = point ? POINT_MARK : cosOuter;
        extraCount++;
        edited();
        return true;
    }

    public int extraCount() { return extraCount; }

    /** 主ライトが光を出しているか。 */
    public boolean sunny() { return intensity > 0f && (lightR != 0f || lightG != 0f || lightB != 0f); }

    /** 直射の光（面の向きで当たり方の変わる、主ライト・ポイント・スポット）が 1 つでもあるか。 */
    public boolean direct() {
        if (sunny()) return true;
        for (int o = 0, end = extraCount * VEC4_PER_EXTRA * 4; o < end; o += VEC4_PER_EXTRA * 4) {
            if (extra[o + 4] != 0f || extra[o + 5] != 0f || extra[o + 6] != 0f) return true;
        }
        return false;
    }

    /** 同じ値の別の実体（論理の側の写し {@code Scene3DSnapshot} が持つ。変更は誰にも知らせない）。 */
    public LightDesc copy() {
        LightDesc c = new LightDesc();
        c.copyFrom(this);
        c.defaults = defaults;
        return c;
    }

    private void copyFrom(LightDesc o) {
        dirX = o.dirX; dirY = o.dirY; dirZ = o.dirZ;
        lightR = o.lightR; lightG = o.lightG; lightB = o.lightB; intensity = o.intensity;
        castShadow = o.castShadow; shadowDistance = o.shadowDistance;
        ambientR = o.ambientR; ambientG = o.ambientG; ambientB = o.ambientB;
        System.arraycopy(o.extra, 0, extra, 0, extra.length);
        extraCount = o.extraCount;
    }

    /** 追加ライトの生データ（{@code extraCount() × VEC4_PER_EXTRA × 4} 個の float が有効。読み取り専用で使う）。 */
    public float[] extraData() { return extra; }

    public float dirX() { return dirX; }
    public float dirY() { return dirY; }
    public float dirZ() { return dirZ; }
    public float lightR() { return lightR; }
    public float lightG() { return lightG; }
    public float lightB() { return lightB; }
    public float intensity() { return intensity; }
    public boolean castShadow() { return castShadow; }
    public float shadowDistance() { return shadowDistance; }
    public float ambientR() { return ambientR; }
    public float ambientG() { return ambientG; }
    public float ambientB() { return ambientB; }
}
