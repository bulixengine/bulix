package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * 3D カメラ仕様とゼロアロケーション View/Projection/VP 行列およびフラスタム 6 平面計算。
 *
 * <p>列優先（column-major）16 float 配列を保持し、Gribb/Hartmann 法でフラスタム平面を抽出する。</p>
 */
public final class CameraSpec {
    private float eyeX = 0.0f, eyeY = 0.0f, eyeZ = 3.2f;
    private float targetX = 0.0f, targetY = 0.0f, targetZ = 0.0f;
    private float upX = 0.0f, upY = 1.0f, upZ = 0.0f;
    private float fovYRadians = (float) Math.toRadians(45.0);
    private float aspect = 1.0f;
    private float nearZ = 0.1f;
    private float farZ = 1000.0f;

    private final float[] view = new float[16];
    private final float[] proj = new float[16];
    private final float[] viewProj = new float[16];
    private final float[] frustumPlanes = new float[24];
    private boolean orthographic;
    /** 正投影で縦に入るワールドの長さ。 */
    private float height = 2.0f;
    /** 正投影の視点の代わりにする点を、視線の後ろへ離す距離（どの画素からもほぼ同じ向きに見える）。 */
    private static final float ORTHOGRAPHIC_VIEW_DISTANCE = 1e5f;
    /** 変更の知らせ先（{@code Scene3DWorld}）。 */
    private final Runnable changed;

    public CameraSpec() {
        this(() -> { });
    }

    public CameraSpec(Runnable changed) {
        this.changed = changed;
        solve();
    }

    public void lookAt(float ex, float ey, float ez, float tx, float ty, float tz, float ux, float uy, float uz) {
        this.eyeX = ex; this.eyeY = ey; this.eyeZ = ez;
        this.targetX = tx; this.targetY = ty; this.targetZ = tz;
        this.upX = ux; this.upY = uy; this.upZ = uz;
        edited();
    }

    public void setPerspective(float fovYRadians, float aspect, float nearZ, float farZ) {
        this.fovYRadians = Math.max(0.05f, Math.min((float) (Math.PI - 0.05), fovYRadians));
        this.orthographic = false;
        this.aspect = Math.max(1e-4f, aspect);
        this.nearZ = Math.max(1e-4f, nearZ);
        this.farZ = Math.max(this.nearZ + 0.01f, farZ);
        edited();
    }

    /** 正投影にする。縦に {@code height}（ワールドの長さ）が入り、横は縦横比で決まる。近い面は視点の後ろ（負）でもよい。 */
    public void setOrthographic(float height, float aspect, float nearZ, float farZ) {
        this.orthographic = true;
        this.height = Math.max(1e-6f, height);
        this.aspect = Math.max(1e-4f, aspect);
        this.nearZ = nearZ;
        this.farZ = Math.max(nearZ + 0.01f, farZ);
        edited();
    }

    private void edited() {
        solve();
        changed.run();
    }

    /**
     * {@code o} の視点・注視点・上方向・画角・縦横比・近遠の面を写す（BX-248B。描画の側が、論理の側の写し {@code Scene3DSnapshot} のカメラを
     * 自分の作業用のカメラへ写し、自分の描く範囲の縦横比を入れて使う）。
     */
    public void copyFrom(CameraSpec o) {
        eyeX = o.eyeX; eyeY = o.eyeY; eyeZ = o.eyeZ;
        targetX = o.targetX; targetY = o.targetY; targetZ = o.targetZ;
        upX = o.upX; upY = o.upY; upZ = o.upZ;
        fovYRadians = o.fovYRadians;
        aspect = o.aspect;
        nearZ = o.nearZ;
        farZ = o.farZ;
        orthographic = o.orthographic;
        height = o.height;
        solve();
    }

    public void setAspect(float aspect) {
        float clamped = Math.max(1e-4f, aspect);
        if (Math.abs(clamped - this.aspect) > 1e-6f) {
            this.aspect = clamped;
            edited();
        }
    }

    public float eyeX() { return eyeX; }
    public float eyeY() { return eyeY; }
    public float eyeZ() { return eyeZ; }
    public float targetX() { return targetX; }
    public float targetY() { return targetY; }
    public float targetZ() { return targetZ; }
    public float fovYRadians() { return fovYRadians; }
    public float aspect() { return aspect; }
    public float nearZ() { return nearZ; }
    public float farZ() { return farZ; }

    public boolean orthographic() { return orthographic; }
    /** 陰影の視線の始点（透視投影は視点。正投影は視線がどこでも平行なので、視点を後ろへ遠く離した点）。 */
    public float viewX() { return orthographic ? eyeX + view[2] * ORTHOGRAPHIC_VIEW_DISTANCE : eyeX; }
    public float viewY() { return orthographic ? eyeY + view[6] * ORTHOGRAPHIC_VIEW_DISTANCE : eyeY; }
    public float viewZ() { return orthographic ? eyeZ + view[10] * ORTHOGRAPHIC_VIEW_DISTANCE : eyeZ; }

