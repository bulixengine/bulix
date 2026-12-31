package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.gpu.GpuFrame;


/**
 * GL のパスの鋏（BX-276。計画書 §3.5b）: 鋏は互いに重ならない矩形の列（{@link GpuFrame#beginPass}）で、消すパスは矩形ごとに消し、描く命令は矩形ごとに
 * 鋏を替えて繰り返す（{@link #repeats}・{@link #apply}）。矩形が 1 つなら開いたときの鋏のまま 1 回描く。座標は左上原点で、GL の下端原点へ写す。
 * パスごとに使い回し、描画スレッドだけが触る。
 */
final class GlScissor {
    private final GlApi gl;
    private final GlSlotZero zero;
    private final int[] rects = new int[4 * GpuFrame.MAX_SCISSOR_RECTS];
    private int count;

    GlScissor(GlApi gl, GlSlotZero zero) {
        this.gl = gl;
        this.zero = zero;
    }

    /** 描画先 {@code w}×{@code h} へのパスの鋏 {@code scissor}（null = 全面）を確かめて持つ（{@link GpuFrame#scissorRects}）。 */
    void set(int[] scissor, int w, int h) {
        if (scissor == null) {
            rects[0] = 0;
            rects[1] = 0;
            rects[2] = w;
            rects[3] = h;
            count = 1;
        } else {
            count = GpuFrame.scissorRects(scissor, w, h);
            System.arraycopy(scissor, 0, rects, 0, 4 * count);
        }
    }

    /** 鋏の矩形ごとに色（{@code depth} なら深度も）を消す。{@code clearArgb} は事前乗算の ARGB。 */
    void clear(int clearArgb, boolean depth, float clearDepth) {
        zero.scissorTest(true);
        zero.colorMask(true, true, true, true);
        gl.glClearColor(((clearArgb >> 16) & 0xFF) / 255f, ((clearArgb >> 8) & 0xFF) / 255f,
                (clearArgb & 0xFF) / 255f, ((clearArgb >>> 24) & 0xFF) / 255f);
        if (depth) {
            gl.glDepthMask(true);
            gl.glClearDepth(clearDepth);
        }
        for (int k = 0; k < count; k++) {
            scissor(k);
            gl.glClear(depth ? GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT : GL_COLOR_BUFFER_BIT);
        }
    }

    /** 描く命令を繰り返す回数（矩形の数）。 */
    int repeats() { return count; }

    /** パスを開くときの鋏（最初の矩形）。 */
    void open() {
        zero.scissorTest(true);
        scissor(0);
    }

    /** {@code k} 回目の描く命令の前に鋏を {@code k} 番目の矩形にする（矩形が 1 つなら開いたときのままで何もしない）。 */
    void apply(int k) {
        if (count > 1) scissor(k);
    }

    private void scissor(int k) {
        int o = 4 * k;
        zero.scissor(rects[o], rects[o + 1], rects[o + 2], rects[o + 3]); // 描画先の行は上から（BX-313G）
    }
}
