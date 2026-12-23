package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

/**
 * フレームの間の、呼び出し元の GL の状態の退避と復元（計画書 §3.8 M6c ③ で {@link GlDevice} のフレームから分けた）。
 * {@link #capture} がフレームの始まりに FBO・ビューポート・鋏・テクスチャ・プログラム・頂点の配列・バッファ・混ぜ方・深度・
 * カリング・消す色・色の書き込み・画素の転送を覚え、{@link #restore} がフレームの終わりに戻す（ホストのコンテキストに相乗りしても
 * 壊さない）。テクスチャのユニットは触ったものだけを覚えて戻す。
 *
 * <p>コンテキストを装置だけが使うとき（{@code exclusive}）は、前のフレームの終わりで覚えた値へ戻してあるので、2 回目からは
 * 問い合わせない（{@code glGet*} はドライバとの往復で、短いフレームの CPU 時間の半分近くになる）。</p>
 */
final class GlHostState {
    private static final int UNITS = 32;

    private final GlApi gl;
    private int prevFbo;
    private int prevReadFbo;
    private int prevDrawFbo;
    private final int[] prevViewport = new int[4];
    private boolean prevScissorTest;
    private final int[] prevScissor = new int[4];
    private int prevTex;
    private int prevAlign;
    private int prevPackAlign;
    private int prevUnpackRow;
    private int prevPackRow;
    private final float[] prevClear = new float[4];
    private final boolean[] prevMask = new boolean[4];
    private int prevProgram;
    private int prevVao;
    private int prevArrayBuf;
    private int prevElementBuf;
    private int prevUniformBuf;
    private int prevUniformBuf0;
    private boolean prevBlend;
    private final int[] prevBlendFunc = new int[4];
    private boolean prevDepthTest;
    private boolean prevDepthMask;
    private int prevDepthFunc;
    private final float[] prevDepthClear = new float[1];
    private boolean prevCullFace;
    private int prevCullMode;
    private int prevFrontFace;
    private int prevActiveTexture;
    private final int[] prevUnitTex = new int[UNITS];
    private final int[] prevUnitBufTex = new int[UNITS];
    private int touched2dMask;
    private int touchedBufMask;
    private boolean saved;
    private int known2dMask, knownBufMask;

    GlHostState(GlApi gl) {
        this.gl = gl;
    }

