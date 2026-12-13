package com.nishiyu.enderframelib.core.paint.gpu;

import com.nishiyu.enderframelib.core.paint.port.GpuLayerSink.GroupExtras;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.LoadOp;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBindings;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuPass;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ShaderPrograms;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.paint.model.ClipShape;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.paint.port.GpuClip;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** フィルタの効果の段（{@code filter} の各段・ぼかし〔縮小つき〕・{@code backdrop-filter}）をオフスクリーンの層へ掛け、グループを閉じて親へ合成する。状態（層・パス・画面の大きさ）は {@link GpuRenderBackend} が持つ。A8 で {@code GpuRenderBackend} から分けた。 */
final class GpuEffects {

    private final GpuRenderBackend gpu;

    GpuEffects(GpuRenderBackend gpu) {
        this.gpu = gpu;
    }

    private int[] glRectToPassScissor(int[] r) {
        return new int[]{r[0], gpu.viewH - r[3], r[2] - r[0], r[3] - r[1]};
    }

    private static int[] toPassScissor(int[] r) {
        return r == null ? null : new int[]{r[0], r[1], r[2] - r[0], r[3] - r[1]};
    }

    private static int[] clampTo(int[] r, int w, int h) {
        int x0 = Math.max(0, r[0]), y0 = Math.max(0, r[1]), x1 = Math.min(w, r[2]), y1 = Math.min(h, r[3]);
        return x1 > x0 && y1 > y0 ? new int[]{x0, y0, x1, y1} : null;
    }

    private int[] clampInts(int[] r) { return clampTo(r, gpu.viewW, gpu.viewH); }

    private int[] clampToScreen(float[] r) {
        int x0 = Math.max(0, (int) Math.floor(r[0])), y0 = Math.max(0, (int) Math.floor(r[1]));
        int x1 = Math.min(gpu.viewW, (int) Math.ceil(r[2])), y1 = Math.min(gpu.viewH, (int) Math.ceil(r[3]));
        return x1 > x0 && y1 > y0 ? new int[]{x0, y0, x1, y1} : null;
    }

    private void touchUnbounded() {
        if (!gpu.layerStack.isEmpty()) gpu.layerStack.get(gpu.layerStack.size() - 1).unbounded = true;
    }

    /** {@link #endGroup} の作業用（途中の層）。入れ子にならない（閉じるのは 1 つずつ）。 */
    private final List<GpuTexture> groupTemps = new ArrayList<>();

    private final float[] fxClipD = new float[GpuRenderBackend.MAX_CLIP_VEC * 4];

    private final float[] fxBD = new float[12];

    private int fxClipKind, fxEvenOdd, fxClipN, fxHasB;

    private float fxInvA, fxInvB, fxInvC, fxInvD, fxInvE, fxInvF, fxShapeScale;

    private int fxMaskMode, fxBlend;

    private float fxOffX, fxOffY, fxShadowR, fxShadowG, fxShadowB, fxShadowA;

    private float fxUvScaleX, fxUvScaleY, fxUvMaxX, fxUvMaxY;

    private int fxTaps, fxK;

    private float fxDirX, fxDirY, fxSigma, fxStep, fxTexelX, fxTexelY;

    private final float[] fxMat = new float[12];

    private int fxHasMatrix;

    private float fxOpacity;

    private int fxMode;

    private float fxViewW, fxViewH;

    // FX uniforms 作業状態（29 個の順を ShaderPrograms.FX と一致させる）
    private float fxDevX0, fxDevY0, fxDevX1, fxDevY1;

    private final ByteBuffer fxUniforms = ByteBuffer.allocateDirect(ShaderPrograms.FX.uniformBytes())
            .order(ByteOrder.nativeOrder());

    private final GpuTexture[] fxSamplers = new GpuTexture[3];

    private static final int[] OFFSCREEN = new int[0];

    /** 効果の段の種類と段（フィルターの列を段に分けたもの）。 */
    enum StageKind { COLOR, BLUR, DROP }

    static final class Stage {
        StageKind kind;
        float[] matrix;
        float opacity = 1f;
        float sigma, dx, dy;
        int color;
    }

    private static List<Stage> stages(List<FilterOp> ops) {
        List<Stage> out = new ArrayList<>();
        for (FilterOp op : ops) {
            switch (op.kind()) {
                case COLOR_MATRIX, OPACITY -> {
                    Stage st = out.isEmpty() || out.get(out.size() - 1).kind != StageKind.COLOR ? null : out.get(out.size() - 1);
                    if (st == null) {
                        st = new Stage();
                        st.kind = StageKind.COLOR;
                        out.add(st);
                    }
                    if (op.matrix() == null) {
                        st.opacity *= op.amount();
                    } else {
                        st.matrix = st.matrix == null ? op.matrix()
                                : FilterOp.optimize(List.of(FilterOp.color(st.matrix), FilterOp.color(op.matrix()))).get(0).matrix();
                    }
                }
                case BLUR -> {
                    Stage st = new Stage();
                    st.kind = StageKind.BLUR;
                    st.sigma = op.amount();
                    out.add(st);
                }
                case DROP_SHADOW -> {
                    Stage st = new Stage();
                    st.kind = StageKind.DROP;
                    st.sigma = op.amount();
                    st.dx = op.dx();
                    st.dy = op.dy();
                    st.color = op.color();
                    out.add(st);
                }
            }
        }
        return out;
    }

