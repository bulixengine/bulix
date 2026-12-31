package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

/**
 * フレームの間の、呼び出し元の GL の状態の退避と復元（計画書 §3.8 BX-259 ③ で {@link GlDevice} のフレームから分けた）。
 * {@link #capture} がフレームの始まりに FBO・ビューポート・鋏・テクスチャ・プログラム・頂点の配列・バッファ・混ぜ方・深度・
 * カリング・消す色・色の書き込み・画素の転送を覚え、{@link #restore} がフレームの終わりに戻す（ホストのコンテキストに相乗りしても
 * 壊さない）。テクスチャのユニットは触ったものだけを覚えて戻す。描画先・視野ごとの番号を持つ状態は 0 番だけを触る（{@link GlSlotZero}）。
 *
 * <p>コンテキストを装置だけが使うとき（{@code exclusive}）は、前のフレームの終わりで覚えた値へ戻してあるので、2 回目からは
 * 問い合わせない（{@code glGet*} はドライバとの往復で、短いフレームの CPU 時間の半分近くになる）。ホストのコンテキストなら、エンジンの命令が
 * 既定のままだと見なしている残りの状態も、フレームの間だけ既定にする（{@link GlGuestState}。BX-398）。</p>
 *
 * <p>どの GL の呼び出しが投げても、呼び出し元の状態は戻る（BX-389）: 覚え終えるまでは何も変えず、戻すときは 1 つずつ試して残りも戻す。</p>
 */
final class GlHostState {
    private static final int UNITS = 32;

    private final GlApi gl;
    private final GlSlotZero zero;
    /** ホストのコンテキストでだけ見る状態（初めて要るときに作る）。 */
    private GlGuestState guest;
    /** 今のフレームのコンテキストを装置だけが使っているか。 */
    private boolean exclusive;
    private final boolean samplers;
    private int prevReadFbo;
    private int prevDrawFbo;
    private final float[] prevViewport = new float[4];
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
    private int prevUniformBuf;
    private int prevUniformBuf0;
    private long prevUniformStart, prevUniformSize;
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
    private final int[] prevUnitSampler = new int[UNITS];
    private final int[] prevUnitBufTex = new int[UNITS];
    private int touched2dMask;
    private int touchedBufMask;
    private boolean prevOffset, touchedOffset, knownOffset;
    private final float[] prevOffsetFactor = new float[1], prevOffsetUnits = new float[1];
    private final int[] prevBase = new int[4];
    private boolean touchedBase, knownBase;
    private boolean saved;
    private int known2dMask, knownBufMask;
    /** {@link #restore} の間の、最初の失敗。 */
    private Throwable failure;

    GlHostState(GlApi gl, GlSlotZero zero) {
        this.gl = gl;
        this.zero = zero;
        this.samplers = gl.version(3, 3) || gl.extension("GL_ARB_sampler_objects");
    }