    /** フレームの始まり: 呼び出し元の状態を覚え（{@code exclusive} で覚えてあれば問い合わせない）、画素の転送を詰めた形にする。 */
    void capture(boolean exclusive) {
        touched2dMask = 0;
        touchedBufMask = 0;
        if (!exclusive || !saved) {
            known2dMask = 0;
            knownBufMask = 0;
            saved = true;
            prevFbo = gl.glGetInteger(GL_FRAMEBUFFER_BINDING);
            prevReadFbo = gl.glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            prevDrawFbo = gl.glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            gl.glGetIntegerv(GL_VIEWPORT, prevViewport);
            prevScissorTest = gl.glIsEnabled(GL_SCISSOR_TEST);
            gl.glGetIntegerv(GL_SCISSOR_BOX, prevScissor);
            prevTex = gl.glGetInteger(GL_TEXTURE_BINDING_2D);
            prevAlign = gl.glGetInteger(GL_UNPACK_ALIGNMENT);
            prevPackAlign = gl.glGetInteger(GL_PACK_ALIGNMENT);
            prevUnpackRow = gl.glGetInteger(GL_UNPACK_ROW_LENGTH);
            prevPackRow = gl.glGetInteger(GL_PACK_ROW_LENGTH);
            gl.glGetFloatv(GL_COLOR_CLEAR_VALUE, prevClear);
            gl.glGetBooleanv(GL_COLOR_WRITEMASK, prevMask);
            prevProgram = gl.glGetInteger(GL_CURRENT_PROGRAM);
            prevVao = gl.glGetInteger(GL_VERTEX_ARRAY_BINDING);
            prevArrayBuf = gl.glGetInteger(GL_ARRAY_BUFFER_BINDING);
            prevElementBuf = gl.glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING);
            prevUniformBuf = gl.glGetInteger(GL_UNIFORM_BUFFER_BINDING);
            prevUniformBuf0 = gl.glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0);
            prevBlend = gl.glIsEnabled(GL_BLEND);
            prevBlendFunc[0] = gl.glGetInteger(GL_BLEND_SRC_RGB);
            prevBlendFunc[1] = gl.glGetInteger(GL_BLEND_DST_RGB);
            prevBlendFunc[2] = gl.glGetInteger(GL_BLEND_SRC_ALPHA);
            prevBlendFunc[3] = gl.glGetInteger(GL_BLEND_DST_ALPHA);
            prevDepthTest = gl.glIsEnabled(GL_DEPTH_TEST);
            prevDepthMask = gl.glGetBoolean(GL_DEPTH_WRITEMASK);
            prevDepthFunc = gl.glGetInteger(GL_DEPTH_FUNC);
            gl.glGetFloatv(GL_DEPTH_CLEAR_VALUE, prevDepthClear);
            prevCullFace = gl.glIsEnabled(GL_CULL_FACE);
            prevCullMode = gl.glGetInteger(GL_CULL_FACE_MODE);
            prevFrontFace = gl.glGetInteger(GL_FRONT_FACE);
            prevActiveTexture = gl.glGetInteger(GL_ACTIVE_TEXTURE);
        }
        gl.glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        gl.glPixelStorei(GL_PACK_ALIGNMENT, 1);
        gl.glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        gl.glPixelStorei(GL_PACK_ROW_LENGTH, 0);
    }

    /** 呼び出し元の今のテクスチャのユニット。 */
    int activeTexture() {
        return prevActiveTexture;
    }

    /** 2D のテクスチャのユニット {@code unit} を、このフレームで初めて触る前に覚える。 */
    void saveUnit2D(int unit, boolean exclusive) {
        if (unit >= UNITS) return;
        int bit = 1 << unit;
        if ((touched2dMask & bit) != 0) return;
        touched2dMask |= bit;
        if (exclusive && (known2dMask & bit) != 0) return; // 前に退避した値が今も正しい
        known2dMask |= bit;
        gl.glActiveTexture(GL_TEXTURE0 + unit);
        prevUnitTex[unit] = gl.glGetInteger(GL_TEXTURE_BINDING_2D);
    }

    /** バッファのテクスチャのユニット {@code unit} を、このフレームで初めて触る前に覚える。 */
    void saveUnitBuf(int unit, boolean exclusive) {
        if (unit >= UNITS) return;
        int bit = 1 << unit;
        if ((touchedBufMask & bit) != 0) return;
        touchedBufMask |= bit;
        if (exclusive && (knownBufMask & bit) != 0) return;
        knownBufMask |= bit;
        gl.glActiveTexture(GL_TEXTURE0 + unit);
        prevUnitBufTex[unit] = gl.glGetInteger(GL_TEXTURE_BINDING_BUFFER);
    }

    /** フレームの終わり: 覚えた状態へ戻して命令を流す。 */
    void restore() {
        gl.glBindFramebuffer(GL_FRAMEBUFFER, prevFbo);
        gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, prevReadFbo);
        gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, prevDrawFbo);
        gl.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
        if (prevScissorTest) gl.glEnable(GL_SCISSOR_TEST); else gl.glDisable(GL_SCISSOR_TEST);
        gl.glScissor(prevScissor[0], prevScissor[1], prevScissor[2], prevScissor[3]);
        gl.glPixelStorei(GL_UNPACK_ALIGNMENT, prevAlign);
        gl.glPixelStorei(GL_PACK_ALIGNMENT, prevPackAlign);
        gl.glPixelStorei(GL_UNPACK_ROW_LENGTH, prevUnpackRow);
        gl.glPixelStorei(GL_PACK_ROW_LENGTH, prevPackRow);
        for (int u = 0; u < UNITS; u++) {
            int bit = 1 << u;
            if ((touched2dMask & bit) != 0) {
                gl.glActiveTexture(GL_TEXTURE0 + u);
                gl.glBindTexture(GL_TEXTURE_2D, prevUnitTex[u]);
            }
            if ((touchedBufMask & bit) != 0) {
                gl.glActiveTexture(GL_TEXTURE0 + u);
                gl.glBindTexture(GL_TEXTURE_BUFFER, prevUnitBufTex[u]);
            }
        }
        gl.glActiveTexture(prevActiveTexture);
        gl.glBindTexture(GL_TEXTURE_2D, prevTex);
        gl.glUseProgram(prevProgram);
        gl.glBindVertexArray(prevVao);
        gl.glBindBuffer(GL_ARRAY_BUFFER, prevArrayBuf);
        gl.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, prevElementBuf);
        gl.glBindBufferBase(GL_UNIFORM_BUFFER, 0, prevUniformBuf0);
        gl.glBindBuffer(GL_UNIFORM_BUFFER, prevUniformBuf);
        if (prevBlend) gl.glEnable(GL_BLEND); else gl.glDisable(GL_BLEND);
        gl.glBlendFuncSeparate(prevBlendFunc[0], prevBlendFunc[1], prevBlendFunc[2], prevBlendFunc[3]);
        if (prevDepthTest) gl.glEnable(GL_DEPTH_TEST); else gl.glDisable(GL_DEPTH_TEST);
        gl.glDepthMask(prevDepthMask);
        gl.glDepthFunc(prevDepthFunc);
        gl.glClearDepth(prevDepthClear[0]);
        if (prevCullFace) gl.glEnable(GL_CULL_FACE); else gl.glDisable(GL_CULL_FACE);
        gl.glCullFace(prevCullMode);
        gl.glFrontFace(prevFrontFace);
        gl.glClearColor(prevClear[0], prevClear[1], prevClear[2], prevClear[3]);
        gl.glColorMask(prevMask[0], prevMask[1], prevMask[2], prevMask[3]);
        gl.glFlush();
    }
}
