package io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Bloom3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.DrawState;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.InstancedBatcher;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshBuffers;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PackedNormal;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelPixels;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.geometry.SkinRange;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.Rows;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.CompareOp;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@code <viewport-3d>} を GPU なしで描くソフトウェアラスタライザ（X3-2）。{@link Scene3DWorld} だけを入力にし、
 * GL / Vulkan 版（{@code Scene3DRenderer}）と同じ前面判定・深度比較・ブレンドで {@link Pixmap}（乗算済みα ARGB）を作る。
 *
 * <p>流れ: ①頂点をワールド → クリップ空間へ変換し、近クリップ面で三角形を切る ②画面へ投影した三角形を 64×64 の
 * タイルへ振り分ける ③タイルごとに（互いに独立なので並列に）深度バッファ付きで重心座標ラスタライズする。
 * 描く順は GPU 版と同じ（{@link InstancedBatcher#orderKey}）。タイルは自分の画素だけを書くので、結果はスレッド数に依らず決定的。
 * 周辺の状態は持たない（呼び出しごとに作って捨てる）。
 */
public final class SoftwareScene3DRasterizer {
    private SoftwareScene3DRasterizer() {}

    /** タイルの 1 辺。 */
    static final int TILE = 64;
    /** 近クリップ面（{@code z + w >= 0}）の余裕。 */
    private static final float W_EPS = 1e-5f;
    /** 切り抜きと投影の間の頂点 1 つの要素の数（クリップ座標 4 + 補間する値）。 */
    private static final int V = 4 + Scene3DShader.VALUES;
    /** 奥行きの面の、見分けられる最小の差（GPU の 24 bit に合わせる。{@link DrawState#offsetUnits}）。 */
    private static final float DEPTH_STEP = 1f / (1 << 24);
    /** 並列にするタイル数の下限（これ未満は呼び出しスレッドで回す）。 */
    private static final int PARALLEL_TILES = 6;

    /**
     * 1 枚描く。{@code width}・{@code height} は画素。計算の値の HDR（float・事前乗算）へ描き、{@link Bloom3D#finish} が背景・ブルーム・トーンマップを
     * 掛けて 8 bit の sRGB にする（GPU 版と同じ 1 つの経路）。ワールドの写しだけを読み、
     * カメラは描く範囲の縦横比を入れた作業用のものを使う（BX-248B。以前はライブのワールドで変形を解き、カメラに縦横比を書き込んでいた）。
     */
    public static Pixmap render(ViewportSnapshot view, int width, int height) {
        return render(view, PanelPixels.NONE, width, height);
    }

    /** 同上。文書の部分木を貼った板の絵は {@code panels} から引く。 */
    public static Pixmap render(ViewportSnapshot view, PanelPixels panels, int width, int height) {
        Scene3DSnapshot world = view.world();
        Pixmap out = new Pixmap(width, height);
        Scene scene = new Scene(world, panels, view.cameraInto(new CameraSpec(), width, height), width, height);
        if (!world.retain()) throw new IllegalStateException("期限の切れた 3D の写し"); // 三角形を写し取る間、論理の側に区間を使い回させない
        try {
            scene.collect(world.geometry());
        } finally {
            world.release();
        }
        float[] hdr = new float[width * height * 4];
        scene.raster(hdr);
        Bloom3D.finish(hdr, width, height, world.look(), view.look(), out.pixels());
        out.markChanged();
        return out;
    }

    /** 三角形の入れ物（構造体の配列）。描く順に並べる。 */
    private static final class Tris {
        int count;
        float[] sx = new float[0], sy = new float[0];     // 3 頂点 × 画面座標（画素）
        float[] sz = new float[0], iw = new float[0];     // 3 頂点 × NDC の z・1/w
        float[] values = new float[0];                    // 3 頂点 × 補間する値（Scene3DShader.VALUES 要素）
        int[] mat = new int[0];                           // 材質の番号
        boolean[] back = new boolean[0];                  // 背面か（両面材質のとき法線を反転する）

        void ensure(int n) {
            if (sx.length >= n * 3) return;
            int cap = Math.max(n, Math.max(16, count * 2));
            sx = Arrays.copyOf(sx, cap * 3);
            sy = Arrays.copyOf(sy, cap * 3);
            sz = Arrays.copyOf(sz, cap * 3);
            iw = Arrays.copyOf(iw, cap * 3);
            values = Arrays.copyOf(values, cap * 3 * Scene3DShader.VALUES);
            mat = Arrays.copyOf(mat, cap);
            back = Arrays.copyOf(back, cap);
        }
    }

    private static final class Scene {
        final Scene3DSnapshot world;
        final PanelPixels panels;
        final CameraSpec cam;
        final int w, h;
        final float[] vp;
        final List<MaterialDesc> materials = new ArrayList<>();
        final Tris tris = new Tris();

        Scene(Scene3DSnapshot world, PanelPixels panels, CameraSpec cam, int w, int h) {
            this.world = world;
            this.panels = panels;
            this.cam = cam;
            this.w = w;
            this.h = h;
            this.vp = cam.viewProjMatrix();
        }

        void collect(MeshBuffers meshes) {
            long[] keys = new long[world.count()];
            int[] nodes = new int[world.count()];
            int seen = 0;
            for (int i = world.next(0); i >= 0; i = world.next(i + 1)) {
                if (!cam.intersectsAabb(world.bound(i, 0), world.bound(i, 1), world.bound(i, 2),
                        world.bound(i, 3), world.bound(i, 4), world.bound(i, 5))) continue;
                keys[seen] = InstancedBatcher.orderKey(cam, world, i);
                nodes[seen++] = i;
            }
            InstancedBatcher.sort(keys, nodes, seen); // GPU の描画器と同じ順
            for (int k = 0; k < seen; k++) addNode(meshes, nodes[k]);
        }

        /** 写しのノード {@code node} の三角形を、クリップ・投影して足す。 */
        void addNode(MeshBuffers meshes, int node) {
            MeshHandle mesh = meshes.mesh(world.meshId(node));
            if (mesh == null || mesh.isEmpty()) return;
            MaterialDesc mat = world.material(node);
            if (world.panel(node) != null) {
                Pixmap art = panels.image(world.panel(node)).pixels();
                mat = mat.withMap(Texture3D.premultiplied(art.width(), art.height(), art.pixels()));
            }
            int matIdx = materials.size();
            materials.add(mat);

            float[] m = new float[16];
            for (int i = 0; i < 16; i++) m[i] = world.matrix(node, i);
            float[] nm = normalMatrix(m);
            // 反射（行列式が負）のときは前面の向きが反転する
            boolean mirrored = det3(m) < 0f;

            int argb = mat.drawnColorArgb();
            WorkingColor working = world.look().working();
            float[] base = {working.channel(argb, 16), working.channel(argb, 8), working.channel(argb, 0), (argb >>> 24) / 255f};
            ByteBuffer vb = mesh.vertices().data();
            float[] pose = world.pose(node), blend = new float[SkinRange.POSE_FLOATS], q = new float[6];
            float[] v = new float[3 * V]; // 三角形の頂点（クリップ座標 4 + 補間する値）
            for (int t = 0, tris = mesh.indexCount() / 3; t < tris; t++) {
                for (int k = 0; k < 3; k++) {
                    int at = mesh.index(t * 3 + k), p = mesh.vertexAt(at);
                    float x = vb.getFloat(p), y = vb.getFloat(p + 4), z = vb.getFloat(p + 8);
                    PackedNormal.read(vb, p + MeshHandle.NORMAL_AT, q, 3);
                    float nx = q[3], ny = q[4], nz = q[5];
                    if (pose != null) {
                        q[0] = x; q[1] = y; q[2] = z;
                        mesh.skin().move(at, pose, blend, q);
                        x = q[0]; y = q[1]; z = q[2]; nx = q[3]; ny = q[4]; nz = q[5];
                    }
                    int o = k * V;
                    float wx = m[0] * x + m[4] * y + m[8] * z + m[12];
                    float wy = m[1] * x + m[5] * y + m[9] * z + m[13];
                    float wz = m[2] * x + m[6] * y + m[10] * z + m[14];
                    v[o + 4] = wx;
                    v[o + 5] = wy;
                    v[o + 6] = wz;
                    v[o] = vp[0] * wx + vp[4] * wy + vp[8] * wz + vp[12];
                    v[o + 1] = vp[1] * wx + vp[5] * wy + vp[9] * wz + vp[13];
                    v[o + 2] = vp[2] * wx + vp[6] * wy + vp[10] * wz + vp[14];
                    v[o + 3] = vp[3] * wx + vp[7] * wy + vp[11] * wz + vp[15];
                    float tx = nm[0] * nx + nm[3] * ny + nm[6] * nz;
                    float ty = nm[1] * nx + nm[4] * ny + nm[7] * nz;
                    float tz = nm[2] * nx + nm[5] * ny + nm[8] * nz;
                    float len = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                    if (len > 1e-20f) { tx /= len; ty /= len; tz /= len; }
                    v[o + 7] = tx;
                    v[o + 8] = ty;
                    v[o + 9] = tz;
                    int a = o + 4;
                    v[a + Scene3DShader.UV] = vb.getFloat(p + MeshHandle.UV_AT);
                    v[a + Scene3DShader.UV + 1] = vb.getFloat(p + MeshHandle.UV_AT + 4);
                    for (int c = 0; c < 3; c++) {
                        v[a + Scene3DShader.TINT + c] = working.channel(vb.get(p + MeshHandle.COLOR_AT + c), 0);
                        v[a + Scene3DShader.COLOR + c] = base[c] * v[a + Scene3DShader.TINT + c];
                    }
                    v[a + Scene3DShader.COLOR + 3] = base[3] * ((vb.get(p + MeshHandle.COLOR_AT + 3) & 0xFF) / 255f);
                    v[a + Scene3DShader.LIGHT] = (vb.get(p + MeshHandle.LIGHT_AT) & 0xFF) / 255f;
                    v[a + Scene3DShader.LIGHT + 1] = (vb.get(p + MeshHandle.LIGHT_AT + 1) & 0xFF) / 255f;
                }
                emit(v, matIdx, mat.doubleSided(), mirrored);
            }
        }

        /** 近クリップ面で切って（最大 2 枚の）三角形にし、投影して足す。 */
        private void emit(float[] v, int matIdx, boolean doubleSided, boolean mirrored) {
            // 頂点ごとの「近面からの距離」z + w（>= 0 が内側）
            float d0 = v[2] + v[3], d1 = v[V + 2] + v[V + 3], d2 = v[2 * V + 2] + v[2 * V + 3];
            int inside = (d0 >= 0 ? 1 : 0) | (d1 >= 0 ? 2 : 0) | (d2 >= 0 ? 4 : 0);
            if (inside == 0) return;
            if (inside == 7) {
                project(v, 0, V, 2 * V, matIdx, doubleSided, mirrored);
                return;
            }
            // 切る: 内側の頂点列と、辺と近面の交点から多角形（3〜4 頂点）を作る
            float[] poly = new float[4 * V];
            int n = 0;
            for (int i = 0; i < 3; i++) {
                int j = (i + 1) % 3;
                float di = v[i * V + 2] + v[i * V + 3], dj = v[j * V + 2] + v[j * V + 3];
                if (di >= 0) {
                    System.arraycopy(v, i * V, poly, n * V, V);
                    n++;
                }
                if ((di >= 0) != (dj >= 0)) {
                    float t = di / (di - dj);
                    for (int c = 0; c < V; c++) poly[n * V + c] = v[i * V + c] + (v[j * V + c] - v[i * V + c]) * t;
                    n++;
                }
            }
            if (n < 3) return;
            float[] a = new float[3 * V];
            System.arraycopy(poly, 0, a, 0, V);
            for (int i = 1; i + 1 < n; i++) {
                System.arraycopy(poly, i * V, a, V, V);
                System.arraycopy(poly, (i + 1) * V, a, 2 * V, V);
                project(a, 0, V, 2 * V, matIdx, doubleSided, mirrored);
            }
        }

        private void project(float[] v, int o0, int o1, int o2, int matIdx, boolean doubleSided, boolean mirrored) {
            int[] os = {o0, o1, o2};
            float[] x = new float[3], y = new float[3], z = new float[3], iw = new float[3];
            for (int k = 0; k < 3; k++) {
                int o = os[k];
                float cw = Math.max(v[o + 3], W_EPS);
                float inv = 1f / cw;
                x[k] = v[o] * inv;
                y[k] = v[o + 1] * inv;
                z[k] = v[o + 2] * inv;
                iw[k] = inv;
            }
            // NDC（y が上）での符号付き面積。正 = 反時計回り = 前面（GL の既定）
            float area = (x[1] - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (y[1] - y[0]);
            if (area == 0f || Float.isNaN(area)) return;
            boolean front = (area > 0f) != mirrored;
            if (!front && !doubleSided) return;

            Tris dst = tris;
            int i = dst.count;
            dst.ensure(i + 1);
            for (int k = 0; k < 3; k++) {
                int o = os[k];
                dst.sx[i * 3 + k] = (x[k] * 0.5f + 0.5f) * w;
                dst.sy[i * 3 + k] = (1f - (y[k] * 0.5f + 0.5f)) * h;
                dst.sz[i * 3 + k] = z[k];
                dst.iw[i * 3 + k] = iw[k];
                System.arraycopy(v, o + 4, dst.values, (i * 3 + k) * Scene3DShader.VALUES, Scene3DShader.VALUES);
            }
            dst.mat[i] = matIdx;
            dst.back[i] = !front;
            dst.count = i + 1;
        }

        void raster(float[] hdr) {
            int tx = (w + TILE - 1) / TILE, ty = (h + TILE - 1) / TILE;
            int tiles = tx * ty;
            Bins bins = bin(tris, tx, ty);
            Scene3DShader shader = new Scene3DShader(world, cam);
            java.util.function.IntConsumer tile = t -> {
                int x0 = (t % tx) * TILE, y0 = (t / tx) * TILE;
                int x1 = Math.min(w, x0 + TILE), y1 = Math.min(h, y0 + TILE);
                float[] depth = new float[TILE * TILE];
                Arrays.fill(depth, 1f);
                Scene3DShader.Scratch scratch = new Scene3DShader.Scratch();
                drawBin(tris, bins, t, hdr, depth, x0, y0, x1, y1, shader, scratch);
            };
            // ワーカー数はホストの設定（LayoutTaskPool#setWorkerThreads）に従う
            if (tiles >= PARALLEL_TILES) Rows.forEachIndex(tiles, tile);
            else for (int t = 0; t < tiles; t++) tile.accept(t);
        }

        /**
         * タイルごとの三角形の番号を 1 本の列に詰めたもの（BX-365G。以前はタイルごとの可変長の整数のリスト）。タイル {@code t} の三角形は
         * {@code tris[start[t]] 〜 tris[start[t + 1] - 1]} で、番号の昇順（描く順）。
         */
        private record Bins(int[] start, int[] tris) { }

        /**
         * 三角形をタイルへ振り分ける。1 回目の走査でタイルごとの数を数えて始まりの位置を決め、2 回目で同じ範囲の判定のまま番号を順に詰める
         * （確保は始まりの列と番号の列の 2 本だけ）。
         */
        private Bins bin(Tris tris, int tx, int ty) {
            int tiles = tx * ty;
            int[] start = new int[tiles + 1];
            int[] range = new int[4];
            for (int i = 0; i < tris.count; i++) {
                if (!tileRange(tris, i, tx, ty, range)) continue;
                for (int by = range[2]; by <= range[3]; by++) for (int bx = range[0]; bx <= range[1]; bx++) start[by * tx + bx + 1]++;
            }
            for (int t = 0; t < tiles; t++) start[t + 1] += start[t];
            int[] out = new int[start[tiles]];
            int[] fill = java.util.Arrays.copyOf(start, tiles);
            for (int i = 0; i < tris.count; i++) {
                if (!tileRange(tris, i, tx, ty, range)) continue;
                for (int by = range[2]; by <= range[3]; by++) for (int bx = range[0]; bx <= range[1]; bx++) out[fill[by * tx + bx]++] = i;
            }
            return new Bins(start, out);
        }

        /** 三角形 {@code i} の外接矩形が重なるタイルの範囲（{@code bx0, bx1, by0, by1}）を {@code range} へ書く。画面の外なら偽。 */
        private boolean tileRange(Tris tris, int i, int tx, int ty, int[] range) {
            int o = i * 3;
            float minX = Math.min(tris.sx[o], Math.min(tris.sx[o + 1], tris.sx[o + 2]));
            float maxX = Math.max(tris.sx[o], Math.max(tris.sx[o + 1], tris.sx[o + 2]));
            float minY = Math.min(tris.sy[o], Math.min(tris.sy[o + 1], tris.sy[o + 2]));
            float maxY = Math.max(tris.sy[o], Math.max(tris.sy[o + 1], tris.sy[o + 2]));
            if (maxX < 0 || maxY < 0 || minX >= w || minY >= h) return false;
            range[0] = Math.max(0, (int) Math.floor(minX) / TILE);
            range[1] = Math.min(tx - 1, (int) Math.floor(maxX) / TILE);
            range[2] = Math.max(0, (int) Math.floor(minY) / TILE);
            range[3] = Math.min(ty - 1, (int) Math.floor(maxY) / TILE);
            return true;
        }

        private void drawBin(Tris tris, Bins bins, int tile, float[] hdr, float[] depth, int x0, int y0, int x1, int y1,
                             Scene3DShader shader, Scene3DShader.Scratch scratch) {
            int[] order = bins.tris();
            float[] slope = new float[6];
            for (int bi = bins.start()[tile], bn = bins.start()[tile + 1]; bi < bn; bi++) {
                int i = order[bi];
                int o = i * 3;
                double ax = tris.sx[o], ay = tris.sy[o], bx = tris.sx[o + 1], by = tris.sy[o + 1], cx = tris.sx[o + 2], cy = tris.sy[o + 2];
                double area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay);
                if (area == 0) continue;
                double invArea = 1.0 / area;
                int minX = Math.max(x0, (int) Math.floor(Math.min(ax, Math.min(bx, cx))));
                int maxX = Math.min(x1 - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx))));
                int minY = Math.max(y0, (int) Math.floor(Math.min(ay, Math.min(by, cy))));
                int maxY = Math.min(y1 - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy))));
                MaterialDesc mat = materials.get(tris.mat[i]);
                float z0 = tris.sz[o], z1 = tris.sz[o + 1], z2 = tris.sz[o + 2];
                float w0 = tris.iw[o], w1 = tris.iw[o + 1], w2 = tris.iw[o + 2];
                DrawState state = mat.state();
                CompareOp test = state.depthFunc();
                BlendOp blend = mat.blend();
                boolean writesDepth = mat.writesDepth(), writesColor = state.colorWrite(), shades = writesColor || mat.cutoffByte() > 0;
                Texture3D small = mat.baseColorMap() != null && mat.baseColorMap().levels() > 1 ? mat.baseColorMap() : null;
                // 重み e0〜e2 の、画素を右・下へ 1 つ進めたときの変化
                double e0x = (by - cy) * invArea, e1x = (cy - ay) * invArea, e2x = (ay - by) * invArea;
                double e0y = (cx - bx) * invArea, e1y = (ax - cx) * invArea, e2y = (bx - ax) * invArea;
                float shift = 0f;
                if (state.offsetFactor() != 0f || state.offsetUnits() != 0f) { // glPolygonOffset（z は −1〜1 なので 2 倍）
                    float steep = (float) Math.max(Math.abs(e0x * z0 + e1x * z1 + e2x * z2), Math.abs(e0y * z0 + e1y * z1 + e2y * z2));
                    shift = steep * state.offsetFactor() + 2f * DEPTH_STEP * state.offsetUnits();
                }
                if (small != null) {
                    slope[0] = (float) (e0x * w0); slope[1] = (float) (e1x * w1); slope[2] = (float) (e2x * w2);
                    slope[3] = (float) (e0y * w0); slope[4] = (float) (e1y * w1); slope[5] = (float) (e2y * w2);
                }
                // 上辺・左辺の規則（共有辺を二重に塗らない）。面積の符号で向きが変わるので、符号をそろえて判定する
                boolean pos = area > 0;
                for (int py = minY; py <= maxY; py++) {
                    double sy = py + 0.5;
                    for (int pxl = minX; pxl <= maxX; pxl++) {
                        double sx = pxl + 0.5;
                        double e0 = ((cx - bx) * (sy - by) - (cy - by) * (sx - bx)) * invArea; // 頂点 a の重み
                        double e1 = ((ax - cx) * (sy - cy) - (ay - cy) * (sx - cx)) * invArea; // b
                        double e2 = ((bx - ax) * (sy - ay) - (by - ay) * (sx - ax)) * invArea; // c
                        if (e0 < 0 || e1 < 0 || e2 < 0) continue;
                        if ((e0 == 0 && !edgeOwned(bx, by, cx, cy, pos)) || (e1 == 0 && !edgeOwned(cx, cy, ax, ay, pos))
                                || (e2 == 0 && !edgeOwned(ax, ay, bx, by, pos))) continue;
                        float z = (float) (e0 * z0 + e1 * z1 + e2 * z2);
                        if (z > 1f || z < -1f) continue;
                        if (shift != 0f) z = Math.min(1f, Math.max(-1f, z + shift));
                        int di = (py - y0) * TILE + (pxl - x0);
                        if (!passes(test, z, depth[di])) continue;
                        // 透視補正: 1/w で重みを補正
                        double pw0 = e0 * w0, pw1 = e1 * w1, pw2 = e2 * w2;
                        double ps = pw0 + pw1 + pw2;
                        if (!(ps > 0)) continue;
                        float f0 = (float) (pw0 / ps), f1 = (float) (pw1 / ps), f2 = (float) (pw2 / ps);
                        if (shades) {
                            float lod = small == null ? 0f : lod(small, tris.values, o * Scene3DShader.VALUES + Scene3DShader.UV, slope, (float) ps, f0, f1, f2);
                            if (!shader.shade(tris.values, o * Scene3DShader.VALUES, tris.back[i], mat, f0, f1, f2, lod, scratch)) continue; // アルファテスト
                        }
                        if (writesDepth) depth[di] = z;
                        if (writesColor) blend(blend, scratch.out, hdr, (pxl + py * w) * 4);
                    }
                }
            }
        }

        private static boolean passes(CompareOp op, float z, float there) {
            return switch (op) {
                case NEVER -> false;
                case LESS -> z < there;
                case EQUAL -> z == there;
                case LESS_EQUAL -> z <= there;
                case GREATER -> z > there;
                case NOT_EQUAL -> z != there;
                case GREATER_EQUAL -> z >= there;
                case ALWAYS -> true;
            };
        }

        /** 事前乗算の色 {@code s} を {@code to[at..]} へ合わせる（{@link BlendOp} の式。HDR は上限なし）。 */
        private static void blend(BlendOp mode, float[] s, float[] to, int at) {
            float ia = 1f - s[3];
            for (int c = 0; c < 4; c++) {
                to[at + c] = switch (mode) {
                    case NONE -> s[c];
                    case PREMULTIPLIED -> s[c] + to[at + c] * ia;
                    case ADDITIVE -> s[c] + (c == 3 ? to[at + c] * ia : to[at + c]);
                    case MULTIPLY -> c == 3 ? to[at + c] : to[at + c] * (s[c] + ia);
                };
            }
        }

        /**
         * 画像 {@code map} の縮小した段の選び方（{@link Texture3D#sample(float, float, boolean, float, float[])} の {@code lod}）: 画素を右・下へ
         * 1 つ進めたときに動く元の画素の数の、大きい方の対数。{@code slope} は「重み ÷ w」の変化（右 3・下 3）、{@code sum} はこの画素の和。
         */
        private static float lod(Texture3D map, float[] values, int uv, float[] slope, float sum, float f0, float f1, float f2) {
            int a = uv, b = uv + Scene3DShader.VALUES, c = b + Scene3DShader.VALUES;
            float u = f0 * values[a] + f1 * values[b] + f2 * values[c], v = f0 * values[a + 1] + f1 * values[b + 1] + f2 * values[c + 1], most = 0f;
            for (int k = 0; k < 6; k += 3) {
                float du = (slope[k] * (values[a] - u) + slope[k + 1] * (values[b] - u) + slope[k + 2] * (values[c] - u)) / sum * map.width();
                float dv = (slope[k] * (values[a + 1] - v) + slope[k + 1] * (values[b + 1] - v) + slope[k + 2] * (values[c + 1] - v)) / sum * map.height();
                most = Math.max(most, du * du + dv * dv);
            }
            return most > 1f ? (float) (0.5 * Math.log(most) / Math.log(2)) : 0f;
        }

        /** 重みがちょうど 0 の辺（頂点 p→q）を、この三角形が所有するか（上辺・左辺の規則）。 */
        private static boolean edgeOwned(double px, double py, double qx, double qy, boolean pos) {
            double dx = qx - px, dy = qy - py;
            if (!pos) { dx = -dx; dy = -dy; }
            return dy > 0 || (dy == 0 && dx < 0);
        }
    }

    private static float det3(float[] m) {
        return m[0] * (m[5] * m[10] - m[9] * m[6]) - m[4] * (m[1] * m[10] - m[9] * m[2]) + m[8] * (m[1] * m[6] - m[5] * m[2]);
    }

    /** 法線行列 = 左上 3×3 の逆行列の転置（列優先で 9 要素: 行 r・列 c は {@code [c*3 + r]}）。 */
    private static float[] normalMatrix(float[] m) {
        float m0 = m[0], m1 = m[1], m2 = m[2], m4 = m[4], m5 = m[5], m6 = m[6], m8 = m[8], m9 = m[9], m10 = m[10];
        float c00 = m5 * m10 - m9 * m6, c01 = m9 * m2 - m1 * m10, c02 = m1 * m6 - m5 * m2;
        float det = m0 * c00 + m4 * c01 + m8 * c02;
        if (Math.abs(det) < 1e-20f) return new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        float id = 1f / det;
        // 逆行列（列優先）
        float i0 = c00 * id, i1 = c01 * id, i2 = c02 * id;
        float i4 = (m8 * m6 - m4 * m10) * id, i5 = (m0 * m10 - m8 * m2) * id, i6 = (m4 * m2 - m0 * m6) * id;
        float i8 = (m4 * m9 - m8 * m5) * id, i9 = (m8 * m1 - m0 * m9) * id, i10 = (m0 * m5 - m4 * m1) * id;
        // 転置して返す: 結果 N = inv^T。N の列 c・行 r の値は inv の列 r・行 c
        return new float[]{i0, i4, i8, i1, i5, i9, i2, i6, i10};
    }
}
