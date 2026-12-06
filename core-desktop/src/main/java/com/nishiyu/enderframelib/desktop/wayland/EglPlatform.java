package com.nishiyu.enderframelib.desktop.wayland;

import static com.nishiyu.enderframelib.core.paint.gl.Gl.*;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import com.nishiyu.enderframelib.core.paint.gl.GlApi;
import com.nishiyu.enderframelib.core.paint.gl.GlPlatform;
import com.nishiyu.enderframelib.desktop.gl.FfmGlApi;
import com.nishiyu.enderframelib.desktop.gl.GlFunctions;

import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * GL のコンテキストと窓の口 {@link GlPlatform} の Wayland 版（EGL。計画書 §3.8 M6j ③）: 窓の面に {@code wl_egl_window} を付け、接続の
 * EGL の画面（{@link Egl}）の上に OpenGL 3.2 core（前方互換）のコンテキストと窓の面を作る。GL の関数は {@link GlFunctions}（生成物）を
 * {@code eglGetProcAddress} で引いて {@link FfmGlApi} で呼ぶ。LWJGL を使わない。
 *
 * <p>描画器が描く先の大きさ（{@link #framebufferSize}）は中身の画素で、窓の面（{@code wl_egl_window}）はその上に自前の枠の題の棒を足した
 * 大きさ。GL の既定の framebuffer は下が原点なので、描画器が中身を下に写した後、表へ出す前（{@link #swapBuffers}）に題の棒の画素を上の帯へ
 * 写す。表へ出すのは {@code eglSwapBuffers}（間隔 0: 待たない。描く拍は窓が {@code wl_surface.frame} で合わせる）で、その commit に窓の
 * 倍率と拍の求めを載せる（{@link WaylandWindow#beforeCommit()}）。窓の系のスレッドだけが触る。窓 1 つにこのコンテキストは 1 つ。</p>
 */
final class EglPlatform implements GlPlatform {
    private final WaylandWindow window;
    private final Egl egl;
    private long eglWindow, surface, context;
    private final FfmGlApi gl;
    private int windowW, windowH;
    private boolean closed;
    /** 題の棒の帯の写し（テクスチャと読む framebuffer・送った画素とその描いた回）。 */
    private int bandTexture, bandFramebuffer, bandW, bandH;
    private long bandDrawn = -1;
    private ByteBuffer bandBytes;
    /** 試験: 次に表へ出す面を読むか・読んだ画素（ARGB・行は上から）。 */
    private boolean capture;
    private int[] captured;

    /** 窓 {@code window} の面にコンテキストを作って現在にする（作れなければ投げ、作りかけの物は消す）。 */
    EglPlatform(WaylandWindow window, Egl egl) {
        this.window = window;
        this.egl = egl;
        try {
            windowW = window.bufferPixelWidth();
            windowH = window.bufferPixelHeight();
            eglWindow = (long) Egl.wl_egl_window_create.invokeExact(window.surface(), windowW, windowH);
            if (eglWindow == 0L) throw new IllegalStateException("wl_egl_window を作れない");
            try (Arena a = Arena.ofConfined()) {
                var attribs = a.allocateFrom(JAVA_INT, Egl.EGL_CONTEXT_MAJOR_VERSION, 3, Egl.EGL_CONTEXT_MINOR_VERSION, 2,
                        Egl.EGL_CONTEXT_OPENGL_PROFILE_MASK, Egl.EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT,
                        Egl.EGL_CONTEXT_OPENGL_FORWARD_COMPATIBLE, Egl.EGL_TRUE, Egl.EGL_NONE);
                context = (long) Egl.eglCreateContext.invokeExact(egl.display, egl.config, 0L, attribs.address());
            }
            if (context == 0L) throw new IllegalStateException("OpenGL 3.2 core のコンテキストを作れない: " + Egl.error());
            surface = (long) Egl.eglCreateWindowSurface.invokeExact(egl.display, egl.config, eglWindow, 0L);
            if (surface == 0L) throw new IllegalStateException("EGL の窓の面を作れない: " + Egl.error());
            makeCurrent();
            int interval = (int) Egl.eglSwapInterval.invokeExact(egl.display, 0);
            GlFunctions functions = new GlFunctions(Egl::proc);
            if (!functions.has("glBlitFramebuffer")) throw new IllegalStateException("OpenGL 3.2 の関数が無い: " + functions.missing());
            this.gl = new FfmGlApi(functions);
            if (!gl.version(3, 2)) throw new IllegalStateException("OpenGL 3.2 に満たない: " + gl.describe());
        } catch (Throwable t) {
            close();
            throw Wl.rethrow(t);
        }
    }

    private void makeCurrent() throws Throwable {
        if ((int) Egl.eglMakeCurrent.invokeExact(egl.display, surface, surface, context) != Egl.EGL_TRUE) {
            throw new IllegalStateException("GL のコンテキストを現在にできない: " + Egl.error());
        }
    }

    @Override
    public GlApi gl() {
        return gl;
    }

    @Override
    public boolean hostManaged() {
        return false;
    }

    @Override
    public void enter() {
        try {
            if ((long) Egl.eglGetCurrentContext.invokeExact() != context) makeCurrent();
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    @Override
    public void exit() {
        // 自分の窓のコンテキストは現在のまま置く（次に描く窓が enter で切り替える）
    }

    /** 中身の画素の大きさ（窓の面は題の棒の分だけ高い。面の大きさが変わっていれば {@code wl_egl_window} を合わせる）。 */
    @Override
    public void framebufferSize(int[] out) {
        int w = window.bufferPixelWidth(), h = window.bufferPixelHeight();
        if (w != windowW || h != windowH) {
            try {
                Egl.wl_egl_window_resize.invokeExact(eglWindow, w, h, 0, 0); // 次に描く裏の面から新しい大きさ
            } catch (Throwable t) {
                throw Wl.rethrow(t);
            }
            windowW = w;
            windowH = h;
        }
        out[0] = window.pixelWidth();
        out[1] = window.pixelHeight();
    }

    @Override
    public void swapBuffers() {
        WaylandFrame frame = window.frame();
        if (frame != null) drawBand(frame.title());
        if (capture) {
            captured = readWindow();
            capture = false;
        }
        window.beforeCommit();
        try {
            int ok = (int) Egl.eglSwapBuffers.invokeExact(egl.display, surface);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 題の棒の画素を窓の面の上の帯へ写す（変わったときだけ送り直す）。 */
    private void drawBand(WaylandTitleBar title) {
        int[] px = title.pixels();
        if (px == null) return;
        int w = title.pixelWidth(), h = title.pixelHeight();
        if (bandTexture == 0) {
            bandTexture = gl.glGenTextures();
            bandFramebuffer = gl.glGenFramebuffers();
        }
        if (title.drawn() != bandDrawn || w != bandW || h != bandH) upload(px, w, h, title.drawn());
        int prevRead = gl.glGetInteger(GL_READ_FRAMEBUFFER_BINDING), prevDraw = gl.glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        boolean scissor = gl.glIsEnabled(GL_SCISSOR_TEST);
        gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, bandFramebuffer);
        gl.glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, bandTexture, 0);
        gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
        gl.glDisable(GL_SCISSOR_TEST);
        int top = windowH; // 画素の行 0（題の棒の上の端）を面の上の端へ: 下が原点なので上下を返して写す
        gl.glBlitFramebuffer(0, 0, w, h, 0, top, w, top - h, GL_COLOR_BUFFER_BIT, GL_NEAREST);
        if (scissor) gl.glEnable(GL_SCISSOR_TEST);
        gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, prevRead);
        gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, prevDraw);
    }

    private void upload(int[] px, int w, int h, long drawn) {
        int bytes = w * h * 4;
        if (bandBytes == null || bandBytes.capacity() < bytes) bandBytes = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0, n = w * h; i < n; i++) { // ARGB の int を R・G・B・A のバイトへ
            int p = px[i];
            bandBytes.putInt(i * 4, (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16));
        }
        bandBytes.position(0).limit(bytes);
        int prevTexture = gl.glGetInteger(GL_TEXTURE_BINDING_2D);
        int prevAlign = gl.glGetInteger(GL_UNPACK_ALIGNMENT), prevRow = gl.glGetInteger(GL_UNPACK_ROW_LENGTH);
        gl.glBindTexture(GL_TEXTURE_2D, bandTexture);
        gl.glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        gl.glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        if (w != bandW || h != bandH) {
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            gl.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, bandBytes);
        } else {
            gl.glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, bandBytes);
        }
        gl.glPixelStorei(GL_UNPACK_ALIGNMENT, prevAlign);
        gl.glPixelStorei(GL_UNPACK_ROW_LENGTH, prevRow);
        gl.glBindTexture(GL_TEXTURE_2D, prevTexture);
        bandW = w;
        bandH = h;
        bandDrawn = drawn;
    }

    /** 試験と診断用: 次に表へ出す窓の面（中身と題の棒を写した後）を読む。読んだ画素は {@link #captured()}。 */
    void captureNextSwap() {
        capture = true;
        captured = null;
    }

    /** 試験と診断用: {@link #captureNextSwap()} の後に表へ出した面の画素（ARGB・面の画素の大きさ・行は上から）。 */
    int[] captured() {
        return captured;
    }

    private int[] readWindow() {
        int w = windowW, h = windowH;
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        int prevRead = gl.glGetInteger(GL_READ_FRAMEBUFFER_BINDING), prevPack = gl.glGetInteger(GL_PACK_ALIGNMENT);
        gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
        gl.glPixelStorei(GL_PACK_ALIGNMENT, 4);
        gl.glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, b);
        gl.glPixelStorei(GL_PACK_ALIGNMENT, prevPack);
        gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, prevRead);
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) { // 下が原点の行を上からへ・R・G・B・A のバイトを ARGB へ
            for (int x = 0; x < w; x++) {
                int p = b.getInt(((h - 1 - y) * w + x) * 4);
                out[y * w + x] = (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16);
            }
        }
        return out;
    }

    @Override
    public boolean shouldClose() {
        return window.closeRequested();
    }

    @Override
    public void pollEvents() {
        // 窓の出来事は WaylandWindowSystem が回す
    }

    @Override
    public long windowHandle() {
        return window.surface();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            if (bandTexture != 0 && gl != null) {
                enter();
                gl.glDeleteTextures(bandTexture);
                gl.glDeleteFramebuffers(bandFramebuffer);
            }
            if (context != 0L) {
                if ((long) Egl.eglGetCurrentContext.invokeExact() == context) {
                    int released = (int) Egl.eglMakeCurrent.invokeExact(egl.display, 0L, 0L, 0L);
                }
                int deleted = (int) Egl.eglDestroyContext.invokeExact(egl.display, context);
                context = 0L;
            }
            if (surface != 0L) {
                int destroyed = (int) Egl.eglDestroySurface.invokeExact(egl.display, surface);
                surface = 0L;
            }
            if (eglWindow != 0L) {
                Egl.wl_egl_window_destroy.invokeExact(eglWindow);
                eglWindow = 0L;
            }
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        } finally {
            if (gl != null) gl.close();
        }
    }
}
