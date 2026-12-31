package io.github.bulixengine.core.l1_base.media.video_frames;

/**
 * OS のデコーダが返す YUV 4:2:0（NV12・I420）を不透明の ARGB へ直す（計画書 §3.8 BX-216 ②。ソフトウェアの描画器の分。GPU はシェーダ）。
 * 色の行列（BT.601・BT.709）と範囲（狭い・全て）はデコーダの出力の型から読んで渡す（決め打ちしない。BX-216 ① の知見）。面の位置と
 * 1 行の長さも渡す（Media Foundation は NV12 を 1088 行の面で、GStreamer は I420 を 4 バイトに揃えた行で返す）。
 * 16.16 の固定小数点の表を引き、色差を 2 画素で 1 回だけ読む。行の範囲で分けて並列に呼べる（表は読むだけ）。
 */
public final class YuvToArgb {

    /** 色の行列（輝度の重み Kr・Kb から係数を作る）。 */
    public enum Matrix {
        BT601(0.299, 0.114), BT709(0.2126, 0.0722);

        final double kr, kb;

        Matrix(double kr, double kb) {
            this.kr = kr;
            this.kb = kb;
        }
    }

    /**
     * 面の位置: Y の面の始まりと 1 行のバイト数、U・V の始まりと 1 行のバイト数、色差の 1 画素の間隔（NV12 は U と V が交互なので 2）。
     */
    public record Planes(int yOffset, int yStride, int uOffset, int vOffset, int cStride, int cStep) {

        /** NV12: Y の面（{@code rows} 行）の後に UV を交互に並べた面。 */
        public static Planes nv12(int stride, int rows) {
            return new Planes(0, stride, stride * rows, stride * rows + 1, stride, 2);
        }

        /** I420: Y の面（{@code rows} 行）・U の面・V の面を順に並べる（色差の 1 行は {@code cStride} バイト）。 */
        public static Planes i420(int stride, int cStride, int rows) {
            int u = stride * rows;
            return new Planes(0, stride, u, u + cStride * ((rows + 1) / 2), cStride, 1);
        }
    }

    private static final int CLAMP_OFFSET = 384;
    private final int[] yt = new int[256], rv = new int[256], gu = new int[256], gv = new int[256], bu = new int[256];
    private final byte[] clamp = new byte[1024];

    public YuvToArgb(Matrix m, boolean fullRange) {
        double ys = fullRange ? 1 : 255.0 / 219, cs = fullRange ? 1 : 255.0 / 224;
        int y0 = fullRange ? 0 : 16;
        double kg = 1 - m.kr - m.kb;
        double crR = 2 * (1 - m.kr) * cs, cbB = 2 * (1 - m.kb) * cs;
        double cbG = 2 * m.kb * (1 - m.kb) / kg * cs, crG = 2 * m.kr * (1 - m.kr) / kg * cs;
        for (int i = 0; i < 256; i++) {
            yt[i] = (int) Math.round((i - y0) * ys * 65536) + 32768; // 丸めの半分を Y に足しておく
            rv[i] = (int) Math.round(crR * (i - 128) * 65536);
            gu[i] = (int) Math.round(-cbG * (i - 128) * 65536);
            gv[i] = (int) Math.round(-crG * (i - 128) * 65536);
            bu[i] = (int) Math.round(cbB * (i - 128) * 65536);
        }
        for (int i = 0; i < clamp.length; i++) clamp[i] = (byte) Math.max(0, Math.min(255, i - CLAMP_OFFSET));
    }

    /** 絵（幅 {@code width}・高さ {@code height}）の行 {@code [y0, y1)} を {@code out}（1 行 {@code outStride} 画素）へ書く。 */
    public void convert(byte[] src, Planes p, int width, int height, int[] out, int outStride, int y0, int y1) {
        if (width <= 0 || height <= 0 || p.yStride() < width || y0 < 0 || y1 > height || y0 > y1 || outStride < width) {
            throw new IllegalArgumentException("寸法 " + width + "x" + height + " " + p + " [" + y0 + "," + y1 + ")");
        }
        int lastC = ((height - 1) >> 1) * p.cStride() + ((width - 1) >> 1) * p.cStep();
        long need = Math.max((long) p.yOffset() + (long) (height - 1) * p.yStride() + width, Math.max(p.uOffset(), p.vOffset()) + (long) lastC + 1);
        if (src.length < need || p.uOffset() < 0 || p.vOffset() < 0 || p.yOffset() < 0) {
            throw new IllegalArgumentException("YUV が短い: " + src.length + " < " + need);
        }
        if ((long) (y1 - 1) * outStride + width > out.length && y1 > y0) throw new IllegalArgumentException("出力が短い");
        final int[] yt = this.yt, rv = this.rv, gu = this.gu, gv = this.gv, bu = this.bu;
        final byte[] cl = this.clamp;
        final int step = p.cStep();
        int pairs = width & ~1;
        for (int y = y0; y < y1; y++) {
            int yRow = p.yOffset() + y * p.yStride(), c = (y >> 1) * p.cStride(), o = y * outStride;
            int uRow = p.uOffset() + c, vRow = p.vOffset() + c;
            for (int x = 0, ci = 0; x < pairs; x += 2, ci += step) {
                int u = src[uRow + ci] & 0xFF, v = src[vRow + ci] & 0xFF;
                int r = rv[v], g = gu[u] + gv[v], b = bu[u];
                int ya = yt[src[yRow + x] & 0xFF], yb = yt[src[yRow + x + 1] & 0xFF];
                out[o + x] = 0xFF000000 | (cl[((ya + r) >> 16) + CLAMP_OFFSET] & 0xFF) << 16
                        | (cl[((ya + g) >> 16) + CLAMP_OFFSET] & 0xFF) << 8 | cl[((ya + b) >> 16) + CLAMP_OFFSET] & 0xFF;
                out[o + x + 1] = 0xFF000000 | (cl[((yb + r) >> 16) + CLAMP_OFFSET] & 0xFF) << 16
                        | (cl[((yb + g) >> 16) + CLAMP_OFFSET] & 0xFF) << 8 | cl[((yb + b) >> 16) + CLAMP_OFFSET] & 0xFF;
            }
            if (pairs < width) { // 奇数の幅の最後の画素
                int ci = (pairs >> 1) * step;
                int u = src[uRow + ci] & 0xFF, v = src[vRow + ci] & 0xFF;
                int ya = yt[src[yRow + pairs] & 0xFF];
                out[o + pairs] = 0xFF000000 | (cl[((ya + rv[v]) >> 16) + CLAMP_OFFSET] & 0xFF) << 16
                        | (cl[((ya + gu[u] + gv[v]) >> 16) + CLAMP_OFFSET] & 0xFF) << 8 | cl[((ya + bu[u]) >> 16) + CLAMP_OFFSET] & 0xFF;
            }
        }
    }
}
