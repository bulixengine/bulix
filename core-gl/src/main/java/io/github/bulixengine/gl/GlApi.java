package io.github.bulixengine.gl;

import java.nio.ByteBuffer;

/**
 * GL の描画器が呼ぶ OpenGL（3.2 core と、あればそれより新しい版の関数）の関数の口（計画書 §3.8 BX-259 ③）。{@code :core-gl} は LWJGL にも
 * FFM にも依らず、この口だけを呼ぶ。実装は 1 つの GL のコンテキストに付き、そのコンテキストが現在のスレッドでだけ呼ぶ
 * （LWJGL 版は LWJGL のモジュール、FFM 版はデスクトップのモジュール）。
 *
 * <p>名前と引数は GL の関数のまま（{@code gl} の接頭辞つき）。配列・文字列は Java の型で渡し、画素・バッファの中身は直接の
 * {@link ByteBuffer}（{@code position} から {@code remaining} バイト）で渡す。</p>
 */
public interface GlApi {
    // ---- コンテキストの能力

    /** コンテキストの版が {@code major.minor} 以上か。 */
    boolean version(int major, int minor);

    /** 拡張 {@code name}（例 {@code GL_ARB_buffer_storage}）があるか。 */
    boolean extension(String name);

    /** ドライバの名乗り（{@code GL_RENDERER} など。無ければ null か空）。 */
    String glGetString(int name);

    // ---- 状態

