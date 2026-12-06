package com.nishiyu.enderframelib.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import com.nishiyu.enderframelib.core.paint.gl.GlApi;
import com.nishiyu.enderframelib.core.paint.gl.GlPlatform;
import com.nishiyu.enderframelib.desktop.gl.FfmGlApi;
import com.nishiyu.enderframelib.desktop.gl.GlFunctions;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;

/**
 * GL のコンテキストと窓の口 {@link GlPlatform} の WGL 版（FFM。計画書 §3.8 M6c ③）: Win32 の窓の DC に画素の形を決め、仮の
 * コンテキストで {@code wglCreateContextAttribsARB} を引いて OpenGL 3.2 core（前方互換）のコンテキストを作る（仮のものは消す。
 * 見えない窓を使わない）。表示は {@code SwapBuffers}（垂直同期 1）。GL の関数は {@link GlFunctions}（生成物）と {@link FfmGlApi} で呼ぶ。
 *
 * <p>窓のスレッドだけが触る。窓のメッセージは窓の系が回すので、{@link #pollEvents()} は何もしない。窓の画素の形は 1 度しか
 * 決められないので、窓 1 つにこのコンテキストは 1 つ。</p>
 */
final class WglPlatform implements GlPlatform {
    private final Win32Window window;
    private final long hwnd;
    private long dc;
    private long context;
    private final FfmGlApi gl;
    private boolean closed;

    /** {@code window} にコンテキストを作って現在にする（作れなければ投げ、作りかけの物は消す）。 */
    WglPlatform(Win32Window window) {
        this.window = window;
        this.hwnd = window.handle();
        try {
            dc = (long) Win32.GetDC.invokeExact(hwnd);
            if (dc == 0L) throw new IllegalStateException("窓の DC を取れない");
            choosePixelFormat();
            context = createCoreContext();
            makeCurrent(context);
            MemorySegment swapInterval = Wgl.proc("wglSwapIntervalEXT");
            if (swapInterval.address() != 0L) {
                int ok = (int) Wgl.bind(swapInterval, Wgl.SWAP_INTERVAL).invokeExact(1);
            }
            GlFunctions functions = new GlFunctions(Wgl::proc);
            if (!functions.has("glBlitFramebuffer")) throw new IllegalStateException("OpenGL 3.2 の関数が無い: " + functions.missing());
            this.gl = new FfmGlApi(functions);
            if (!gl.version(3, 2)) throw new IllegalStateException("OpenGL 3.2 に満たない: " + gl.describe());
        } catch (Throwable t) {
            close();
            throw Win32.rethrow(t);
        }
    }

    private void choosePixelFormat() throws Throwable {
        try (Arena temp = Arena.ofConfined()) {
            MemorySegment pfd = temp.allocate(Wgl.PFD_SIZE, 8);
            Wgl.windowPixelFormat(pfd);
            int format = (int) Win32.ChoosePixelFormat.invokeExact(dc, pfd.address());
            if (format == 0) throw new IllegalStateException("GL の画素の形が無い");
            if ((int) Win32.SetPixelFormat.invokeExact(dc, format, pfd.address()) == 0) {
                throw new IllegalStateException("窓に GL の画素の形を決められない");
            }
        }
    }

    /** 仮のコンテキストで {@code wglCreateContextAttribsARB} を引き、3.2 core のコンテキストを作る。 */
    private long createCoreContext() throws Throwable {
        long legacy = (long) Wgl.wglCreateContext.invokeExact(dc);
        if (legacy == 0L) throw new IllegalStateException("GL のコンテキストを作れない（GL の無い環境かもしれない）");
        try {
            makeCurrent(legacy);
            MemorySegment create = Wgl.proc("wglCreateContextAttribsARB");
            if (create.address() == 0L) throw new IllegalStateException("wglCreateContextAttribsARB が無い（OpenGL 3.2 core を作れない）");
            try (Arena temp = Arena.ofConfined()) {
                int[] attribs = {Wgl.WGL_CONTEXT_MAJOR_VERSION_ARB, 3, Wgl.WGL_CONTEXT_MINOR_VERSION_ARB, 2,
                        Wgl.WGL_CONTEXT_PROFILE_MASK_ARB, Wgl.WGL_CONTEXT_CORE_PROFILE_BIT_ARB,
                        Wgl.WGL_CONTEXT_FLAGS_ARB, Wgl.WGL_CONTEXT_FORWARD_COMPATIBLE_BIT_ARB, 0};
                MemorySegment list = temp.allocateFrom(JAVA_INT, attribs);
                MethodHandle h = Wgl.bind(create, Wgl.CREATE_CONTEXT_ATTRIBS);
                long core = (long) h.invokeExact(dc, 0L, list.address());
                if (core == 0L) throw new IllegalStateException("OpenGL 3.2 core のコンテキストを作れない");
                return core;
            }
        } finally {
            int released = (int) Wgl.wglMakeCurrent.invokeExact(0L, 0L);
            int deleted = (int) Wgl.wglDeleteContext.invokeExact(legacy);
        }
    }

    private void makeCurrent(long rc) throws Throwable {
        if ((int) Wgl.wglMakeCurrent.invokeExact(dc, rc) == 0) throw new IllegalStateException("GL のコンテキストを現在にできない");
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
            if ((long) Wgl.wglGetCurrentContext.invokeExact() != context) makeCurrent(context);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    @Override
    public void exit() {
        // 自分の窓のコンテキストは現在のまま置く（次に描く窓が enter で切り替える）
    }

    @Override
    public void framebufferSize(int[] out) {
        window.clientSize(out);
    }

    @Override
    public void swapBuffers() {
        try {
            int ok = (int) Win32.SwapBuffers.invokeExact(dc);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    @Override
    public boolean shouldClose() {
        return window.closeRequested();
    }

    @Override
    public void pollEvents() {
        // 窓のメッセージは Win32WindowSystem が回す
    }

    @Override
    public long windowHandle() {
        return hwnd;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            if (context != 0L) {
                if ((long) Wgl.wglGetCurrentContext.invokeExact() == context) {
                    int released = (int) Wgl.wglMakeCurrent.invokeExact(0L, 0L);
                }
                int deleted = (int) Wgl.wglDeleteContext.invokeExact(context);
                context = 0L;
            }
            if (dc != 0L) {
                int released = (int) Win32.ReleaseDC.invokeExact(hwnd, dc);
                dc = 0L;
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        } finally {
            if (gl != null) gl.close();
        }
    }
}
