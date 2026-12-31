package io.github.bulixengine.core.l1_base.primitives.gpu_buffers;

/**
 * GPU の描画器（{@code RectStream}）が図形ごとに書き、矩形のシェーダーが読む記録の表（変換・クリップ・効果・図形と描画順の 5 本）。
 * 各表は {@link PersistentVramBuffer}（固定長レコードの SSBO 領域）で、レコードの配置は下の定数で固定。
 *
 * <p><b>平坦な転送</b>（計画書 §1.13 決定 BL。BX-280）: 記録は図形ごとの今のフレームの姿勢・不透明度をそのまま持ち、親・補間・スクロールの表を持たない。
 * 階層と今の姿勢は CPU の property tree（{@code core.l4_paint.scene_building.scroll_and_motion.PropertyTrees}）が解き、ここへは解いた結果だけが流れる。以前はこの型が
 * {@code PropertyTrees} という名で、シェーダーが時刻から補間する変換・不透明度の動き・スクロール量の表・曲線の表を持っていたが、本番の書き手は無かった。</p>
 *
 * <pre>
 * Transform (32 B)  0 a b c d e f (6 f)。局所 → デバイス画素の 2x3 行列 [a c e; b d f]
 * Clip      (64 B)  0 inv a b c d (4 f) | 16 inv e f (2 f) | 24 scale f | 32 rect x0 y0 x1 y1 (4 f) | 48 rx (4 half) | 56 ry (4 half)
 *                   inv = デバイス画素 → 持ち主の空間の逆行列。1 つのプリミティブが最大 {@link #MAX_CLIPS_PER_PRIMITIVE} 個を重ねて持つ
 * Effect    (16 B)  0 opacity f
 * Primitive (128 B) 0 opcode | 4 transformId | 8 clipId | 12 effectId | 16 x y w h (4 f)
 *                   32 rx (4 half) | 40 ry (4 half) | 48 inner x0 y0 x1 y1 (4 f) | 64 irx (4 half) | 72 iry (4 half)
 *                   80 widths t r b l (4 half) | 88 color0..3 ARGB (4 i) | 104 flags | 108 margin f（描く範囲の余白。形の外へ足す） | 112 atlasUv (4 u16)
 *                   120 clipIds (4 u16。clipId 欄 = 個数)
 *                   opcode 3/4（影）・5（グラデーション）は<b>直後のスロット</b>（続きスロット。描画順の表には載せない）に追加データを置く:
 *                   3/4: float 0..3 = 影の形の矩形、4..7 = 抜き穴の矩形、8 = σ、整数 9 bit0 = 穴あり、
 *                        10..13 / 14..17 = 影の形の rx / ry、18..21 / 22..25 = 穴の rx / ry（ぼかしの縁で半精度の誤差が見えるので float）
 *                   2（枠線）の flags bit1 = 破線: 続きスロットの float 0..3 = (bx, by, cxm, cym)、4..7 = pcx、8..11 = pcy、12..15 = (周期, 破線の長さ, 丸、太さ)
 *                   6（字形）: 主スロットの uv 欄 = アトラス上の (x, y, 幅, 高さ)、矩形 = デバイス画素の左上と大きさ（姿勢は恒等）
 *                   7（画像）: float 0..3 = 形の矩形、4..7 = (画像の左上 x,y, 局所 1 単位あたりの画素 sx,sy)、8..11 = (幅, 高さ, taps〈0 は最も近い画素〉, 0)、12..13 = 標本の間隔、16..19 / 20..23 = 形の rx / ry、
 *                        24..29 = 敷き詰めの格子（最初のタイルの左上 x,y・間隔 x,y・タイルの幅,高さ。間隔 0 の軸は畳まない。BX-323B ②）
 *                   8（円の枠）: float 0..3 = (中心 x, y, 外半径, 内半径)、色 0..3 = 上右下左
 *                   9（変形した字形）: float 0..3 = アトラス上の (x,y,w,h)、4..7 = (ox, oy, s, 0)、8..11 = (left, top, 0, 0)
 *                   10（字形の縁取り）: float 0..3 = アトラス上の (x,y,w,h)、4 = 帯の幅の半分
 *                   5: float 0..3 = gradA、4..7 = gradB、8..11 = 色 0（RGBA）、12..15 = 色 1、16 = 繰り返しの原点、17 = 周期
 *                   opcode: 1 = 角丸矩形の塗り（color0）、2 = 角丸の枠線（color0..3 = 上右下左、inner = 内側の矩形、flags bit0 = 内側なし）
 * </pre>
 */