    void glEnable(int cap);
    void glDisable(int cap);
    boolean glIsEnabled(int cap);
    int glGetInteger(int pname);
    /** {@code out} の長さだけ読む。 */
    void glGetIntegerv(int pname, int[] out);
    int glGetIntegeri(int target, int index);
    /** {@code out} の長さだけ読む。 */
    void glGetFloatv(int pname, float[] out);
    boolean glGetBoolean(int pname);
    /** {@code out} の長さだけ読む。 */
    void glGetBooleanv(int pname, boolean[] out);
    /** 番号つきの 64 ビットの値（{@code glGetInteger64i_v}）。 */
    long glGetInteger64i(int target, int index);
    /** 番号つきの切り替え（混ぜ方は描画先の番号。鋏は GL 4.1 から視野の番号）。 */
    void glEnablei(int cap, int index);
    void glDisablei(int cap, int index);
    void glPixelStorei(int pname, int param);
    void glViewport(int x, int y, int width, int height);
    void glScissor(int x, int y, int width, int height);
    /** GL 4.1。 */
    void glViewportIndexedf(int index, float x, float y, float width, float height);
    /** GL 4.1。 */
    void glScissorIndexed(int index, int x, int y, int width, int height);
    void glDepthRange(double near, double far);
    /** GL 4.1。 */
    void glDepthRangeIndexed(int index, double near, double far);
    /** GL 4.5 か {@code GL_ARB_clip_control}（実装が版で選ぶ）。 */
    void glClipControl(int origin, int depth);
    void glPolygonMode(int face, int mode);
    void glClearColor(float r, float g, float b, float a);
    void glClearDepth(double depth);
    void glClear(int mask);
    void glColorMaski(int buffer, boolean r, boolean g, boolean b, boolean a);
    void glDepthMask(boolean flag);
    void glDepthFunc(int func);
    void glCullFace(int mode);
    void glFrontFace(int mode);
    void glPolygonOffset(float factor, float units);
    void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha);
    /** GL 4.0。 */
    void glBlendFuncSeparatei(int buffer, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha);
    void glBlendEquationSeparate(int rgb, int alpha);
    /** GL 4.0。 */
    void glBlendEquationSeparatei(int buffer, int rgb, int alpha);
    void glFlush();
    void glFinish();

    // ---- テクスチャ

    void glActiveTexture(int texture);
    int glGenTextures();
    void glDeleteTextures(int texture);
    void glBindTexture(int target, int texture);
    /** GL 3.3 か {@code GL_ARB_sampler_objects}（実装が版で選ぶ）。 */
    void glBindSampler(int unit, int sampler);
    void glTexParameteri(int target, int pname, int param);
    /** {@code pixels} は null（中身を決めない）か直接のバッファ。 */
    void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, ByteBuffer pixels);
    void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type, ByteBuffer pixels);
    void glTexBuffer(int target, int internalFormat, int buffer);
    void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels);

    // ---- レンダーバッファ・フレームバッファ

    int glGenRenderbuffers();
    void glDeleteRenderbuffers(int renderbuffer);
    void glBindRenderbuffer(int target, int renderbuffer);
    void glRenderbufferStorage(int target, int internalFormat, int width, int height);
    void glRenderbufferStorageMultisample(int target, int samples, int internalFormat, int width, int height);
    int glGenFramebuffers();
    void glDeleteFramebuffers(int framebuffer);
    void glBindFramebuffer(int target, int framebuffer);
    void glFramebufferTexture2D(int target, int attachment, int texTarget, int texture, int level);
    void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer);
    int glCheckFramebufferStatus(int target);
    void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter);

    // ---- バッファ

    int glGenBuffers();
    void glDeleteBuffers(int buffer);
    void glBindBuffer(int target, int buffer);
    void glBindBufferBase(int target, int index, int buffer);
    void glBindBufferRange(int target, int index, int buffer, long offset, long size);
    void glBufferData(int target, ByteBuffer data, int usage);

    /** 中身を決めずに {@code size} バイトを確保する。 */
    void glBufferData(int target, long size, int usage);
    void glBufferSubData(int target, long offset, ByteBuffer data);
    void glGetBufferSubData(int target, long offset, ByteBuffer data);
    /** GL 4.4 か {@code GL_ARB_buffer_storage}（実装が版で選ぶ）。 */
    void glBufferStorage(int target, long size, int flags);
    /** 写した範囲の直接のバッファ（失敗は null）。 */
    ByteBuffer glMapBufferRange(int target, long offset, long length, int access);
    boolean glUnmapBuffer(int target);

    // ---- 頂点の配列

    int glGenVertexArrays();
    void glDeleteVertexArrays(int array);
    void glBindVertexArray(int array);
    void glEnableVertexAttribArray(int index);
    void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset);

    /** 配列を使わない頂点の入力 {@code index} の、整数の値。 */
    void glVertexAttribI4i(int index, int x, int y, int z, int w);
    void glGetVertexAttribIiv(int index, int pname, int[] out);

    // ---- シェーダー

    int glCreateShader(int type);
    void glShaderSource(int shader, String source);
    void glCompileShader(int shader);
    int glGetShaderi(int shader, int pname);
    String glGetShaderInfoLog(int shader);
    void glDeleteShader(int shader);
    int glCreateProgram();
    void glAttachShader(int program, int shader);
    void glBindAttribLocation(int program, int index, String name);
    void glLinkProgram(int program);
    int glGetProgrami(int program, int pname);
    String glGetProgramInfoLog(int program);
    void glDeleteProgram(int program);
    void glUseProgram(int program);
    int glGetUniformLocation(int program, String name);
    void glUniform1i(int location, int value);
    int glGetUniformBlockIndex(int program, String name);
    void glUniformBlockBinding(int program, int blockIndex, int binding);

    // ---- 描く

    void glDrawArraysInstanced(int mode, int first, int count, int instances);
    void glDrawElementsInstanced(int mode, int count, int type, long offset, int instances);
    void glDrawElementsInstancedBaseVertex(int mode, int count, int type, long offset, int instances, int baseVertex);

    // ---- 同期・時間の問い合わせ

    long glFenceSync(int condition, int flags);
    int glClientWaitSync(long sync, int flags, long timeoutNanos);
    void glWaitSync(long sync, int flags, long timeout);
    void glDeleteSync(long sync);
    int glGenQueries();
    void glDeleteQueries(int query);
    int glGetQueryi(int target, int pname);
    /** GL 3.3 か {@code GL_ARB_timer_query}（実装が版で選ぶ）。 */
    void glQueryCounter(int query, int target);
    int glGetQueryObjecti(int query, int pname);
    /** GL 3.3 か {@code GL_ARB_timer_query}（実装が版で選ぶ）。 */
    long glGetQueryObjecti64(int query, int pname);
}
