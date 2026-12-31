package io.github.bulixengine.core.l1_base.scene3d.geometry;

/** 箱・板・球の頂点。どの面も外から見て反時計回り。 */
public final class MeshShapes {
    private MeshShapes() { }

    /** 面ごとの法線・右向き・上向き（箱の 6 面。右 × 上 = 法線）。 */
    private static final int[][] FACES = {
            {0, 0, 1, 1, 0, 0, 0, 1, 0}, {0, 0, -1, -1, 0, 0, 0, 1, 0}, {1, 0, 0, 0, 0, -1, 0, 1, 0},
            {-1, 0, 0, 0, 0, 1, 0, 1, 0}, {0, 1, 0, 1, 0, 0, 0, 0, -1}, {0, -1, 0, 1, 0, 0, 0, 0, 1}};

    static MeshSource box(float width, float height, float depth) {
        float[] half = {width * 0.5f, height * 0.5f, depth * 0.5f};
        return quads(FACES, half);
    }

    /** 上を向いた板。 */
    static MeshSource plane(float width, float depth) {
        return quads(new int[][] {FACES[4]}, new float[] {width * 0.5f, 0f, depth * 0.5f});
    }

    /** +Z を向いた、中心が原点の板。画像の上（{@code v = 0}）が +Y。 */
    public static MeshSource panel(float width, float height) {
        float x = width * 0.5f, y = height * 0.5f;
        return MeshSource.of(new float[] {-x, -y, 0f, x, -y, 0f, x, y, 0f, -x, y, 0f}, new float[] {0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f},
                new float[] {0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f}, new int[] {0, 1, 2, 0, 2, 3});
    }

    private static MeshSource quads(int[][] faces, float[] half) {
        int n = faces.length;
        float[] p = new float[n * 12], normal = new float[n * 12], uv = new float[n * 8];
        int[] index = new int[n * 6];
        for (int f = 0; f < n; f++) {
            int[] face = faces[f];
            for (int c = 0; c < 4; c++) {
                int right = c == 1 || c == 2 ? 1 : -1, up = c >= 2 ? 1 : -1, o = (f * 4 + c) * 3;
                for (int k = 0; k < 3; k++) {
                    p[o + k] = (face[k] + right * face[3 + k] + up * face[6 + k]) * half[k];
                    normal[o + k] = face[k];
                }
                uv[(f * 4 + c) * 2] = right > 0 ? 1f : 0f;
                uv[(f * 4 + c) * 2 + 1] = up > 0 ? 1f : 0f;
            }
            int[] corners = {0, 1, 2, 0, 2, 3};
            for (int k = 0; k < 6; k++) index[f * 6 + k] = f * 4 + corners[k];
        }
        return MeshSource.of(p, normal, uv, index);
    }

    static MeshSource sphere(float radius, int rings, int sectors) {
        int r = Math.max(4, rings), s = Math.max(6, sectors), count = (r + 1) * (s + 1);
        float[] p = new float[count * 3], normal = new float[count * 3], uv = new float[count * 2];
        for (int i = 0, v = 0; i <= r; i++) {
            float down = (float) i / r;
            double phi = down * Math.PI;
            float sinPhi = (float) Math.sin(phi), cosPhi = (float) Math.cos(phi);
            for (int j = 0; j <= s; j++, v++) {
                float around = (float) j / s;
                double theta = around * Math.PI * 2.0;
                normal[v * 3] = sinPhi * (float) Math.cos(theta);
                normal[v * 3 + 1] = cosPhi;
                normal[v * 3 + 2] = sinPhi * (float) Math.sin(theta);
                for (int k = 0; k < 3; k++) p[v * 3 + k] = normal[v * 3 + k] * radius;
                uv[v * 2] = around;
                uv[v * 2 + 1] = down;
            }
        }
        int[] index = new int[r * s * 6];
        int at = 0;
        for (int i = 0; i < r; i++) {
            for (int j = 0; j < s; j++) {
                int a = i * (s + 1) + j, b = a + s + 1; // a → a+1 は経度の向き、a → b は緯度の向き
                index[at++] = a;
                index[at++] = a + 1;
                index[at++] = b;
                index[at++] = a + 1;
                index[at++] = b + 1;
                index[at++] = b;
            }
        }
        return MeshSource.of(p, normal, uv, index);
    }
}
