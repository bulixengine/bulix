package io.github.bulixengine.core.scene3d;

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
    /** 変更の知らせ先（{@link Scene3DWorld}）。 */
    private final Runnable changed;

    public CameraSpec() {
        this(() -> { });
    }

    CameraSpec(Runnable changed) {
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
     * {@code o} の視点・注視点・上方向・画角・縦横比・近遠の面を写す（M4-5b。描画の側が、論理の側の写し {@link Scene3DSnapshot} のカメラを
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

    public float[] viewProjMatrix() { return viewProj; }
    public float[] frustumPlanes() { return frustumPlanes; }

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
        if (sLen < 1e-6f) {
            // up が forward と平行な場合のフォールバック
            sx = 1; sy = 0; sz = 0;
        } else {
            sx /= sLen; sy /= sLen; sz /= sLen;
        }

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
