package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuRecordStore;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.GpuRecords;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import java.util.Arrays;

/**
 * バックエンドが受け取る角丸矩形・枠線・影・グラデーション・字形・画像を、{@link GpuRecordStore} の
 * プリミティブとして RHI 経由で GPU へ流す API 非依存ストリーム。溜めた図形のうち、後から来た不透明な画像に全て隠れるものは描かず、描く範囲を全て
 * 覆う画像は貼るだけの命令で描く（{@link #pushCover}。BX-405F）。
 */
public final class RectStream implements AutoCloseable {
    private static final float GRID_EPS = 1e-3f;
    private static final int CLIP_CAP = 1024, KEY = 20;
    private static final float[] ZERO4 = new float[4];

    /** 載せる図形の種類の既定（ビット 0〜11 の全部と {@link #COVERS}）。切り分けは描画器ごとの {@link GpuRenderBackend#rectOps(int)}。 */
    public static final int ALL_OPS = 0x1FFF;
    /** 隠れる図形を描かず、描く範囲を全て覆う画像を貼るだけにする（{@link #pushCover}）。切ると、どの図形もいつものシェーダーで描く（絵は同じ。比較の基準）。 */
    public static final int COVERS = 0x1000;

    private final OwnedResources mine = new OwnedResources();
    private final GpuRecordStore store;
    private final RectRenderer renderer;
    private final CopyRenderer copier;
    private final GpuRecords trees;
    private final int capacity, usableCapacity, deadSlot, clipCapacity;

    private final float[] clipKeys;
    private final int[] clipTable;
    private int clipHighWater;
    private int clipCount;

    private int slots;
    private int count;
    private int runStart;
    /** 描く順の図形のスロット（{@link #drain} が描く分だけを表へ書く。隠れて抜いた図形の跡を、毎フレーム書き直さない）。 */
    private int[] queue = new int[256];
    /** 溜めた図形の途中（{@code queue} のこの番号の図形の前）で描く、貼るだけの画像（無ければ -1）。 */
    private int copyAt = -1;
    private final PixelCover cover = new PixelCover();
    /** 溜めている図形が貼る画像（{@link #drain} が 1 回で描けるのは {@link ShaderPrograms#RECT_IMAGES} 枚まで）。 */
    private final GpuTexture[] images = new GpuTexture[ShaderPrograms.RECT_IMAGES];
    private int imageCount;
    private long accepted;
    private long drawCalls;
    private long copies, hidden;

    public final long[] rejects = new long[4];
    public long clipRejects;
    public long overflows;

    private final float[] trs = new float[4];
    private GpuClip[] lastClips;
    private int lastA, lastB, lastC, lastD;

    /** 既定の初期容量（図形数）。 */
    static final int DEFAULT_CAPACITY = 16384;