    /** {@link #viewX} ほかの点を視点から離した長さ（霧の距離から引く。透視投影は 0）。 */
    public float viewOffset() { return orthographic ? ORTHOGRAPHIC_VIEW_DISTANCE : 0f; }

    /** 点 {@code (x, y, z)} の奥行きの順の値（大きいほど奥。半透明を奥から描く並べ方に使う）。負にならない。 */
    public float sortDepth(float x, float y, float z) {
        if (orthographic) return Math.max(0f, -(view[2] * x + view[6] * y + view[10] * z + view[14]) - nearZ);
        float dx = x - eyeX, dy = y - eyeY, dz = z - eyeZ;
        return dx * dx + dy * dy + dz * dz;
    }

    private void solve() {
        computeView();
        if (orthographic) computeOrthographic();
        else computePerspective();
        multiply4x4(proj, view, viewProj);
        extractFrustumPlanes();
    }

    /** 描くための行列（ワールド → クリップ座標）。点を往復させるには {@link #project}・{@link #unproject}・{@link #ray} を使う。 */
    public float[] viewProjMatrix() { return viewProj; }
    public float[] frustumPlanes() { return frustumPlanes; }

    // ---------------------------------------------------------------- 描く範囲の点とワールドの点
    // カメラの軸・画角・近遠の面の値から解く。行列 viewProj の逆では戻せない: 視点が原点から遠い、または近い面が遠い面に比べてずっと近いと、
    // float では奥行きの行が w の行と同じ値になる（描く絵は正しいが、奥行きの値と逆が失われる）

    /**
     * ワールドの点 {@code p} を、描く範囲の正規化した座標に書き換える: {@code (x, y)} は左下が (-1, -1)・右上が (1, 1)、{@code z} は近い面が
     * -1・遠い面が 1（1 を超えれば、遠い面より先か視点の後ろ）。
     */
    public void project(double[] p) {
        double x = p[0] - eyeX, y = p[1] - eyeY, z = p[2] - eyeZ, range = (double) farZ - nearZ, sum = (double) farZ + nearZ;
        double depth = -(view[2] * x + view[6] * y + view[10] * z), w = orthographic ? 1 : depth;
        p[0] = (view[0] * x + view[4] * y + view[8] * z) * proj[0] / w;
        p[1] = (view[1] * x + view[5] * y + view[9] * z) * proj[5] / w;
        p[2] = orthographic ? (2 * depth - sum) / range : (sum - 2.0 * farZ * nearZ / depth) / range;
    }

    /** {@link #project} の逆。 */
    public void unproject(double[] p) {
        double range = (double) farZ - nearZ, sum = (double) farZ + nearZ;
        at(p[0], p[1], orthographic ? (p[2] * range + sum) / 2 : 2.0 * farZ * nearZ / (sum - p[2] * range), p);
    }