    /**
     * グループ 1 つを閉じるまでに同時に借りる作業用の層の数の上限（グループの層・マスク・効果の段の途中・切り抜き・背景の写し。M9-2H）。
     * {@code GpuRenderBackend#beginGroup} が開く前に予算を確かめるのに使う。ぼかしは縮小の 4 枚、影はそれに 1 枚を足して数える。
     */
    static int layersFor(List<FilterOp> filters, boolean masked, BlendMode blend, GroupExtras x) {
        int n = 1 + (masked ? 1 : 0) + stageLayers(filters);
        if (blend != null && blend != BlendMode.NORMAL) n++; // 背景の写し
        if (x != null) {
            if (x.clip() != null || x.ancestors() != null) n += 2; // 覆い率の層と切り抜いた出力
            if (x.backdropShape() != null && x.backdrop() != null && !x.backdrop().isEmpty()) n += 3 + stageLayers(x.backdrop()); // 写し・塗りの上・覆い率
        }
        return n;
    }

    private static int stageLayers(List<FilterOp> ops) {
        int n = 0;
        if (ops != null) for (FilterOp op : ops) n += switch (op.kind()) {
            case BLUR -> 4;
            case DROP_SHADOW -> 5;
            default -> 1;
        };
        return n;
    }

    private final float[] noRadii = new float[4];
    /** 覆い率の層を描く先の印（{@link GpuRenderBackend#pushSurface}）。 */
    private final Object coverageKey = new Object();

    /** 錨の祖先の切り抜き（{@link GroupExtras#ancestors}）を覆い率の層に塗れるか（無ければ真。M9-1 ①）。 */
    boolean acceptsAncestors(GroupExtras x) {
        return x.ancestors() == null
                || (gpu.rects != null && gpu.rects.accepts(Matrix2D.IDENTITY, 0, 0, gpu.viewW, gpu.viewH, noRadii, noRadii, x.ancestors(), 1f));
    }

    /**
     * 祖先の切り抜き {@code clips}（デバイス画素の図形の列）の覆い率をアルファに持つ作業用の層（今の描く先と同じ大きさ。作れなければ null）。
     * fx の段（{@code uMaskMode > 0} の mode 5・6）が {@code uAux} として読み、フィルターの出力と貼る背景の強さに掛ける（M9-1 ①。重ねる合成では
     * 背景が透けている所で背景を 2 度足すので、覆い率は混ぜる式の中で掛ける）。
     */
    private GpuTexture coverage(GpuClip[] clips, List<GpuTexture> temps) {
        GpuTexture cov = gpu.acquireLayer();
        if (cov == null) return null;
        temps.add(cov);
        int w = gpu.viewW, h = gpu.viewH;
        gpu.pushSurface(cov, w, h, null, coverageKey, true);
        gpu.canvas().fillCoverage(clips, w, h, noRadii);
        gpu.popSurface(true);
        return cov;
    }

    /** このフレームの根が閉じた群か（{@link com.nishiyu.enderframelib.core.paint.RenderFrame#isolatesRoot}。M9-1 ②）。 */
    private boolean isolated;

    void beginFrame(boolean isolatedRoot) { isolated = isolatedRoot; }

    /** 主の描画先を消す色（根が閉じた群なら透明。でなければ塗りの色 {@code premul}）。 */
    int mainClear(int premul) { return isolated ? 0 : premul; }

    /**
     * 根が閉じた群のフレームで、主の描画先の描き直した範囲の根のグループ（透明の上に描いた）の下へ UA の塗りの色 {@code premul}（事前乗算）を
     * 敷く（M9-1 ②。合成 1 §3.1: ルートのグループの背景は透明なので、mix-blend-mode は地の色と混ざらない）。描画先を写した作業用の層を fx の段
     * （mode 9）で戻す。
     */
    void underlay(int premul) {
        if (!isolated || premul == 0 || !gpu.layerStack.isEmpty() || !gpu.activeMainCleared) return; // 開いていない主の描画先は前のフレームの絵のまま
        GpuTexture copy = copyBackdrop(bounds(gpu.damage.main()));
        if (copy == null) return;
        drawCanvas(gpu.currentTarget(), copy, premul);
        gpu.releaseLayer(copy);
    }