    /** 既定の容量で開く。作れない環境（拡張・メモリが無い）なら null を返し、図形は全て CPU の画素へ描く。ホストの文脈の中で呼ぶ。 */
    static RectStream open(GpuPipelines pipelines) {
        try {
            RectStream rects = new RectStream(pipelines, DEFAULT_CAPACITY);
            org.slf4j.LoggerFactory.getLogger(RectStream.class).info(
                    "GPU プリミティブ経路を使う（永続マップ={}, 容量={}）", rects.isPersistent(), rects.capacity());
            return rects;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    public RectStream(GpuPipelines pipelines, int requestedCapacity) {
        GpuDevice device = pipelines.device;
        // 1 プリミティブ = 128 バイト（R16F で 64 テクセル）。maxBufferBytes は R16F 基準の上限バイト数。
        int maxPrimitives = (int) Math.min(Integer.MAX_VALUE, Math.max(16L, device.maxBufferBytes() / 128L));
        this.capacity = Math.max(16, Math.min(requestedCapacity, maxPrimitives));
        this.usableCapacity = this.capacity - 1;
        this.deadSlot = this.usableCapacity;
        this.clipCapacity = Math.min(CLIP_CAP, Math.max(4, maxPrimitives));
        this.clipKeys = new float[clipCapacity * KEY];
        this.clipTable = new int[Integer.highestOneBit(clipCapacity * 2 - 1) << 1];
        try {
            this.store = mine.own(new GpuRecordStore(device, capacity, clipCapacity, capacity, capacity));
            this.renderer = new RectRenderer(pipelines);
            this.copier = new CopyRenderer(pipelines);
            this.trees = store.records;
            for (int k = 0; k < clipCapacity; k++) trees.clips.allocate();
            for (int k = 0; k < capacity; k++) {
                trees.addTransform();
                trees.addEffect(1f);
                trees.addPrimitive();
            }
            trees.setPrimitive(deadSlot, 0, GpuRecords.NONE, 0, GpuRecords.NONE, 0f, 0f, 0f, 0f, 0, 0);
            store.flush();
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    public boolean isPersistent() { return store.isPersistent(); }
    public int capacity() { return capacity; }
    public int pending() { return count - runStart + (copyAt < 0 ? 0 : 1); }
    public long accepted() { return accepted; }
    public long drawCalls() { return drawCalls; }
    /** 貼るだけの命令で描いた画像の数（{@link #pushCover}）。 */
    long copies() { return copies; }
    /** 不透明な画像に全て隠れるので描かなかった図形の数（{@link #pushCover}）。 */
    long hidden() { return hidden; }
    public int frameCount() { return count; }
    public GpuRecordStore store() { return store; }

    public void begin() {
        slots = 0;
        count = 0;
        skipPending();
        clipCount = 0;
        lastClips = null;
        Arrays.fill(clipTable, -1);
    }

    public boolean accepts(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry, GpuClip[] clips, float opacity) {
        return accepts(pose, x0, y0, x1, y1, rx, ry, clips, opacity, 1);
    }

    public boolean acceptsWithExt(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry, GpuClip[] clips, float opacity) {
        return accepts(pose, x0, y0, x1, y1, rx, ry, clips, opacity, 2);
    }

    /** 多段のグラデーション {@code g}（主のスロット＋停止点の数で決まる続きのスロット。{@link GpuRecords#gradientSlots}）を受け取れるか。 */
    public boolean acceptsGradient(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry, ShaderGradient g,
                                   GpuClip[] clips, float opacity) {
        return accepts(pose, x0, y0, x1, y1, rx, ry, clips, opacity, 1 + GpuRecords.gradientSlots(g.stopCount()));
    }

    public boolean acceptsOuterShadow(Matrix2D pose, float qx0, float qy0, float qx1, float qy1, GpuClip[] clips, float opacity) {
        return accepts(pose, qx0, qy0, qx1, qy1, ZERO4, ZERO4, clips, opacity, 2);
    }

    private boolean accepts(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry, GpuClip[] clips,
                            float opacity, int slotsNeeded) {
        if (clips != null && clips.length > 0 && (clips.length > GpuRecords.MAX_CLIPS_PER_PRIMITIVE || clipCount + clips.length > clipCapacity)) {
            rejects[3]++;
            if (clips.length <= GpuRecords.MAX_CLIPS_PER_PRIMITIVE) overflows++;
            return false;
        }
        if (slots + slotsNeeded > usableCapacity) { rejects[3]++; overflows++; return false; }
        if (!(opacity > 0f) || !pose.isFinite() || !(x1 > x0) || !(y1 > y0)) { rejects[3]++; return false; }
        if (!decompose(pose)) { rejects[0]++; return false; }
        boolean rounded = false;
        for (int i = 0; i < 4; i++) if (rx[i] > 0f || ry[i] > 0f) rounded = true;
        if (rounded && Math.abs(Math.abs(trs[3]) - trs[2]) > 1e-4f * trs[2]) { rejects[2]++; return false; }
        return true;
    }

    private boolean decompose(Matrix2D pose) {
        double a = pose.a(), b = pose.b(), c = pose.c(), d = pose.d();
        if (b == 0 && c == 0 && a > 1e-9 && d > 1e-9) {
            trs[0] = (float) pose.e();
            trs[1] = (float) pose.f();
            trs[2] = (float) a;
            trs[3] = (float) d;
            return true;
        }
        double sx = Math.hypot(a, b);
        if (!(sx > 1e-9)) return false;
        double sy = (a * d - b * c) / sx;
        double cs = a / sx, sn = b / sx;
        double tol = 1e-5 * Math.max(sx, Math.abs(sy));
        if (Math.abs(c + sn * sy) > tol || Math.abs(d - cs * sy) > tol || !(Math.abs(sy) > 1e-9)) return false;
        trs[0] = (float) pose.e();
        trs[1] = (float) pose.f();
        trs[2] = (float) sx;
        trs[3] = (float) sy;
        return true;
    }

    public boolean acceptsGlyph(int bx, int by, int w, int h, GpuClip[] clips, float opacity) {
        return accepts(Matrix2D.IDENTITY, bx, by, bx + w, by + h, ZERO4, ZERO4, clips, opacity, 1);
    }

    public void pushGlyph(int bx, int by, int w, int h, int atlasX, int atlasY, int argb, GpuClip[] clips, float opacity) {
        int k = open(Matrix2D.IDENTITY, GpuRecords.OP_GLYPH, bx, by, bx + w, by + h, argb, clips, opacity, 0f);
        trees.setPrimitiveAtlas(k, atlasX, atlasY, w, h);
    }

    public boolean acceptsPosed(Matrix2D pose, float x0, float y0, float x1, float y1, GpuClip[] clips, float opacity) {
        return accepts(pose, x0, y0, x1, y1, ZERO4, ZERO4, clips, opacity, 2);
    }

    public boolean acceptsImage(Matrix2D pose, float bx0, float by0, float bx1, float by1, float[] rx, float[] ry, GpuClip[] clips, float opacity) {
        return accepts(pose, bx0, by0, bx1, by1, rx, ry, clips, opacity, 2);
    }

    private int nextExtSlot() {
        return slots++;
    }

    public void pushGlyphStroke(int bx, int by, int w, int h, int atlasX, int atlasY, float half, int argb, GpuClip[] clips, float opacity) {
        open(Matrix2D.IDENTITY, GpuRecords.OP_GLYPH_STROKE, bx, by, bx + w, by + h, argb, clips, opacity, 0f);
        int ext = nextExtSlot();
        trees.setExtFloat(ext, 0, atlasX);
        trees.setExtFloat(ext, 1, atlasY);
        trees.setExtFloat(ext, 2, w);
        trees.setExtFloat(ext, 3, h);
        trees.setExtFloat(ext, 4, half);
    }

    public void pushGlyphTransformed(Matrix2D pose, float bx0, float by0, float bx1, float by1, int atlasX, int atlasY, int w, int h,
                                     float ox, float oy, float s, float left, float top, int argb, GpuClip[] clips, float opacity) {
        open(pose, GpuRecords.OP_GLYPH_TRANSFORMED, bx0, by0, bx1, by1, argb, clips, opacity, 0f);
        int ext = nextExtSlot();
        trees.setExtFloat(ext, 0, atlasX);
        trees.setExtFloat(ext, 1, atlasY);
        trees.setExtFloat(ext, 2, w);
        trees.setExtFloat(ext, 3, h);
        trees.setExtFloat(ext, 4, ox);
        trees.setExtFloat(ext, 5, oy);
        trees.setExtFloat(ext, 6, s);
        trees.setExtFloat(ext, 8, left);
        trees.setExtFloat(ext, 9, top);
    }

    public void pushCircleBorder(Matrix2D pose, float cx, float cy, float outerR, float innerR,
                                 float bx0, float by0, float bx1, float by1, int[] colors, GpuClip[] clips, float opacity) {
        int k = open(pose, GpuRecords.OP_CIRCLE_BORDER, bx0, by0, bx1, by1, colors[0], clips, opacity, 0f);
        trees.setPrimitiveColors(k, colors[0], colors[1], colors[2], colors[3]);
        int ext = nextExtSlot();
        trees.setExtFloat(ext, 0, cx);
        trees.setExtFloat(ext, 1, cy);
        trees.setExtFloat(ext, 2, outerR);
        trees.setExtFloat(ext, 3, innerR);
    }

    /** 画像 {@code tex} の図形を、溜めている図形と一緒に描けるか（描けなければ、積む前に {@link #drain} する）。 */
    public boolean hasRoomFor(GpuTexture tex) { return imageCount < images.length || imageSlot(tex) < imageCount; }

    /** 溜めている図形が画像 {@code tex} を貼るか（中身を書き換える前に描く）。 */
    boolean uses(GpuTexture tex) { return imageSlot(tex) < imageCount || copyAt >= 0 && copier.holds(tex); }

    /** 溜めている図形の中の {@code tex} の番号（まだ無ければ次の番号）。 */
    private int imageSlot(GpuTexture tex) {
        int i = 0;
        while (i < imageCount && images[i] != tex) i++;
        return i;
    }

    /**
     * 画像（引数は {@link #pushImage} と同じ。受け取れることは先に確かめる）を積む前に、覆う画素を見る（BX-405F）。画像が不透明（{@code opaque}）なら、
     * 欠けずに塗る画素の中に全て隠れる図形を、溜めた列の後ろから抜く（隠れない図形で止まるので、抜く数と画像の数にしか比例しない）。描く範囲（鋏
     * {@code scissor}。null は全面 {@code viewW × viewH}）を全て塗る画像は、貼るだけの命令にして積み終える（1 回の {@link #drain} に 1 枚。続く画像は
     * いつもの図形で積む）。
     *
     * @return 積み終えたか（偽なら呼び手が {@link #pushImage} で積む）
     */
    boolean pushCover(GpuTexture tex, boolean opaque, int[] scissor, int viewW, int viewH, Matrix2D pose, float bx0, float by0, float bx1, float by1,
                      float px0, float py0, float sx, float sy, float x0, float y0, float x1, float y1, float[] rx, float[] ry, int imgW, int imgH,
                      int taps, float stepX, float stepY, Tiling tiling, GpuClip[] clips, float opacity) {
        if (opacity < 1f || !cover.of(pose, bx0, by0, bx1, by1, px0, py0, sx, sy, x0, y0, x1, y1, rx, ry, imgW, imgH, stepX, stepY, tiling, clips)) return false;
        boolean spans = cover.spans(scissor, viewW, viewH);
        if (opaque) dropHidden(spans, viewW, viewH);
        if (!spans || taps != 1 || copyAt >= 0) return false;
        copyAt = count;
        copier.hold(tex, opaque, pose, bx0, by0, bx1, by1, px0, py0, sx, sy, x0, y0, x1, y1, imgW, imgH);
        slots += 2; // いつもの図形で積むフレーム（描く範囲が違う）と、後ろの図形のスロットを変えない
        accepted++;
        return true;
    }

    /** 溜めた図形を後ろから、{@link #cover} に隠れる分だけ抜く（{@code all} なら全て隠れる）。 */
    private void dropHidden(boolean all, int viewW, int viewH) {
        int before = pending();
        if (all) {
            count = runStart;
            copyAt = -1;
        } else {
            while (count > Math.max(runStart, copyAt) && cover.hides(trees, queue[count - 1], viewW, viewH)) count--; // 貼るだけの画像は描く範囲の全てを塗るので隠れない
        }
        if (pending() == 0) imageCount = 0;
        hidden += before - pending();
    }

    public void pushImage(GpuTexture tex, Matrix2D pose, float bx0, float by0, float bx1, float by1, float px0, float py0, float sx, float sy,
                          float x0, float y0, float x1, float y1, float[] rx, float[] ry, int imgW, int imgH,
                          int taps, float stepX, float stepY, Tiling tiling, GpuClip[] clips, float opacity) {
        open(pose, GpuRecords.OP_IMAGE, bx0, by0, bx1, by1, 0, clips, opacity, 0f);
        int ext = nextExtSlot();
        trees.setExtFloat(ext, 0, x0);
        trees.setExtFloat(ext, 1, y0);
        trees.setExtFloat(ext, 2, x1);
        trees.setExtFloat(ext, 3, y1);
        trees.setExtFloat(ext, 4, px0);
        trees.setExtFloat(ext, 5, py0);
        trees.setExtFloat(ext, 6, sx);
        trees.setExtFloat(ext, 7, sy);
        trees.setExtFloat(ext, 8, imgW);
        trees.setExtFloat(ext, 9, imgH);
        trees.setExtFloat(ext, 10, taps);
        int slot = imageSlot(tex);
        images[slot] = tex;
        imageCount = Math.max(imageCount, slot + 1);
        trees.setExtFloat(ext, 11, slot);
        trees.setExtFloat(ext, 12, stepX);
        trees.setExtFloat(ext, 13, stepY);
        for (int i = 0; i < 4; i++) {
            trees.setExtFloat(ext, 16 + i, rx[i]);
            trees.setExtFloat(ext, 20 + i, ry[i]);
        }
        // 敷き詰めの格子（BX-323B ②。並べない軸の間隔は 0 で、シェーダーは畳まない）
        trees.setExtFloat(ext, 24, tiling.x());
        trees.setExtFloat(ext, 25, tiling.y());
        trees.setExtFloat(ext, 26, tiling.stepX());
        trees.setExtFloat(ext, 27, tiling.stepY());
        trees.setExtFloat(ext, 28, tiling.w());
        trees.setExtFloat(ext, 29, tiling.h());
    }

    private int open(Matrix2D pose, int opcode, float x0, float y0, float x1, float y1, int argb, GpuClip[] clips, float opacity,
                     float margin) {
        int k = slots++;
        trees.setTransformMatrix(k, (float) pose.a(), (float) pose.b(), (float) pose.c(), (float) pose.d(),
                (float) pose.e(), (float) pose.f());
        int ef = GpuRecords.NONE;
        if (opacity < 1f) {
            trees.setEffect(k, opacity);
            ef = k;
        }
        trees.setPrimitive(k, opcode, k, clips == null ? 0 : clips.length, ef, x0, y0, x1 - x0, y1 - y0, argb, 0);
        trees.setPrimitiveMargin(k, margin);
        writeClips(k, clips);
        if (count == queue.length) queue = Arrays.copyOf(queue, count * 2);
        queue[count++] = k;
        accepted++;
        return k;
    }

    public void push(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry, int argb, GpuClip[] clips, float opacity) {
        int k = open(pose, GpuRecords.OP_FILL, x0, y0, x1, y1, argb, clips, opacity, 1f / Math.max((float) pose.meanScale(), 0.01f));
        trees.setPrimitiveRadiiXY(k, rx, ry);
    }

    public void pushStroke(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                           float ix0, float iy0, float ix1, float iy1, float[] irx, float[] iry, boolean innerEmpty,
                           int[] colors, float[] widths, GpuClip[] clips, float opacity) {
        int k = open(pose, GpuRecords.OP_STROKE, x0, y0, x1, y1, colors[0], clips, opacity, 1f / Math.max((float) pose.meanScale(), 0.01f));
        trees.setPrimitiveColors(k, colors[0], colors[1], colors[2], colors[3]);
        trees.setPrimitiveRadiiXY(k, rx, ry);
        trees.setPrimitiveInner(k, ix0, iy0, ix1, iy1, irx, iry, innerEmpty ? GpuRecords.FLAG_INNER_EMPTY : 0);
        trees.setPrimitiveBorderWidths(k, widths[0], widths[1], widths[2], widths[3]);
    }

    public void pushStrokeDashed(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                 float ix0, float iy0, float ix1, float iy1, float[] irx, float[] iry, boolean innerEmpty,
                                 int[] colors, float[] widths, float bx, float by, float cxm, float cym, float[] pcx, float[] pcy,
                                 float period, float dash, boolean round, float thickness, GpuClip[] clips, float opacity) {
        int k = open(pose, GpuRecords.OP_STROKE, x0, y0, x1, y1, colors[0], clips, opacity, 1f / Math.max((float) pose.meanScale(), 0.01f));
        trees.setPrimitiveColors(k, colors[0], colors[1], colors[2], colors[3]);
        trees.setPrimitiveRadiiXY(k, rx, ry);
        trees.setPrimitiveInner(k, ix0, iy0, ix1, iy1, irx, iry,
                (innerEmpty ? GpuRecords.FLAG_INNER_EMPTY : 0) | GpuRecords.FLAG_DASHED);
        trees.setPrimitiveBorderWidths(k, widths[0], widths[1], widths[2], widths[3]);
        trees.setExtDash(nextExtSlot(), bx, by, cxm, cym, pcx, pcy, period, dash, round, thickness);
    }

    public void pushGradient(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                             ShaderGradient g, float dx, float dy, GpuClip[] clips, float opacity) {
        int k = open(pose, GpuRecords.OP_GRADIENT, x0, y0, x1, y1, 0, clips, opacity, 1f / Math.max((float) pose.meanScale(), 0.01f));
        trees.setPrimitiveRadiiXY(k, rx, ry);
        int ext = nextExtSlot();
        for (int s = GpuRecords.gradientSlots(g.stopCount()); s > 1; s--) nextExtSlot(); // 停止点の続きのスロット（連続。acceptsGradient が数えた）
        Tiling t = g.tiling();
        float[] tile = gradientTiling;
        tile[0] = t.x() + dx; // 形の値と同じずれ（ShaderGradient#shifted）
        tile[1] = t.y() + dy;
        tile[2] = t.stepX();
        tile[3] = t.stepY();
        tile[4] = t.w();
        tile[5] = t.h();
        trees.setPrimitiveGradient(ext, g.kind(), g.shifted(0, dx, dy), g.shifted(1, dx, dy), g.shifted(2, dx, dy), g.g3(),
                g.repeatOrigin(), g.repeatPeriod(), tile, g.positions(), g.hints(), g.colors());
    }

    /** 敷き詰めの格子を記録へ渡す使い回しの欄（{@link #pushGradient}）。 */
    private final float[] gradientTiling = new float[6];

    public void pushOuterShadow(Matrix2D pose, float qx0, float qy0, float qx1, float qy1,
                                float sx0, float sy0, float sx1, float sy1, float[] srx, float[] sry, float sigma,
                                float[] hole, float[] hrx, float[] hry, int argb, GpuClip[] clips, float opacity) {
        open(pose, GpuRecords.OP_OUTER_SHADOW, qx0, qy0, qx1, qy1, argb, clips, opacity, 0f);
        trees.setPrimitiveShadow(nextExtSlot(), sx0, sy0, sx1, sy1, srx, sry, sigma, hole, hrx, hry);
    }

    public void pushInsetShadow(Matrix2D pose, float qx0, float qy0, float qx1, float qy1, float[] rx, float[] ry,
                                float sigma, float[] hole, float[] hrx, float[] hry, int argb, GpuClip[] clips, float opacity) {
        int k = open(pose, GpuRecords.OP_INSET_SHADOW, qx0, qy0, qx1, qy1, argb, clips, opacity, 1f);
        trees.setPrimitiveRadiiXY(k, rx, ry);
        trees.setPrimitiveShadow(nextExtSlot(), qx0, qy0, qx1, qy1, rx, ry, sigma, hole, hrx, hry);
    }

    private void writeClips(int k, GpuClip[] clips) {
        int n = clips == null ? 0 : clips.length;
        if (n > 0 && clips == lastClips) {
            trees.setPrimitiveClips(k, n, lastA, lastB, lastC, lastD);
            return;
        }
        int a = 0, b = 0, c = 0, d = 0;
        for (int i = 0; i < n; i++) {
            int id = clipSlot(clips[i]);
            switch (i) { case 0 -> a = id; case 1 -> b = id; case 2 -> c = id; default -> d = id; }
        }
        if (n > 0) { lastClips = clips; lastA = a; lastB = b; lastC = c; lastD = d; }
        trees.setPrimitiveClips(k, n, a, b, c, d);
    }

    private int clipSlot(GpuClip c) {
        Matrix2D v = c.inv();
        float[] key = clipKeys;
        float f0 = (float) v.a(), f1 = (float) v.b(), f2 = (float) v.c(), f3 = (float) v.d(), f4 = (float) v.e(), f5 = (float) v.f();
        int h = 17;
        h = h * 31 + Float.hashCode(f0); h = h * 31 + Float.hashCode(f1); h = h * 31 + Float.hashCode(f2);
        h = h * 31 + Float.hashCode(f3); h = h * 31 + Float.hashCode(f4); h = h * 31 + Float.hashCode(f5);
        h = h * 31 + Float.hashCode(c.x0()) + 7 * Float.hashCode(c.y0()) + 13 * Float.hashCode(c.x1()) + 29 * Float.hashCode(c.y1());
        h ^= h >>> 15;
        int mask = clipTable.length - 1;
        int i = h & mask;
        while (clipTable[i] >= 0) {
            int slot = clipTable[i];
            int o = slot * KEY;
            if (key[o] == f0 && key[o + 1] == f1 && key[o + 2] == f2 && key[o + 3] == f3 && key[o + 4] == f4 && key[o + 5] == f5
                    && key[o + 6] == c.scale() && key[o + 7] == c.x0() && key[o + 8] == c.y0() && key[o + 9] == c.x1() && key[o + 10] == c.y1()
                    && same(key, o + 11, c.rx()) && same(key, o + 15, c.ry())) {
                return slot;
            }
            i = (i + 1) & mask;
        }
        int slot = clipCount++;
        int o = slot * KEY;
        boolean changed = slot >= clipHighWater;
        if (changed) {
            clipHighWater = slot + 1;
        } else {
            changed = key[o] != f0 || key[o + 1] != f1 || key[o + 2] != f2 || key[o + 3] != f3 || key[o + 4] != f4 || key[o + 5] != f5
                    || key[o + 6] != c.scale() || key[o + 7] != c.x0() || key[o + 8] != c.y0() || key[o + 9] != c.x1() || key[o + 10] != c.y1()
                    || !same(key, o + 11, c.rx()) || !same(key, o + 15, c.ry());
        }
        if (changed) {
            key[o] = f0; key[o + 1] = f1; key[o + 2] = f2; key[o + 3] = f3; key[o + 4] = f4; key[o + 5] = f5;
            key[o + 6] = c.scale(); key[o + 7] = c.x0(); key[o + 8] = c.y0(); key[o + 9] = c.x1(); key[o + 10] = c.y1();
            for (int j = 0; j < 4; j++) { key[o + 11 + j] = c.rx()[j]; key[o + 15 + j] = c.ry()[j]; }
        }
        clipTable[i] = slot;
        trees.setClip(slot, v.a(), v.b(), v.c(), v.d(), v.e(), v.f(), c.scale(), c.x0(), c.y0(), c.x1(), c.y1(), c.rx(), c.ry());
        return slot;
    }

    /** 溜めてまだ吐いていない矩形を吐かずに捨てる（枠はフレームの頭の {@link #begin} まで使わない）。 */
    public void skipPending() {
        runStart = count;
        imageCount = 0;
        copyAt = -1;
    }

    private static boolean same(float[] key, int o, float[] r) {
        return key[o] == r[0] && key[o + 1] == r[1] && key[o + 2] == r[2] && key[o + 3] == r[3];
    }

    /**
     * 溜めた図形を開いている {@link GpuPass} へ 1 回のインスタンス描画で吐く（使わない画像の番号には {@code none} を結ぶ）。貼るだけの画像があれば、その前と
     * 後ろに分ける。
     */
    public void drain(GpuPass pass, GpuTexture atlasTex, GpuTexture none, int viewW, int viewH) {
        if (pending() == 0) return;
        for (int i = runStart; i < count; i++) trees.order.putInt(i, 0, queue[i]);
        store.flush();
        int from = runStart;
        if (copyAt >= 0) {
            draw(pass, atlasTex, none, from, copyAt, viewW, viewH);
            copier.draw(pass, viewW, viewH);
            copies++;
            drawCalls++;
            from = copyAt;
        }
        draw(pass, atlasTex, none, from, count, viewW, viewH);
        skipPending();
    }

    private void draw(GpuPass pass, GpuTexture atlasTex, GpuTexture none, int from, int to, int viewW, int viewH) {
        if (to <= from) return;
        renderer.draw(pass, store, atlasTex, images, imageCount, none, from, to - from, viewW, viewH);
        drawCalls++;
    }

    public long changedWrites() {
        return trees.primitives.changedWrites() + trees.transforms.changedWrites() + trees.effects.changedWrites();
    }

    public long uploadedBytes() {
        return trees.primitives.uploadedBytes() + trees.transforms.uploadedBytes() + trees.effects.uploadedBytes();
    }

    @Override
    public void close() {
        mine.close();
    }
}