public final class GpuRecords {
    /** 図形が変換・効果を持たない印。 */
    public static final int NONE = -1;

    public static final int TRANSFORM_STRIDE = 32;
    public static final int CLIP_STRIDE = 64;
    public static final int EFFECT_STRIDE = 16;
    public static final int PRIMITIVE_STRIDE = 128;

    // Clip
    static final int C_INV = 0, C_INV_T = 16, C_SCALE = 24, C_RECT = 32, C_RX = 48, C_RY = 56;
    public static final int MAX_CLIPS_PER_PRIMITIVE = 4;
    // Primitive
    static final int P_OPCODE = 0, P_TRANSFORM = 4, P_CLIP = 8, P_EFFECT = 12, P_RECT = 16, P_RX = 32, P_RY = 40, P_INNER = 48,
            P_IRX = 64, P_IRY = 72, P_WIDTHS = 80, P_COLOR = 88, P_FLAGS = 104, P_MARGIN = 108, P_UV = 112, P_CLIPS = 120;
    /** 枠線（opcode 2）のフラグ: 内側が無い／破線（続きスロットに破線のデータ）。 */
    public static final int FLAG_INNER_EMPTY = 1, FLAG_DASHED = 2;
    /** プリミティブの opcode。 */
    public static final int OP_FILL = 1, OP_STROKE = 2, OP_OUTER_SHADOW = 3, OP_INSET_SHADOW = 4, OP_GRADIENT = 5,
            OP_GLYPH = 6, OP_IMAGE = 7, OP_CIRCLE_BORDER = 8, OP_GLYPH_TRANSFORMED = 9, OP_GLYPH_STROKE = 10;

    public final PersistentVramBuffer transforms;
    public final PersistentVramBuffer clips;
    public final PersistentVramBuffer effects;
    public final PersistentVramBuffer primitives;
    /** 描画順: {@code order[i]} = i 番目に描くプリミティブのスロット（4 B / 要素）。 */
    public final PersistentVramBuffer order;

    /**
     * RHI の {@link io.github.bulixengine.platform.gpu.GpuBuffer} を使って 5 本の表を作る。
     * 引数には必要なバイト長が渡る（transforms, clips, effects, primitives, order の順）。
     */
    public GpuRecords(int transformCap, int clipCap, int effectCap, int primitiveCap,
                      java.util.function.LongFunction<io.github.bulixengine.platform.gpu.GpuBuffer> buffers) {
        this.transforms = new PersistentVramBuffer(TRANSFORM_STRIDE, transformCap, buffers.apply((long) TRANSFORM_STRIDE * transformCap));
        this.clips = new PersistentVramBuffer(CLIP_STRIDE, clipCap, buffers.apply((long) CLIP_STRIDE * clipCap));
        this.effects = new PersistentVramBuffer(EFFECT_STRIDE, effectCap, buffers.apply((long) EFFECT_STRIDE * effectCap));
        this.primitives = new PersistentVramBuffer(PRIMITIVE_STRIDE, primitiveCap, buffers.apply((long) PRIMITIVE_STRIDE * primitiveCap));
        this.order = new PersistentVramBuffer(4, primitiveCap, buffers.apply(4L * primitiveCap));
        for (int i = 0; i < primitiveCap; i++) order.allocate();
    }

    /** 全バッファが同じ {@code device} を共有する（GL を使わない用途・テスト向け）。 */
    public GpuRecords(int transformCap, int clipCap, int effectCap, int primitiveCap, PersistentVramBuffer.Device device) {
        this(transformCap, clipCap, effectCap, primitiveCap, () -> device);
    }

    /**
     * バッファごとに別の {@link PersistentVramBuffer.Device}（= GPU 側の別バッファ）を作る。{@code devices} は
     * transforms, clips, effects, primitives, order の順に 1 回ずつ呼ばれる。
     */
    public GpuRecords(int transformCap, int clipCap, int effectCap, int primitiveCap,
                      java.util.function.Supplier<PersistentVramBuffer.Device> devices) {
        this.transforms = new PersistentVramBuffer(TRANSFORM_STRIDE, transformCap, devices.get());
        this.clips = new PersistentVramBuffer(CLIP_STRIDE, clipCap, devices.get());
        this.effects = new PersistentVramBuffer(EFFECT_STRIDE, effectCap, devices.get());
        this.primitives = new PersistentVramBuffer(PRIMITIVE_STRIDE, primitiveCap, devices.get());
        this.order = new PersistentVramBuffer(4, primitiveCap, devices.get());
        for (int i = 0; i < primitiveCap; i++) order.allocate();
    }