    /**
     * 描く範囲の点（{@link #project} の座標）を通るレイ: 近い面の上の始点 xyz と、単位の向き xyz を {@code ray} へ。
     * @return 始点から遠い面までの長さ（描く範囲はそこまで）。近い面と遠い面の間がつぶれていれば 0
     */
    public float ray(double x, double y, float[] ray) {
        double[] a = new double[3], b = new double[3];
        at(x, y, nearZ, a);
        at(x, y, farZ, b);
        double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!(len > 0 && len < Float.POSITIVE_INFINITY)) return 0f;
        for (int i = 0; i < 3; i++) ray[i] = (float) a[i];
        ray[3] = (float) (dx / len);
        ray[4] = (float) (dy / len);
        ray[5] = (float) (dz / len);
        return (float) len;
    }

    /** 描く範囲の点 {@code (x, y)} に映る、視点から視線の向きに {@code depth} だけ離れた点を {@code out} へ。 */
    private void at(double x, double y, double depth, double[] out) {
        double w = orthographic ? 1 : depth, right = x * w / proj[0], up = y * w / proj[5];
        out[0] = eyeX + view[0] * right + view[1] * up - view[2] * depth;
        out[1] = eyeY + view[4] * right + view[5] * up - view[6] * depth;
        out[2] = eyeZ + view[8] * right + view[9] * up - view[10] * depth;
    }

    /**
     * ワールド空間 AABB がフラスタムと交差するか（Gribb/Hartmann + p-vertex 判定）。
     */
    public boolean intersectsAabb(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        for (int p = 0; p < 6; p++) {
            int off = p * 4;
            float a = frustumPlanes[off];
            float b = frustumPlanes[off + 1];
            float c = frustumPlanes[off + 2];
            float d = frustumPlanes[off + 3];
            float px = a >= 0.0f ? maxX : minX;
            float py = b >= 0.0f ? maxY : minY;
            float pz = c >= 0.0f ? maxZ : minZ;
            if (a * px + b * py + c * pz + d < 0.0f) {
                return false;
            }
        }
        return true;
    }

    private void computeView() {
        float fx = targetX - eyeX;
        float fy = targetY - eyeY;
        float fz = targetZ - eyeZ;
        float fLen = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fLen < 1e-6f) {
            fx = 0; fy = 0; fz = -1;
        } else {
            fx /= fLen; fy /= fLen; fz /= fLen;
        }

        // side = normalize(f x up)
        float sx = fy * upZ - fz * upY;
        float sy = fz * upX - fx * upZ;
        float sz = fx * upY - fy * upX;
        float sLen = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (sLen < 1e-6f) { // up が forward と平行なら、forward に垂直な向きのうち x 軸（それも平行なら z 軸）にいちばん近いもの
            boolean x = Math.abs(fx) < 0.999f;
            float along = x ? fx : fz;
            sx = (x ? 1 : 0) - along * fx; sy = -along * fy; sz = (x ? 0 : 1) - along * fz;
            sLen = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        }
        sx /= sLen; sy /= sLen; sz /= sLen;

        // u = side x f
        float ux = sy * fz - sz * fy;
        float uy = sz * fx - sx * fz;
        float uz = sx * fy - sy * fx;

        view[0] = sx;  view[4] = sy;  view[8] = sz;   view[12] = -(sx * eyeX + sy * eyeY + sz * eyeZ);
        view[1] = ux;  view[5] = uy;  view[9] = uz;   view[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ);
        view[2] = -fx; view[6] = -fy; view[10] = -fz; view[14] = (fx * eyeX + fy * eyeY + fz * eyeZ);
        view[3] = 0f;  view[7] = 0f;  view[11] = 0f;  view[15] = 1.0f;
    }

    private void computePerspective() {
        float f = 1.0f / (float) Math.tan(fovYRadians * 0.5);
        float invNf = 1.0f / (nearZ - farZ);
        for (int i = 0; i < 16; i++) proj[i] = 0.0f;
        proj[0] = f / aspect;
        proj[5] = f;
        proj[10] = (farZ + nearZ) * invNf;
        proj[11] = -1.0f;
        proj[14] = (2.0f * farZ * nearZ) * invNf;
    }

    private void computeOrthographic() {
        float invNf = 1.0f / (nearZ - farZ);
        for (int i = 0; i < 16; i++) proj[i] = 0.0f;
        proj[0] = 2.0f / (height * aspect);
        proj[5] = 2.0f / height;
        proj[10] = 2.0f * invNf;
        proj[14] = (farZ + nearZ) * invNf;
        proj[15] = 1.0f;
    }

    private static void multiply4x4(float[] a, float[] b, float[] out) {
        for (int col = 0; col < 4; col++) {
            int c4 = col * 4;
            float b0 = b[c4], b1 = b[c4 + 1], b2 = b[c4 + 2], b3 = b[c4 + 3];
            out[c4]     = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3;
            out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3;
            out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3;
            out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3;
        }
    }

    private void extractFrustumPlanes() {
        // Left: r3 + r0
        setNormalizedPlane(0, viewProj[3] + viewProj[0], viewProj[7] + viewProj[4], viewProj[11] + viewProj[8], viewProj[15] + viewProj[12]);
        // Right: r3 - r0
        setNormalizedPlane(1, viewProj[3] - viewProj[0], viewProj[7] - viewProj[4], viewProj[11] - viewProj[8], viewProj[15] - viewProj[12]);
        // Bottom: r3 + r1
        setNormalizedPlane(2, viewProj[3] + viewProj[1], viewProj[7] + viewProj[5], viewProj[11] + viewProj[9], viewProj[15] + viewProj[13]);
        // Top: r3 - r1
        setNormalizedPlane(3, viewProj[3] - viewProj[1], viewProj[7] - viewProj[5], viewProj[11] - viewProj[9], viewProj[15] - viewProj[13]);
        // Near: r3 + r2
        setNormalizedPlane(4, viewProj[3] + viewProj[2], viewProj[7] + viewProj[6], viewProj[11] + viewProj[10], viewProj[15] + viewProj[14]);
        // Far: r3 - r2
        setNormalizedPlane(5, viewProj[3] - viewProj[2], viewProj[7] - viewProj[6], viewProj[11] - viewProj[10], viewProj[15] - viewProj[14]);
    }

    private void setNormalizedPlane(int planeIdx, float a, float b, float c, float d) {
        float len = (float) Math.sqrt(a * a + b * b + c * c);
        int off = planeIdx * 4;
        if (len > 1e-8f) {
            float inv = 1.0f / len;
            frustumPlanes[off] = a * inv;
            frustumPlanes[off + 1] = b * inv;
            frustumPlanes[off + 2] = c * inv;
            frustumPlanes[off + 3] = d * inv;
        } else {
            frustumPlanes[off] = 0f;
            frustumPlanes[off + 1] = 0f;
            frustumPlanes[off + 2] = 0f;
            frustumPlanes[off + 3] = 1f;
        }
    }
}