    /** フレームの始まり: 呼び出し元の状態を覚え（{@code exclusive} で覚えてあれば問い合わせない）、画素の転送を詰めた形にする。 */
    void capture(boolean exclusive) {
        this.exclusive = exclusive;
        touched2dMask = 0;
        touchedBufMask = 0;
        touchedOffset = false;
        touchedBase = false;
        if (!exclusive || !saved) {
            known2dMask = 0;
            knownBufMask = 0;
            knownOffset = false;
            knownBase = false;
            saved = false;
            prevReadFbo = gl.glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            prevDrawFbo = gl.glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            gl.glGetFloatv(GL_VIEWPORT, prevViewport);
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
            prevUniformBuf = gl.glGetInteger(GL_UNIFORM_BUFFER_BINDING);
            prevUniformBuf0 = gl.glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0);
            prevUniformStart = prevUniformBuf0 == 0 ? 0 : gl.glGetInteger64i(GL_UNIFORM_BUFFER_START, 0);
            prevUniformSize = prevUniformBuf0 == 0 ? 0 : gl.glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, 0); // 0 なら全体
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
            if (!exclusive) {
                if (guest == null) guest = new GlGuestState(gl, zero);
                guest.save();
            }
            saved = true;
        }
        try {
            if (!exclusive) guest.neutralize();
            gl.glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
            gl.glPixelStorei(GL_PACK_ALIGNMENT, 1);
            gl.glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            gl.glPixelStorei(GL_PACK_ROW_LENGTH, 0);
        } catch (RuntimeException | Error e) {
            restore(e);
            throw e;
        }
    }

    /** 呼び出し元の今のテクスチャのユニット。 */
    int activeTexture() {
        return prevActiveTexture;
    }

    /** 2D のテクスチャのユニット {@code unit} を、このフレームで初めて触る前に覚える。 */
    void saveUnit2D(int unit) {
        if (unit >= UNITS) return;
        int bit = 1 << unit;
        if ((touched2dMask & bit) != 0) return;
        if (!exclusive || (known2dMask & bit) == 0) { // 前に退避した値があれば、今も正しい
            gl.glActiveTexture(GL_TEXTURE0 + unit);
            prevUnitTex[unit] = gl.glGetInteger(GL_TEXTURE_BINDING_2D);
            prevUnitSampler[unit] = samplers && !exclusive ? gl.glGetInteger(GL_SAMPLER_BINDING) : 0;
            known2dMask |= bit;
        }
        touched2dMask |= bit; // 覚え終えてから印を付ける（覚える前に失敗したら、触っていない）
        if (prevUnitSampler[unit] != 0) gl.glBindSampler(unit, 0); // 結んだままでは、テクスチャの補間・端の決まりの代わりに使われる
    }

    /** バッファのテクスチャのユニット {@code unit} を、このフレームで初めて触る前に覚える。 */
    void saveUnitBuf(int unit) {
        if (unit >= UNITS) return;
        int bit = 1 << unit;
        if ((touchedBufMask & bit) != 0) return;
        if (!exclusive || (knownBufMask & bit) == 0) {
            gl.glActiveTexture(GL_TEXTURE0 + unit);
            prevUnitBufTex[unit] = gl.glGetInteger(GL_TEXTURE_BINDING_BUFFER);
            knownBufMask |= bit;
        }
        touchedBufMask |= bit;
    }

    /** 奥行きのずらしを、このフレームで初めて触る前に覚える（3D を描くフレームだけ）。 */
    void saveOffset() {
        if (touchedOffset) return;
        if (!exclusive || !knownOffset) {
            prevOffset = gl.glIsEnabled(GL_POLYGON_OFFSET_FILL);
            gl.glGetFloatv(GL_POLYGON_OFFSET_FACTOR, prevOffsetFactor);
            gl.glGetFloatv(GL_POLYGON_OFFSET_UNITS, prevOffsetUnits);
            knownOffset = true;
        }
        touchedOffset = true;
    }

    /** {@code baseInstance} を渡す頂点の入力の値を、このフレームで初めて触る前に覚える（{@link GlSharedProgram#BASE_INSTANCE}）。 */
    void saveBaseInstance() {
        if (touchedBase) return;
        if (!exclusive || !knownBase) {
            gl.glGetVertexAttribIiv(GlSharedProgram.BASE_INSTANCE, GL_CURRENT_VERTEX_ATTRIB, prevBase); // 小数で置いた値も、ビットのまま戻る
            knownBase = true;
        }
        touchedBase = true;
    }

    /**
     * フレームの終わり: 覚えた状態へ戻す（自前のコンテキストなら、分け合うコンテキストから見えるように命令も流す）。1 つが投げても残りを戻す。
     * {@code cause}（フレームの中の失敗）があれば失敗をそれに添えて投げず、無ければ戻し終えてから最初の失敗を投げる。
     */
    void restore(Throwable cause) {
        failure = cause;
        for (int k = 0; k < UNIT; k++) put(k, 0);
        for (int u = 0; u < UNITS; u++) {
            boolean image = (touched2dMask & (1 << u)) != 0, buffer = (touchedBufMask & (1 << u)) != 0;
            if (image || buffer) put(UNIT, u);
            if (image) put(UNIT_IMAGE, u);
            if (image && prevUnitSampler[u] != 0) put(UNIT_SAMPLER, u);
            if (buffer) put(UNIT_BUFFER, u);
        }
        if (touchedOffset) {
            put(OFFSET_ON, 0);
            put(OFFSET, 0);
        }
        if (touchedBase) put(BASE, 0);
        for (int k = UNIT_BUFFER + 1; k <= LAST; k++) put(k, 0);
        if (exclusive) put(FLUSH, 0);
        else for (int k = 0; k < guest.size(); k++) put(GUEST, k);
        Throwable first = failure;
        failure = null;
        if (cause != null || first == null) return;
        if (first instanceof Error e) throw e;
        throw (RuntimeException) first;
    }

    /** {@link #put} の番号: テクスチャのユニットの分（ユニットを選ぶ・2D・サンプラー・バッファ）と、最後。前後は戻す順。後ろの番号は要るときだけ。 */
    private static final int UNIT = 9, UNIT_IMAGE = 10, UNIT_SAMPLER = 11, UNIT_BUFFER = 12, LAST = 30, OFFSET_ON = 31, OFFSET = 32, BASE = 33, FLUSH = 34, GUEST = 35;

    /** 覚えた状態の 1 つ（{@code k} 番目）を戻す。投げたら覚えて続ける。 */
    private void put(int k, int u) {
        try {
            switch (k) {
                case 0 -> gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, prevReadFbo);
                case 1 -> gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, prevDrawFbo);
                case 2 -> zero.viewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
                case 3 -> zero.scissorTest(prevScissorTest);
                case 4 -> zero.scissor(prevScissor[0], prevScissor[1], prevScissor[2], prevScissor[3]);
                case 5 -> gl.glPixelStorei(GL_UNPACK_ALIGNMENT, prevAlign);
                case 6 -> gl.glPixelStorei(GL_PACK_ALIGNMENT, prevPackAlign);
                case 7 -> gl.glPixelStorei(GL_UNPACK_ROW_LENGTH, prevUnpackRow);
                case 8 -> gl.glPixelStorei(GL_PACK_ROW_LENGTH, prevPackRow);
                case UNIT -> gl.glActiveTexture(GL_TEXTURE0 + u);
                case UNIT_IMAGE -> gl.glBindTexture(GL_TEXTURE_2D, prevUnitTex[u]);
                case UNIT_SAMPLER -> gl.glBindSampler(u, prevUnitSampler[u]);
                case UNIT_BUFFER -> gl.glBindTexture(GL_TEXTURE_BUFFER, prevUnitBufTex[u]);
                case 13 -> gl.glActiveTexture(prevActiveTexture);
                case 14 -> gl.glBindTexture(GL_TEXTURE_2D, prevTex);
                case 15 -> gl.glUseProgram(prevProgram);
                case 16 -> gl.glBindVertexArray(prevVao); // 要素のバッファの結び付けは頂点の配列が持つ（エンジンはホストの配列に触らない）
                case 17 -> gl.glBindBuffer(GL_ARRAY_BUFFER, prevArrayBuf);
                case 18 -> uniformBuffer();
                case 19 -> gl.glBindBuffer(GL_UNIFORM_BUFFER, prevUniformBuf);
                case 20 -> zero.blend(prevBlend);
                case 21 -> zero.blendFunc(prevBlendFunc[0], prevBlendFunc[1], prevBlendFunc[2], prevBlendFunc[3]);
                case 22 -> set(GL_DEPTH_TEST, prevDepthTest);
                case 23 -> gl.glDepthMask(prevDepthMask);
                case 24 -> gl.glDepthFunc(prevDepthFunc);
                case 25 -> gl.glClearDepth(prevDepthClear[0]);
                case 26 -> set(GL_CULL_FACE, prevCullFace);
                case 27 -> gl.glCullFace(prevCullMode);
                case 28 -> gl.glFrontFace(prevFrontFace);
                case 29 -> gl.glClearColor(prevClear[0], prevClear[1], prevClear[2], prevClear[3]);
                case LAST -> zero.colorMask(prevMask[0], prevMask[1], prevMask[2], prevMask[3]);
                case OFFSET_ON -> set(GL_POLYGON_OFFSET_FILL, prevOffset);
                case OFFSET -> gl.glPolygonOffset(prevOffsetFactor[0], prevOffsetUnits[0]);
                case BASE -> gl.glVertexAttribI4i(GlSharedProgram.BASE_INSTANCE, prevBase[0], prevBase[1], prevBase[2], prevBase[3]);
                case FLUSH -> gl.glFlush();
                default -> guest.put(u);
            }
        } catch (RuntimeException | Error e) {
            if (failure == null) failure = e;
            else if (failure != e) failure.addSuppressed(e);
        }
    }

    private void uniformBuffer() {
        if (prevUniformSize == 0) gl.glBindBufferBase(GL_UNIFORM_BUFFER, 0, prevUniformBuf0);
        else gl.glBindBufferRange(GL_UNIFORM_BUFFER, 0, prevUniformBuf0, prevUniformStart, prevUniformSize);
    }

    private void set(int cap, boolean on) {
        if (on) gl.glEnable(cap); else gl.glDisable(cap);
    }
}