    /** 鋏の矩形の列 {@code {x, y, 幅, 高さ}…} の外接矩形 {@code {x0, y0, x1, y1}}（null は全面で null）。 */
    private static int[] bounds(int[] sc) {
        if (sc == null) return null;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int o = 0; o + 3 < sc.length; o += 4) {
            x0 = Math.min(x0, sc[o]);
            y0 = Math.min(y0, sc[o + 1]);
            x1 = Math.max(x1, sc[o] + sc[o + 2]);
            y1 = Math.max(y1, sc[o + 1] + sc[o + 3]);
        }
        return x1 <= x0 ? new int[4] : new int[]{x0, y0, x1, y1};
    }

    /** {@code src} の下へ塗りの色 {@code premul} を敷いた絵を {@code dst} へ描く（混ぜずに書く）。 */
    private void drawCanvas(GpuTexture dst, GpuTexture src, int premul) {
        resetFx(9);
        fxShadowR = ((premul >>> 16) & 0xFF) / 255f;
        fxShadowG = ((premul >>> 8) & 0xFF) / 255f;
        fxShadowB = (premul & 0xFF) / 255f;
        fxShadowA = (premul >>> 24) / 255f;
        drawFx(dst, false, src, null, null, null);
    }

    /** 根のグループへ重ねる背景のフィルターの背景（{@code orig} の下へ塗りの色を敷いた作業用の層。敷く色が無ければ {@code orig}。M9-1 ②）。 */
    private GpuTexture onCanvas(GpuTexture orig, List<GpuTexture> temps) {
        if (!isolated || gpu.clearPremul == 0 || !gpu.layerStack.isEmpty()) return orig;
        GpuTexture out = gpu.acquireLayer();
        if (out == null) return orig;
        temps.add(out);
        drawCanvas(out, orig, gpu.clearPremul);
        return out;
    }

    void endGroup(GpuRenderBackend.Entry e) {
        List<GpuTexture> temps = groupTemps;
        temps.clear();
        GpuTexture cur = e.layer;
        List<Stage> stages = e.filters.isEmpty() ? List.of() : stages(e.filters);
        float[] finalMatrix = null;
        float finalOpacity = e.opacity;
        if (!stages.isEmpty() && stages.get(stages.size() - 1).kind == StageKind.COLOR) {
            Stage last = stages.remove(stages.size() - 1);
            finalMatrix = last.matrix;
            finalOpacity *= last.opacity;
        }
        boolean bounded = gpu.boundedLayers && !e.unbounded && (e.extras == null || e.extras.clip() == null) && stages.size() <= 1;
        if (!bounded || e.mask != null) gpu.ensureCleared(e);
        int[] region = bounded ? clampToScreen(e.bounds) : null;
        boolean hasBackdrop = e.extras != null && e.extras.backdropShape() != null && !e.extras.backdrop().isEmpty();
        if (bounded && region == null && !hasBackdrop) {
            gpu.releaseLayer(e.layer);
            if (e.mask != null) gpu.releaseLayer(e.mask);
            return;
        }
        if (hasBackdrop) applyBackdropFilter(e, temps);
        if (bounded && region == null) {
            gpu.releaseLayer(e.layer);
            if (e.mask != null) gpu.releaseLayer(e.mask);
            for (GpuTexture t : temps) gpu.releaseLayer(t);
            return;
        }
        for (Stage st : stages) {
            GpuTexture next = runStage(st, cur, e.map, temps, region);
            if (next == null) break;
            cur = next;
        }
        GpuTexture cov = e.extras == null || e.extras.ancestors() == null ? null : coverage(e.extras.ancestors(), temps);
        if (e.extras != null && (e.extras.clip() != null || cov != null)) {
            // clip-path の図形と、祖先の切り抜き（覆い率の層 cov。中の項目は掛けずに描いた。フィルターで外へ広がった画素も。M9-1 ①）で切る
            GpuTexture out = gpu.acquireLayer();
            if (out != null) {
                temps.add(out);
                resetFx(5);
                setShapes(e.extras, false);
                fxMaskMode = cov == null ? 0 : 1;
                drawFx(out, false, cur, cov, null, null);
                cur = out;
            }
        }

        GpuTexture backdrop = e.blend != BlendMode.NORMAL ? copyBackdrop(region) : null;
        int[] scissor = toPassScissor(region);
        if (backdrop != null) {
            temps.add(backdrop);
            if (!gpu.layerStack.isEmpty()) gpu.ensureCleared(gpu.layerStack.get(gpu.layerStack.size() - 1));
            resetFx(4);
            fxOpacity = finalOpacity;
            fxMaskMode = e.mask == null ? 0 : (e.luminance ? 2 : 1);
            fxBlend = e.blend.ordinal();
            setMatrix(finalMatrix);
            drawFx(gpu.currentTarget(), false, cur, e.mask, backdrop, scissor);
            if (region != null) gpu.touchAndEnsureCleared(region[0], region[1], region[2], region[3]);
            else gpu.touchAndEnsureCleared(0, 0, gpu.viewW, gpu.viewH);
            gpu.releaseLayer(e.layer);
            if (e.mask != null) gpu.releaseLayer(e.mask);
            for (GpuTexture t : temps) gpu.releaseLayer(t);
            return;
        }
        if (!gpu.layerStack.isEmpty()) gpu.ensureCleared(gpu.layerStack.get(gpu.layerStack.size() - 1));
        resetFx(1);
        fxOpacity = finalOpacity;
        fxMaskMode = e.mask == null ? 0 : (e.luminance ? 2 : 1);
        setMatrix(finalMatrix);
        drawFx(gpu.currentTarget(), true, cur, e.mask, null, scissor);
        if (region != null) gpu.touchAndEnsureCleared(region[0], region[1], region[2], region[3]);
        else if (e.unbounded) touchUnbounded();
        else gpu.touchAndEnsureCleared(0, 0, gpu.viewW, gpu.viewH);

        gpu.releaseLayer(e.layer);
        if (e.mask != null) gpu.releaseLayer(e.mask);
        for (GpuTexture t : temps) gpu.releaseLayer(t);
    }

    private void applyBackdropFilter(GpuRenderBackend.Entry e, List<GpuTexture> temps) {
        List<Stage> bstages = stages(e.extras.backdrop());
        int[] shape = gpu.boundedLayers && bstages.size() == 1 ? backdropDeviceBounds(e) : null;
        if (shape == OFFSCREEN) return;
        int[] copyRegion = null;
        if (shape != null) {
            int margin = 0;
            Stage st = bstages.get(0);
            if (st.kind != StageKind.COLOR) {
                float sx = st.sigma * (float) Math.hypot(e.map[0], e.map[1]);
                float sy = st.sigma * (float) Math.hypot(e.map[2], e.map[3]);
                margin = (int) Math.ceil(3.5f * Math.max(sx, sy)) + 4;
            }
            copyRegion = clampInts(new int[]{shape[0] - margin, shape[1] - margin, shape[2] + margin, shape[3] + margin});
        }
        GpuTexture orig = copyBackdrop(copyRegion);
        if (orig == null) return;
        if (shape != null) gpu.touchAndEnsureCleared(shape[0], shape[1], shape[2], shape[3]);
        else touchUnbounded();
        temps.add(orig);
        GpuTexture filtered = onCanvas(orig, temps); // 加工する背景は塗りの色の上、混ぜる元は根のグループのまま（LayerFx#backdrop と同じ）
        for (Stage st : bstages) {
            int[] out = shape == null ? null : shape.clone();
            GpuTexture next = st.kind == StageKind.BLUR ? blur(st.sigma, filtered, e.map, temps, out, false)
                    : runStage(st, filtered, e.map, temps, out);
            if (next == null) break;
            filtered = next;
        }
        GpuTexture cov = e.extras.ancestors() == null ? null : coverage(e.extras.ancestors(), temps); // 貼る背景は祖先の切り抜きの中だけ（M9-1 ①）
        resetFx(6);
        fxOpacity = e.opacity;
        setShapes(e.extras, true);
        fxMaskMode = cov == null ? 0 : 1;
        drawFx(gpu.currentTarget(), false, filtered, cov, orig, toPassScissor(shape));
    }

    private int[] backdropDeviceBounds(GpuRenderBackend.Entry e) {
        ClipShape shape = e.extras.backdropShape();
        float[] d = shape == null ? null : shape.data();
        if (d == null || d.length < 4) return null;
        Matrix2D pose = e.extras.pose();
        double[] xs = {d[0], d[2], d[0], d[2]}, ys = {d[1], d[1], d[3], d[3]};
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double x = pose.applyX(xs[i], ys[i]), y = pose.applyY(xs[i], ys[i]);
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
        }
        int[] r = clampToScreen(new float[]{(float) minX - 1, (float) minY - 1, (float) maxX + 1, (float) maxY + 1});
        return r == null ? OFFSCREEN : r;
    }

    private GpuTexture copyBackdrop(int[] region) {
        gpu.batch.yieldTo(); // 今の描く先の画素を読む（まとめた兄弟の画素を読まない。M9-1 ⑦）
        GpuTexture bd = gpu.acquireLayer();
        if (bd == null) return null;
        if (!gpu.layerStack.isEmpty()) gpu.ensureCleared(gpu.layerStack.get(gpu.layerStack.size() - 1));
        gpu.endPass();
        int[] copyRect = region == null ? new int[]{0, 0, gpu.viewW, gpu.viewH}
                : new int[]{region[0], region[1], region[2] - region[0], region[3] - region[1]};
        gpu.activeFrame.copy(gpu.currentTarget(), bd, copyRect);
        return bd;
    }

    private GpuTexture runStage(Stage st, GpuTexture in, double[] m, List<GpuTexture> temps, int[] region) {
        switch (st.kind) {
            case COLOR -> {
                GpuTexture out = gpu.acquireLayer();
                if (out == null) return null;
                temps.add(out);
                resetFx(1);
                fxOpacity = st.opacity;
                fxMaskMode = 0;
                setMatrix(st.matrix);
                drawFx(out, false, in, null, null, null);
                return out;
            }
            case BLUR -> {
                return blur(st.sigma, in, m, temps, region, true);
            }
            default -> {
                int[] inRegion = region == null ? null : region.clone();
                GpuTexture blurred = blur(st.sigma, in, m, temps, region, true);
                if (blurred == null) return null;
                GpuTexture out = gpu.acquireLayer();
                if (out == null) return null;
                temps.add(out);
                float ox = (float) (m[0] * st.dx + m[2] * st.dy);
                float oy = (float) (m[1] * st.dx + m[3] * st.dy);
                resetFx(3);
                fxOffX = ox / blurred.width(); // 引く層の物理寸法の割合（M9-2H）
                fxOffY = gpu.device.caps().bottomUpFramebuffer() ? -oy / blurred.height() : oy / blurred.height();
                fxShadowR = ((st.color >>> 16) & 0xFF) / 255f;
                fxShadowG = ((st.color >>> 8) & 0xFF) / 255f;
                fxShadowB = (st.color & 0xFF) / 255f;
                fxShadowA = ((st.color >>> 24) & 0xFF) / 255f;
                int[] sc = null;
                if (region != null) {
                    int sx0 = Math.max(0, Math.min(region[0] + Math.round(ox), inRegion[0]));
                    int sy0 = Math.max(0, Math.min(region[1] + Math.round(oy), inRegion[1]));
                    int sx1 = Math.min(gpu.viewW, Math.max(region[2] + Math.round(ox), inRegion[2]));
                    int sy1 = Math.min(gpu.viewH, Math.max(region[3] + Math.round(oy), inRegion[3]));
                    region[0] = sx0; region[1] = sy0; region[2] = sx1; region[3] = sy1;
                    sc = toPassScissor(region);
                }
                drawFx(out, false, in, blurred, null, sc);
                return out;
            }
        }
    }

    private GpuTexture blur(float sigma, GpuTexture in, double[] m, List<GpuTexture> temps, int[] region, boolean expand) {
        float sx = sigma * (float) Math.hypot(m[0], m[1]);
        float sy = sigma * (float) Math.hypot(m[2], m[3]);
        if (sx < 0.05f && sy < 0.05f) return in;
        float[] step = new float[2];
        int[] reach = new int[2];
        for (int axis = 0; axis < 2; axis++) {
            float sg = axis == 0 ? sx : sy;
            if (sg < 0.05f) continue;
            step[axis] = Math.max(1f, sg / 12f);
            reach[axis] = (int) Math.ceil(Math.min(40, Math.ceil(3f * sg / step[axis])) * step[axis]) + 2;
        }
        if (region != null && gpu.downsampledBlur) {
            float smax = Math.max(sx, sy);
            int k = 1;
            while (smax / k > 6f && k < 16) k *= 2;
            if (k > 1) return blurDownsampled(sx, sy, k, in, temps, region, expand);
        }
        int[] first = null, second = null;
        if (region != null) {
            int ex = expand ? reach[0] : 0, ey = expand ? reach[1] : 0;
            second = new int[]{region[0] - ex, region[1] - ey, region[2] + ex, region[3] + ey};
            first = new int[]{second[0], second[1] - reach[1], second[2], second[3] + reach[1]};
            first = clampInts(first);
            second = clampInts(second);
            if (first == null || second == null) return in;
        }
        GpuTexture cur = in;
        for (int axis = 0; axis < 2; axis++) {
            float sg = axis == 0 ? sx : sy;
            if (sg < 0.05f) continue;
            GpuTexture out = gpu.acquireLayer();
            if (out == null) return null;
            temps.add(out);
            int taps = (int) Math.min(40, Math.ceil(3f * sg / step[axis]));
            resetFx(2);
            fxDirX = axis == 0 ? 1f : 0f;
            fxDirY = axis == 0 ? 0f : 1f;
            fxSigma = sg;
            fxTaps = taps;
            fxStep = step[axis];
            int[] sc = region == null ? null : toPassScissor(axis == 0 && sy >= 0.05f ? first : second);
            drawFx(out, false, cur, null, null, sc);
            cur = out;
        }
        if (region != null && expand) {
            region[0] = second[0]; region[1] = second[1]; region[2] = second[2]; region[3] = second[3];
        }
        return cur;
    }

    private GpuTexture blurDownsampled(float sx, float sy, int k, GpuTexture in, List<GpuTexture> temps, int[] region, boolean expand) {
        // 縮めた格子は両側に 1 升の縁（元の端の画素だけを縮めた升）を持つ: 升 i は元の (i − 1)·k から（M9-2G。以前は端の升〈中身と透明の
        // 混ざった平均〉を格子の外へ繰り返し、縁の近くの中身を濃くした。CPU の Blur と同じ規則）
        int sw = (gpu.viewW + k - 1) / k + 2, sh = (gpu.viewH + k - 1) / k + 2;
        float[] sg = {sx / k, sy / k};
        int[] reach = new int[2];
        float[] step = new float[2];
        int[] taps = new int[2];
        for (int axis = 0; axis < 2; axis++) {
            if (sg[axis] < 0.05f) continue;
            step[axis] = Math.max(1f, sg[axis] / 12f);
            taps[axis] = (int) Math.min(40, Math.ceil(3f * sg[axis] / step[axis]));
            reach[axis] = (int) Math.ceil(taps[axis] * step[axis]) + 2;
        }
        boolean flipY = gpu.device.caps().bottomUpFramebuffer();
        int[] g = flipY
                ? new int[]{region[0], gpu.viewH - region[3], region[2], gpu.viewH - region[1]}
                : new int[]{region[0], region[1], region[2], region[3]};
        // 矩形が画面の端に触れていれば、その側の縁の升も中身を持つ
        int[] content = {g[0] <= 0 ? 0 : g[0] / k + 1, g[1] <= 0 ? 0 : g[1] / k + 1,
                g[2] >= gpu.viewW ? sw : (g[2] + k - 1) / k + 1, g[3] >= gpu.viewH ? sh : (g[3] + k - 1) / k + 1};
        int ex = expand ? reach[0] : 1, ey = expand ? reach[1] : 1;
        int[] r2 = clampTo(new int[]{content[0] - ex, content[1] - ey, content[2] + ex, content[3] + ey}, sw, sh);
        if (r2 == null) return in;
        int[] r1 = clampTo(new int[]{r2[0], r2[1] - reach[1], r2[2], r2[3] + reach[1]}, sw, sh);
        int[] dsr = r1 == null ? null : clampTo(new int[]{r1[0] - reach[0], r1[1], r1[2] + reach[0], r1[3]}, sw, sh);
        if (dsr == null) return in;

        GpuTexture a = gpu.acquireLayer(), b = a == null ? null : gpu.acquireLayer(), c = b == null ? null : gpu.acquireLayer();
        GpuTexture out = c == null ? null : gpu.acquireLayer();
        if (out == null) { // 作れなかった: 取得済みの分を返す
            for (GpuTexture l : new GpuTexture[]{a, b, c}) if (l != null) gpu.releaseLayer(l);
            return null;
        }
        temps.add(a); temps.add(b); temps.add(c); temps.add(out);

        // API 固有のテクスチャ原点側の [0..sw, 0..sh] 領域へ縮小して描く
        float dsY0 = flipY ? gpu.viewH - sh : 0;
        float dsY1 = flipY ? gpu.viewH : sh;
        resetFx(7);
        fxDevX0 = 0; fxDevY0 = dsY0; fxDevX1 = sw; fxDevY1 = dsY1;
        fxViewW = gpu.viewW; fxViewH = gpu.viewH;
        fxK = k;
        fxOffX = 1f; fxOffY = 1f; // 縁の升の数
        layerUv(in, gpu.viewW, gpu.viewH, gpu.viewW, gpu.viewH); // 元の絵の 1 画素と、引いてよい範囲（使う範囲の全部）
        drawFx(a, false, in, null, null, flipY ? glRectToPassScissor(dsr) : toPassScissor(dsr));

        GpuTexture cur = a;
        for (int axis = 0; axis < 2; axis++) {
            if (sg[axis] < 0.05f) continue;
            GpuTexture dst = axis == 0 ? b : c;
            resetFx(2);
            fxDevX0 = 0; fxDevY0 = dsY0; fxDevX1 = sw; fxDevY1 = dsY1;
            fxViewW = gpu.viewW; fxViewH = gpu.viewH;
            layerUv(cur, gpu.viewW, gpu.viewH, sw, sh); // 縮小した絵は原点の側の sw×sh だけ
            fxDirX = axis == 0 ? 1f : 0f;
            fxDirY = axis == 0 ? 0f : 1f;
            fxSigma = sg[axis];
            fxTaps = taps[axis];
            fxStep = step[axis];
            int[] stepRect = axis == 0 && sg[1] >= 0.05f ? r1 : r2;
            drawFx(dst, false, cur, null, null, flipY ? glRectToPassScissor(stepRect) : toPassScissor(stepRect));
            cur = dst;
        }

        // 戻す範囲は縮めた範囲の内側 1 升（双一次が範囲の外を引かない。画面の端に触れる側はそのまま）。縮めた升 i は元の (i − 1)·k から
        int[] up = clampTo(new int[]{r2[0] > 0 ? r2[0] * k : 0, r2[1] > 0 ? r2[1] * k : 0,
                r2[2] < sw ? (r2[2] - 2) * k : gpu.viewW, r2[3] < sh ? (r2[3] - 2) * k : gpu.viewH}, gpu.viewW, gpu.viewH);
        if (up == null) return in;
        resetFx(8);
        // 描く先の割合を縮小した絵（原点の側の sw×sh）の割合へ: 画面の画素 x の中心は縮めた格子の (x + ½)/k + 縁 − ½（以前は
        // sw / 画面の幅で写し、幅が k で割り切れないと右の縁で最大 1/2 升ずれた）
        layerUv(cur, (float) gpu.viewW / k, (float) gpu.viewH / k, sw, sh);
        fxOffX = 1f / cur.width(); fxOffY = 1f / cur.height();
        drawFx(out, false, cur, null, null, flipY ? glRectToPassScissor(up) : toPassScissor(up));
        if (expand) {
            region[0] = up[0];
            region[1] = flipY ? gpu.viewH - up[3] : up[1];
            region[2] = up[2];
            region[3] = flipY ? gpu.viewH - up[1] : up[3];
        }
        return out;
    }

    /** 読む層の座標（{@code uTexel}・{@code uUvScale}・{@code uUvMax}）を、引く層の物理寸法から {@link #putUniforms} で決めるか（M9-2H）。 */
    private boolean autoUv;

    private void resetFx(int mode) {
        autoUv = true;
        fxDevX0 = 0; fxDevY0 = 0; fxDevX1 = gpu.viewW; fxDevY1 = gpu.viewH;
        fxViewW = gpu.viewW; fxViewH = gpu.viewH;
        fxMode = mode;
        fxOpacity = 1f;
        fxHasMatrix = 0;
        fxDirX = 0f; fxDirY = 0f; fxSigma = 0f; fxTaps = 0; fxStep = 0f;
        fxTexelX = 1f / gpu.viewW; fxTexelY = 1f / gpu.viewH;
        fxUvScaleX = 1f; fxUvScaleY = 1f; fxUvMaxX = 1f; fxUvMaxY = 1f;
        fxK = 1;
        fxOffX = 0f; fxOffY = 0f;
        fxShadowR = 0f; fxShadowG = 0f; fxShadowB = 0f; fxShadowA = 0f;
        fxMaskMode = 0; fxBlend = 0;
        fxInvA = 1f; fxInvB = 0f; fxInvC = 0f; fxInvD = 1f; fxInvE = 0f; fxInvF = 0f; fxShapeScale = 1f;
        fxClipKind = 0; fxEvenOdd = 0; fxClipN = 0; fxHasB = 0;
    }

    private void setMatrix(float[] m) {
        fxHasMatrix = m == null ? 0 : 1;
        if (m != null) System.arraycopy(m, 0, fxMat, 0, 12);
    }

    private void setShapes(GroupExtras x, boolean withBackdrop) {
        Matrix2D inv = x.pose().invert();
        fxInvA = (float) inv.a(); fxInvB = (float) inv.b(); fxInvC = (float) inv.c(); fxInvD = (float) inv.d();
        fxInvE = (float) inv.e(); fxInvF = (float) inv.f();
        fxShapeScale = (float) Math.sqrt(Math.abs(x.pose().determinant()));
        ClipShape c = x.clip();
        fxClipKind = c == null ? 0 : switch (c.kind()) {
            case INSET -> 1; case CIRCLE -> 2; case ELLIPSE -> 3; case POLYGON -> 4;
        };
        if (c != null) {
            float[] d = c.data();
            Arrays.fill(fxClipD, 0f);
            System.arraycopy(d, 0, fxClipD, 0, d.length);
            fxClipN = d.length / 4;
            fxEvenOdd = c.evenOdd() ? 1 : 0;
        }
        fxHasB = withBackdrop && x.backdropShape() != null ? 1 : 0;
        if (fxHasB != 0) {
            float[] d = x.backdropShape().data();
            System.arraycopy(d, 0, fxBD, 0, Math.min(12, d.length));
        }
    }

    /**
     * まとめた兄弟の層（{@link GpuLayerBatch}。M9-1 ⑦）: {@code src} の矩形 {@code regions[4i..4i+3]}（{@code {x0, y0, x1, y1}}）を、不透明度
     * {@code opacities[i]} で {@code dst} へ 1 つのパスで重ねる（矩形ごとに 1 つの四角形。1 つの層を {@link #endGroup} で重ねるのと同じ画素）。
     */
    void compositeBatch(GpuTexture dst, GpuTexture src, int[] regions, float[] opacities, int n) {
        gpu.endPass();
        int[] scissor = gpu.damage.limit(dst, null);
        if (n == 0 || GpuDamagePass.isEmpty(scissor)) return;
        GpuPass pass = gpu.activeFrame.beginPass(dst, LoadOp.LOAD, 0, scissor);
        resetFx(1);
        for (int i = 0; i < n; i++) {
            fxDevX0 = regions[i * 4];
            fxDevY0 = regions[i * 4 + 1];
            fxDevX1 = regions[i * 4 + 2];
            fxDevY1 = regions[i * 4 + 3];
            fxOpacity = opacities[i];
            putUniforms(src, null, null);
            pass.bind(gpu.fxBlendPipeline, new GpuBindings(GpuRenderBackend.NO_BUFFERS, fxSamplers, fxUniforms));
            pass.drawInstanced(4, 1, 0);
        }
        pass.end();
    }

    private void drawFx(GpuTexture dst, boolean blend, GpuTexture src, GpuTexture aux, GpuTexture backdrop, int[] wanted) {
        gpu.endPass();
        int[] scissor = gpu.damage.limit(dst, wanted); // 描き直す範囲の鋏（M3e-7。主の描画先と層）
        if (GpuDamagePass.isEmpty(scissor)) return; // 範囲の外: 何も描かない
        putUniforms(src, aux, backdrop);
        GpuPass pass = gpu.activeFrame.beginPass(dst, LoadOp.LOAD, 0, scissor);
        pass.bind(blend ? gpu.fxBlendPipeline : gpu.fxCopyPipeline,
                new GpuBindings(GpuRenderBackend.NO_BUFFERS, fxSamplers, fxUniforms));
        pass.drawInstanced(4, 1, 0);
        pass.end();
    }

    /**
     * 引く層 {@code t}（物理寸法 P・使う範囲 U = 今の描く先の大きさ）の座標の定数（M9-2H）: 描く先の割合 {@code gl_FragCoord / U} を
     * 物理寸法の割合へ写す倍率 U / P、1 画素の幅 1 / P、引いてよい最後の画素の中心 {@code (使う幅 - 0.5) / P}（{@code validW}×{@code validH}
     * は引く層の中身のある範囲。縮小した絵は使う範囲の一部）。
     */
    private void layerUv(GpuTexture t, float scaleW, float scaleH, int validW, int validH) {
        autoUv = false;
        int pw = t.width(), ph = t.height();
        fxTexelX = 1f / pw; fxTexelY = 1f / ph;
        fxUvScaleX = scaleW / pw; fxUvScaleY = scaleH / ph;
        fxUvMaxX = (validW - 0.5f) / pw; fxUvMaxY = (validH - 0.5f) / ph;
    }

    /** 今の効果の状態を uniform の列へ詰め、読むテクスチャを置く。 */
    private void putUniforms(GpuTexture src, GpuTexture aux, GpuTexture backdrop) {
        if (autoUv && src != null) { // 引く層は同じ使う範囲なので物理寸法も同じ（GpuWorkLayers#physical）。座標の定数は 1 組
            if ((aux != null && (aux.width() != src.width() || aux.height() != src.height()))
                    || (backdrop != null && (backdrop.width() != src.width() || backdrop.height() != src.height()))) {
                throw new IllegalStateException("1 つの効果が読む層の物理寸法が違う");
            }
            layerUv(src, gpu.viewW, gpu.viewH, gpu.viewW, gpu.viewH);
            autoUv = true; // 次の putUniforms（まとめた兄弟の矩形ごと）も引く層から決める
        }
        fxUniforms.clear();
        fxUniforms.putFloat(fxDevX0).putFloat(fxDevY0).putFloat(fxDevX1).putFloat(fxDevY1);
        fxUniforms.putFloat(fxViewW).putFloat(fxViewH);
        fxUniforms.putFloat(fxDirX).putFloat(fxDirY);
        for (int i = 0; i < 12; i++) fxUniforms.putFloat(fxMat[i]);
        fxUniforms.putFloat(fxShadowR).putFloat(fxShadowG).putFloat(fxShadowB).putFloat(fxShadowA);
        fxUniforms.putFloat(fxInvA).putFloat(fxInvB).putFloat(fxInvC).putFloat(fxInvD);
        for (int i = 0; i < 12; i++) fxUniforms.putFloat(fxBD[i]);
        for (int i = 0; i < GpuRenderBackend.MAX_CLIP_VEC * 4; i++) fxUniforms.putFloat(fxClipD[i]);
        fxUniforms.putFloat(fxTexelX).putFloat(fxTexelY);
        fxUniforms.putFloat(fxUvScaleX).putFloat(fxUvScaleY);
        fxUniforms.putFloat(fxUvMaxX).putFloat(fxUvMaxY);
        fxUniforms.putFloat(fxOffX).putFloat(fxOffY);
        fxUniforms.putFloat(fxInvE).putFloat(fxInvF);
        fxUniforms.putInt(fxMode).putFloat(fxOpacity);
        fxUniforms.putInt(fxHasMatrix).putFloat(fxSigma).putInt(fxTaps).putFloat(fxStep);
        fxUniforms.putInt(fxK).putInt(fxMaskMode).putInt(fxBlend).putFloat(fxShapeScale);
        fxUniforms.putInt(fxClipKind).putInt(fxEvenOdd).putInt(fxClipN).putInt(fxHasB);
        fxUniforms.flip();

        fxSamplers[0] = src != null ? src : gpu.dummyTex;
        fxSamplers[1] = aux != null ? aux : gpu.dummyTex;
        fxSamplers[2] = backdrop != null ? backdrop : gpu.dummyTex;
    }
}