    // ---- Transform ----------------------------------------------------------------------------

    /** 恒等の姿勢のスロットを作る（表が満ちていれば -1）。 */
    public int addTransform() {
        int s = transforms.allocate();
        if (s >= 0) setTransformMatrix(s, 1f, 0f, 0f, 1f, 0f, 0f);
        return s;
    }

    /** 姿勢を 2x3 行列 {@code [a c e; b d f]}（局所 → デバイス画素）で書く。シェーダーはこの行列をそのまま使う。 */
    public void setTransformMatrix(int slot, float a, float b, float c, float d, float e, float f) {
        transforms.putFloat(slot, 0, a);
        transforms.putFloat(slot, 4, b);
        transforms.putFloat(slot, 8, c);
        transforms.putFloat(slot, 12, d);
        transforms.putFloat(slot, 16, e);
        transforms.putFloat(slot, 20, f);
    }

    /** スロットの姿勢の行列の要素（{@link #setTransformMatrix} の {@code a}〜{@code f} の順）。 */
    public float transform(int slot, int element) { return transforms.getFloat(slot, 4 * element); }

    // ---- Clip ---------------------------------------------------------------------------------

    /** クリップを 1 つ書く。{@code inv*} はデバイス画素 → 持ち主の空間、{@code scale} は持ち主の 1 単位が何画素か。 */
    public void setClip(int s, double a, double b, double c, double d, double e, double f, float scale,
                        float x0, float y0, float x1, float y1, float[] rx, float[] ry) {
        clips.putFloat(s, C_INV, (float) a);
        clips.putFloat(s, C_INV + 4, (float) b);
        clips.putFloat(s, C_INV + 8, (float) c);
        clips.putFloat(s, C_INV + 12, (float) d);
        clips.putFloat(s, C_INV_T, (float) e);
        clips.putFloat(s, C_INV_T + 4, (float) f);
        clips.putFloat(s, C_SCALE, scale);
        clips.putFloat(s, C_RECT, x0);
        clips.putFloat(s, C_RECT + 4, y0);
        clips.putFloat(s, C_RECT + 8, x1);
        clips.putFloat(s, C_RECT + 12, y1);
        for (int i = 0; i < 4; i++) {
            clips.putHalf(s, C_RX + 2 * i, rx[i]);
            clips.putHalf(s, C_RY + 2 * i, ry[i]);
        }
    }

    /** プリミティブに重ねるクリップ（0〜4 個）。ID は 16 ビット。 */
    public void setPrimitiveClips(int s, int count, int id0, int id1, int id2, int id3) {
        primitives.putInt(s, P_CLIP, count);
        primitives.putShort(s, P_CLIPS, id0);
        primitives.putShort(s, P_CLIPS + 2, id1);
        primitives.putShort(s, P_CLIPS + 4, id2);
        primitives.putShort(s, P_CLIPS + 6, id3);
    }

    // ---- Effect -------------------------------------------------------------------------------

    /** 不透明度 {@code opacity} の効果のスロットを作る（表が満ちていれば -1）。 */
    public int addEffect(float opacity) {
        int s = effects.allocate();
        if (s >= 0) setEffect(s, opacity);
        return s;
    }

    public void setEffect(int s, float opacity) {
        effects.putFloat(s, 0, opacity);
    }

    // ---- Primitive ----------------------------------------------------------------------------

    public int addPrimitive() {
        int s = primitives.allocate();
        if (s >= 0) {
            primitives.putInt(s, P_TRANSFORM, NONE);
            primitives.putInt(s, P_CLIP, NONE);
            primitives.putInt(s, P_EFFECT, NONE);
        }
        return s;
    }

    public void setPrimitive(int s, int opcode, int transformId, int clipId, int effectId,
                             float x, float y, float w, float h, int fillArgb, int borderArgb) {
        primitives.putInt(s, P_OPCODE, opcode);
        primitives.putInt(s, P_TRANSFORM, transformId);
        primitives.putInt(s, P_CLIP, clipId);
        primitives.putInt(s, P_EFFECT, effectId);
        primitives.putFloat(s, P_RECT, x);
        primitives.putFloat(s, P_RECT + 4, y);
        primitives.putFloat(s, P_RECT + 8, w);
        primitives.putFloat(s, P_RECT + 12, h);
        primitives.putInt(s, P_COLOR, fillArgb);
        primitives.putInt(s, P_COLOR + 4, borderArgb);
    }

