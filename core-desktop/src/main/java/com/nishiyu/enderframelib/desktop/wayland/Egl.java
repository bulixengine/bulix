package com.nishiyu.enderframelib.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * Wayland の接続 1 つの EGL の画面（計画書 §3.8 M6j ③）: {@code libEGL}（EGL 1.5。Mesa・libglvnd）と {@code libwayland-egl} を FFM で
 * 呼び、窓の系の {@code wl_display} の {@code EGLDisplay} と OpenGL の窓の形（{@code EGLConfig}）を持つ。{@code EGLDisplay} は接続ごとに 1 つで、
 * {@code eglTerminate} はその上の全てのコンテキストを消すので、窓の系が持って窓の系と一緒に閉じる（窓ごとのコンテキストと面は
 * {@link EglPlatform}）。LWJGL を使わない。窓の系のスレッドだけが触る。
 */
final class Egl implements AutoCloseable {
    private static final SymbolLookup EGL = SymbolLookup.libraryLookup("libEGL.so.1", Arena.global());
    private static final SymbolLookup WL_EGL = SymbolLookup.libraryLookup("libwayland-egl.so.1", Arena.global());

    private static MethodHandle egl(String name, FunctionDescriptor d) {
        return Wl.fn(EGL, name, d);
    }

    static final MethodHandle eglGetPlatformDisplay = egl("eglGetPlatformDisplay", Wl.j(JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglInitialize = egl("eglInitialize", Wl.i(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglTerminate = egl("eglTerminate", Wl.i(JAVA_LONG));
    static final MethodHandle eglBindAPI = egl("eglBindAPI", Wl.i(JAVA_INT));
    static final MethodHandle eglChooseConfig = egl("eglChooseConfig", Wl.i(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG));
    static final MethodHandle eglCreateContext = egl("eglCreateContext", Wl.j(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglDestroyContext = egl("eglDestroyContext", Wl.i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglCreateWindowSurface = egl("eglCreateWindowSurface", Wl.j(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglDestroySurface = egl("eglDestroySurface", Wl.i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglMakeCurrent = egl("eglMakeCurrent", Wl.i(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglGetCurrentContext = egl("eglGetCurrentContext", Wl.j());
    static final MethodHandle eglSwapBuffers = egl("eglSwapBuffers", Wl.i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle eglSwapInterval = egl("eglSwapInterval", Wl.i(JAVA_LONG, JAVA_INT));
    static final MethodHandle eglGetError = egl("eglGetError", Wl.i());
    private static final MethodHandle eglGetProcAddress = egl("eglGetProcAddress", Wl.j(JAVA_LONG));

    static final MethodHandle wl_egl_window_create = Wl.fn(WL_EGL, "wl_egl_window_create", Wl.j(JAVA_LONG, JAVA_INT, JAVA_INT));
    static final MethodHandle wl_egl_window_resize = Wl.fn(WL_EGL, "wl_egl_window_resize", Wl.v(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    static final MethodHandle wl_egl_window_destroy = Wl.fn(WL_EGL, "wl_egl_window_destroy", Wl.v(JAVA_LONG));

    static final int EGL_PLATFORM_WAYLAND_KHR = 0x31D8, EGL_OPENGL_API = 0x30A2, EGL_NONE = 0x3038;
    static final int EGL_SURFACE_TYPE = 0x3033, EGL_WINDOW_BIT = 0x0004, EGL_RENDERABLE_TYPE = 0x3040, EGL_OPENGL_BIT = 0x0008;
    static final int EGL_RED_SIZE = 0x3024, EGL_GREEN_SIZE = 0x3023, EGL_BLUE_SIZE = 0x3022, EGL_ALPHA_SIZE = 0x3021;
    static final int EGL_CONTEXT_MAJOR_VERSION = 0x3098, EGL_CONTEXT_MINOR_VERSION = 0x30FB;
    static final int EGL_CONTEXT_OPENGL_PROFILE_MASK = 0x30FD, EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT = 0x1;
    static final int EGL_CONTEXT_OPENGL_FORWARD_COMPATIBLE = 0x31B0, EGL_TRUE = 1;

    /** 接続の {@code EGLDisplay} と、窓に描く OpenGL の形。 */
    final long display, config;
    private boolean closed;

    private Egl(long display, long config) {
        this.display = display;
        this.config = config;
    }

    /** 接続 {@code wlDisplay} の EGL の画面を開いて初期化し、OpenGL の窓の形を選ぶ。使えなければ投げる（初期化した物は戻す）。 */
    static Egl open(long wlDisplay) {
        long display = 0L;
        try (Arena a = Arena.ofConfined()) {
            display = (long) eglGetPlatformDisplay.invokeExact(EGL_PLATFORM_WAYLAND_KHR, wlDisplay, 0L);
            if (display == 0L) throw new IllegalStateException("Wayland の EGL の画面を取れない: " + error());
            MemorySegment version = a.allocate(JAVA_INT, 2);
            if ((int) eglInitialize.invokeExact(display, version.address(), version.address() + 4) != EGL_TRUE) {
                display = 0L; // 初期化できなかった画面は終えなくてよい
                throw new IllegalStateException("EGL を初期化できない: " + error());
            }
            if ((int) eglBindAPI.invokeExact(EGL_OPENGL_API) != EGL_TRUE) throw new IllegalStateException("EGL が OpenGL を描けない: " + error());
            MemorySegment attribs = a.allocateFrom(JAVA_INT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
                    EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE);
            MemorySegment config = a.allocate(JAVA_LONG), count = a.allocate(JAVA_INT);
            int ok = (int) eglChooseConfig.invokeExact(display, attribs.address(), config.address(), 1, count.address());
            if (ok != EGL_TRUE || count.get(JAVA_INT, 0) < 1) throw new IllegalStateException("EGL に OpenGL の窓の形が無い: " + error());
            return new Egl(display, config.get(JAVA_LONG, 0));
        } catch (Throwable t) {
            if (display != 0L) terminate(display);
            throw Wl.rethrow(t);
        }
    }

    /** OpenGL の関数の番地（EGL 1.5 は核の関数も返す。無ければ {@link MemorySegment#NULL}）。 */
    static MemorySegment proc(String name) {
        try (Arena a = Arena.ofConfined()) {
            long p = (long) eglGetProcAddress.invokeExact(a.allocateFrom(name).address());
            return p == 0L ? MemorySegment.NULL : MemorySegment.ofAddress(p);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 最後の EGL の誤りの番号（16 進）。 */
    static String error() {
        try {
            return "0x" + Integer.toHexString((int) eglGetError.invokeExact());
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    private static void terminate(long display) {
        try {
            int ok = (int) eglTerminate.invokeExact(display);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** EGL の画面を終える（その上のコンテキストと面は窓が先に消してある）。 */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        terminate(display);
    }
}
