package com.nishiyu.enderframelib.core.paint.gpu;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.paint.RetainPlan;
import com.nishiyu.enderframelib.core.paint.port.GpuScrollLayer;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import java.util.HashMap;
import java.util.LinkedHashMap;

/**
 * GPU の描画器のスクロールの保持層（M3b-4b。M3g-10 で {@link GpuRenderBackend} から分けた）: 実際にスクロールしたコンテナの中身を画面の大きさの
 * テクスチャへ描いて持ち、中身の印（{@link GpuScrollLayer#token}）と姿勢の線形部が同じ間はずらして重ねるだけにする。保持するのは主の描画先へ直に
 * 描いているとき（グループ・保つ層の段の中では保たない）だけ。層の置き場・パス・画布は描画器が持つ。スレッドセーフではない。
 */
final class GpuScrollLayers {
    private static final int MAX_RETAINED = 3;

    private final GpuRenderBackend gpu;
    private final LinkedHashMap<String, Held> retained = new LinkedHashMap<>(8, 0.75f, true);
    private final HashMap<String, Matrix2D> seenPose = new HashMap<>();
    private final HashMap<String, Object> seenToken = new HashMap<>();
    private long skipped, recorded;
    /** 矩形の木があふれた（以後は保持しない。描き直す形が層ごとに変わるので）。 */
    private boolean overflowed;
    /** スクロール層を保持するか（描画器ごと。切ると毎フレーム全部を描く。絵は同じでなければならない）。 */
    boolean enabled = true;

    private static final class Held {
        GpuTexture layer;
        Object token;
        Matrix2D pose;
    }

    GpuScrollLayers(GpuRenderBackend gpu) {
        this.gpu = gpu;
    }

    long skipped() { return skipped; }

    long recorded() { return recorded; }

    boolean isEmpty() { return retained.isEmpty(); }

    /** 保持した層を全て捨てる（大きさ・書体・矩形の木が変わった・閉じる）。 */
    void release() {
        for (Held r : retained.values()) if (r.layer != null) r.layer.close();
        retained.clear();
        seenPose.clear();
        seenToken.clear();
    }

    /** 矩形の木があふれた（あふれたフレームの後に 1 度だけ呼ぶ。以後は保持しない）。 */
    void overflowed() {
        if (overflowed) return;
        overflowed = true;
        release();
    }

    /** 大きさが変わった: 捨てて、あふれの印も下ろす。 */
    void resized() {
        release();
        overflowed = false;
    }

    /** スクロールの中身を保持層にするか（{@code GpuLayerSink#planScrollLayerBounds}）。 */
    RetainPlan plan(String key, Object token, Matrix2D pose, int x0, int y0, int x1, int y1) {
        if (!enabled || overflowed || gpu.rects == null || !gpu.layerStack.isEmpty()) return RetainPlan.NONE;
        if ((long) (x1 - x0) * (y1 - y0) * 8L < (long) gpu.width * gpu.height) return RetainPlan.NONE;
        Held r = retained.get(key);
        if (r == null) {
            Matrix2D was = seenPose.get(key);
            Object wasToken = seenToken.get(key);
            seenPose.put(key, pose);
            seenToken.put(key, token);
            boolean moved = was != null && wasToken == token && (was.e() != pose.e() || was.f() != pose.f());
            if (!moved) return RetainPlan.NONE;
        }
        if (r != null && r.token == token && samePose(r.pose, pose)) {
            int dx = (int) Math.round(pose.e() - r.pose.e()), dy = (int) Math.round(pose.f() - r.pose.f());
            if (x0 - dx >= 0 && y0 - dy >= 0 && x1 - dx <= gpu.width && y1 - dy <= gpu.height) return RetainPlan.SKIP;
        }
        if (r == null) {
            while (retained.size() >= MAX_RETAINED) {
                String oldest = retained.keySet().iterator().next();
                Held rem = retained.remove(oldest);
                if (rem.layer != null) rem.layer.close();
            }
            GpuTexture layer = gpu.createLayer(false);
            if (layer == null) return RetainPlan.NONE;
            r = new Held();
            r.layer = layer;
            retained.put(key, r);
        }
        r.token = null;
        return RetainPlan.RECORD;
    }

    private static boolean samePose(Matrix2D a, Matrix2D b) {
        return a != null && a.a() == b.a() && a.b() == b.b() && a.c() == b.c() && a.d() == b.d();
    }

    void begin(GpuScrollLayer l) {
        Held r = retained.get(l.key());
        if (r == null) return;
        gpu.pushSurface(r.layer, gpu.width, gpu.height, null, l.key(), true);
    }

    boolean end(GpuScrollLayer l) {
        if (!gpu.topSurfaceIs(l.key())) return false;
        gpu.popSurface(true);
        Held r = retained.get(l.key());
        if (r == null) return false;
        r.token = l.token();
        r.pose = l.pose();
        recorded++;
        composite(r, 0, 0, l);
        return true;
    }

    void draw(GpuScrollLayer l) {
        Held r = retained.get(l.key());
        if (r == null || r.token == null) return;
        skipped++;
        composite(r, (int) Math.round(l.pose().e() - r.pose.e()), (int) Math.round(l.pose().f() - r.pose.f()), l);
    }

    private void composite(Held r, int dx, int dy, GpuScrollLayer l) {
        int[] b = l.bounds();
        int w = gpu.width, h = gpu.height;
        float x0 = Math.max(0, b[0]), y0 = Math.max(0, b[1]), x1 = Math.min(w, b[2]), y1 = Math.min(h, b[3]);
        if (x1 <= x0 || y1 <= y0) return;
        float[] zero = new float[4];
        GpuCanvas canvas = gpu.canvas();
        if (!canvas.acceptsRectImage(Matrix2D.IDENTITY, x0, y0, x1, y1, zero, zero, l.clip(), 1f, 2048)) return;
        boolean flip = gpu.device.caps().bottomUpFramebuffer(); // 層の行の向きは API に依る（GL は下から上・Vulkan は上から下。T2b）
        gpu.flushOverlay();
        canvas.pushRectImage(Matrix2D.IDENTITY, r.layer, w, h, x0, y0, x1, y1, dx, flip ? dy + h : dy, 1f, flip ? -1f : 1f, x0, y0, x1, y1,
                zero, zero, 1, 0f, 0f, l.clip(), 1f);
    }
}