    /** 図形の形の矩形（局所）の辺（0〜3 = 左・上・右・下）。画像は続きのスロットの形の矩形、ほかは図形の矩形（縁の余白を足す前）。 */
    public float shape(int s, int edge) {
        if (primitives.getInt(s, P_OPCODE) == OP_IMAGE) return primitives.getFloat(s + 1, 4 * edge);
        float from = primitives.getFloat(s, P_RECT + 4 * (edge & 1));
        return edge < 2 ? from : from + primitives.getFloat(s, P_RECT + 4 * edge);
    }

    /** 楕円の角（左上・右上・右下・左下）。 */
    public void setPrimitiveRadiiXY(int s, float[] rx, float[] ry) {
        for (int i = 0; i < 4; i++) {
            primitives.putHalf(s, P_RX + 2 * i, rx[i]);
            primitives.putHalf(s, P_RY + 2 * i, ry[i]);
        }
    }

    /** 枠線: 内側の矩形・その角・フラグ（{@link #FLAG_INNER_EMPTY} | {@link #FLAG_DASHED}）。色は {@link #setPrimitiveColors}、幅は {@link #setPrimitiveBorderWidths}。 */
    public void setPrimitiveInner(int s, float x0, float y0, float x1, float y1, float[] irx, float[] iry, int flags) {
        primitives.putFloat(s, P_INNER, x0);
        primitives.putFloat(s, P_INNER + 4, y0);
        primitives.putFloat(s, P_INNER + 8, x1);
        primitives.putFloat(s, P_INNER + 12, y1);
        for (int i = 0; i < 4; i++) {
            primitives.putHalf(s, P_IRX + 2 * i, irx[i]);
            primitives.putHalf(s, P_IRY + 2 * i, iry[i]);
        }
        primitives.putInt(s, P_FLAGS, flags);
    }

    /** 4 色（塗りは color0 だけ。枠線は上・右・下・左）。 */
    public void setPrimitiveColors(int s, int c0, int c1, int c2, int c3) {
        primitives.putInt(s, P_COLOR, c0);
        primitives.putInt(s, P_COLOR + 4, c1);
        primitives.putInt(s, P_COLOR + 8, c2);
        primitives.putInt(s, P_COLOR + 12, c3);
    }

    public void setPrimitiveBorderWidths(int s, float t, float r, float b, float l) {
        primitives.putHalf(s, P_WIDTHS, t);
        primitives.putHalf(s, P_WIDTHS + 2, r);
        primitives.putHalf(s, P_WIDTHS + 4, b);
        primitives.putHalf(s, P_WIDTHS + 6, l);
    }

    /** 続きスロット {@code ext} に影のデータを書く（opcode 3 = 外側、4 = 内側）。{@code hole} は {x0,y0,x1,y1}、無ければ null。 */
    public void setPrimitiveShadow(int ext, float sx0, float sy0, float sx1, float sy1, float[] srx, float[] sry,
                                   float sigma, float[] hole, float[] hrx, float[] hry) {
        primitives.putFloat(ext, 0, sx0);
        primitives.putFloat(ext, 4, sy0);
        primitives.putFloat(ext, 8, sx1);
        primitives.putFloat(ext, 12, sy1);
        for (int i = 0; i < 4; i++) {
            primitives.putFloat(ext, 40 + 4 * i, srx[i]);
            primitives.putFloat(ext, 56 + 4 * i, sry[i]);
        }
        primitives.putFloat(ext, 32, sigma);
        boolean has = hole != null;
        primitives.putInt(ext, 36, has ? 1 : 0);
        primitives.putFloat(ext, 16, has ? hole[0] : 0f);
        primitives.putFloat(ext, 20, has ? hole[1] : 0f);
        primitives.putFloat(ext, 24, has ? hole[2] : 0f);
        primitives.putFloat(ext, 28, has ? hole[3] : 0f);
        for (int i = 0; i < 4; i++) {
            primitives.putFloat(ext, 72 + 4 * i, has ? hrx[i] : 0f);
            primitives.putFloat(ext, 88 + 4 * i, has ? hry[i] : 0f);
        }
    }

    /**
     * 多段のグラデーションの続きスロットの float の数の頭（形の値・繰り返し・停止点の数・敷き詰めの格子 6 つ）。停止点 1 つは
     * {@link #GRADIENT_STOP_FLOATS}。
     */
    public static final int GRADIENT_HEAD_FLOATS = 14;
    /** 停止点 1 つの float の数（位置・その停止点から始まる区間のヒントの指数・非乗算の RGBA）。 */
    public static final int GRADIENT_STOP_FLOATS = 6;

    /** 停止点 {@code stops} 個の多段のグラデーションが使う続きスロットの数。 */
    public static int gradientSlots(int stops) {
        int floats = GRADIENT_HEAD_FLOATS + GRADIENT_STOP_FLOATS * stops;
        return (floats + PRIMITIVE_STRIDE / 4 - 1) / (PRIMITIVE_STRIDE / 4);
    }

    /**
     * 続く {@link #gradientSlots} 個のスロット（{@code ext} から連続）に多段のグラデーションを書く（opcode 5。BX-323B ②）。頭は形の値
     * {@code g0..g2}・種類・{@code g3}・繰り返しの始まりと周期・停止点の数・敷き詰めの格子（{@code tiling}: 最初のタイルの左上 x・y、並びの
     * 間隔 x・y〈0 はその軸に並べない〉、タイルの幅・高さ）、停止点ごとに位置・区間のヒントの指数・非乗算の RGBA。シェーダーは続きの float を
     * 通しの番号で読む（{@code extF(i)}）。
     */
    public void setPrimitiveGradient(int ext, int kind, float g0, float g1, float g2, float g3, float repeatOrigin, float repeatPeriod,
                                     float[] tiling, float[] positions, float[] hints, int[] colors) {
        int n = positions.length;
        putExt(ext, 0, g0);
        putExt(ext, 1, g1);
        putExt(ext, 2, g2);
        putExt(ext, 3, kind);
        putExt(ext, 4, g3);
        putExt(ext, 5, repeatOrigin);
        putExt(ext, 6, repeatPeriod);
        putExt(ext, 7, n);
        for (int j = 0; j < 6; j++) putExt(ext, 8 + j, tiling[j]);
        for (int j = 0; j < n; j++) {
            int at = GRADIENT_HEAD_FLOATS + GRADIENT_STOP_FLOATS * j, argb = colors[j];
            putExt(ext, at, positions[j]);
            putExt(ext, at + 1, j + 1 < n ? hints[j] : 1f);
            putExt(ext, at + 2, ((argb >> 16) & 0xFF) / 255f);
            putExt(ext, at + 3, ((argb >> 8) & 0xFF) / 255f);
            putExt(ext, at + 4, (argb & 0xFF) / 255f);
            putExt(ext, at + 5, ((argb >>> 24) & 0xFF) / 255f);
        }
    }

    /** 続きスロット {@code ext} から通しの float の番号 {@code index} へ書く（スロットを跨ぐ）。 */
    private void putExt(int ext, int index, float v) {
        int perSlot = PRIMITIVE_STRIDE / 4;
        primitives.putFloat(ext + index / perSlot, 4 * (index % perSlot), v);
    }

    /** 続きスロット {@code ext} の float 欄 {@code index}（0 起点）へ書く。字形・画像・円の枠の追加データ用。 */
    public void setExtFloat(int ext, int index, float v) {
        primitives.putFloat(ext, 4 * index, v);
    }


    /** 描く範囲（四角形）を形の矩形から外へ広げる量（局所の単位）。 */
    public void setPrimitiveMargin(int s, float margin) {
        primitives.putFloat(s, P_MARGIN, margin);
    }


    /** 破線の枠線の追加データ（続きスロット {@code ext}）。 */
    public void setExtDash(int ext, float bx, float by, float cxm, float cym, float[] pcx, float[] pcy,
                           float period, float dash, boolean round, float thickness) {
        setExtFloat(ext, 0, bx);
        setExtFloat(ext, 1, by);
        setExtFloat(ext, 2, cxm);
        setExtFloat(ext, 3, cym);
        for (int i = 0; i < 4; i++) {
            setExtFloat(ext, 4 + i, pcx[i]);
            setExtFloat(ext, 8 + i, pcy[i]);
        }
        setExtFloat(ext, 12, period);
        setExtFloat(ext, 13, dash);
        setExtFloat(ext, 14, round ? 1f : 0f);
        setExtFloat(ext, 15, thickness);
    }


    public void setPrimitiveAtlas(int s, int u0, int v0, int u1, int v1) {
        primitives.putShort(s, P_UV, u0);
        primitives.putShort(s, P_UV + 2, v0);
        primitives.putShort(s, P_UV + 4, u1);
        primitives.putShort(s, P_UV + 6, v1);
    }

    /** 5 本の表の汚れた範囲をまとめて送る。送ったバイト数の合計。 */
    public int flush() {
        return transforms.flush() + clips.flush() + effects.flush() + primitives.flush() + order.flush();
    }
}
