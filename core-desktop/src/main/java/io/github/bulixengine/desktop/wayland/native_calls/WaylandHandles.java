package io.github.bulixengine.desktop.wayland.native_calls;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.desktop.gl.FfmGlApi;
import io.github.bulixengine.desktop.gl.GlFunctions;
import io.github.bulixengine.desktop.wayland.native_calls.Wl.Cursor;
import io.github.bulixengine.desktop.wayland.native_calls.Wl.Egl;
import io.github.bulixengine.desktop.wayland.native_calls.Wl.Xkb;
import io.github.bulixengine.gl.GlApi;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;

/**
 * Wayland のホストが呼ぶネイティブの関数の口（BX-389。{@code libwayland-client}・libc・EGL・{@code libwayland-cursor}・{@code libxkbcommon}。
 * 失敗を注入する試験は、継いで偽のコンポジタにする）。ほかのクラスは {@link Wl} の関数を直に呼ばない。作る関数は、作れなければ 0（ファイル記述子は
 * 負）を返す。消す関数は、消せなければ投げる。
 */
public class WaylandHandles {
    public static final WaylandHandles SHARED = new WaylandHandles();

    public WaylandHandles() { }

    /** 作ったスレッドだけが触る、ネイティブのメモリと受け口の区画。 */
    public Arena arena() { return Arena.ofConfined(); }

    // ------------------------------------------------------------------ 接続

    /** 名前 {@code name}（{@code null} なら {@code WAYLAND_DISPLAY} か {@code wayland-0}）のコンポジタへ繋ぐ。 */
    public long connect(String name) {
        try (Arena a = Arena.ofConfined()) {
            return get(Wl.wl_display_connect, name == null ? 0L : a.allocateFrom(name).address());
        }
    }

    public void disconnect(long display) { run(Wl.wl_display_disconnect, display); }

    public int roundtrip(long display) { return call(Wl.wl_display_roundtrip, display); }

    public int dispatchPending(long display) { return call(Wl.wl_display_dispatch_pending, display); }

    public int prepareRead(long display) { return call(Wl.wl_display_prepare_read, display); }

    public int readEvents(long display) { return call(Wl.wl_display_read_events, display); }

    public void cancelRead(long display) { run(Wl.wl_display_cancel_read, display); }

    public int flush(long display) { return call(Wl.wl_display_flush, display); }

    public int descriptor(long display) { return call(Wl.wl_display_get_fd, display); }

    /** 接続が切れていれば errno（切れていなければ 0）。 */
    public int error(long display) { return call(Wl.wl_display_get_error, display); }

    /** プロトコルの誤りの番号（interface の番地を {@code iface} へ、物の番号を {@code id} へ書く）。 */
    public int protocolError(long display, long iface, long id) {
        try {
            return (int) Wl.wl_display_get_protocol_error.invokeExact(display, iface, id);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ------------------------------------------------------------------ 物（proxy）

    /** 要求を送る。{@code newIface} が 0 でなければ作った物を返し、{@code flags} が {@link Wl#MARSHAL_FLAG_DESTROY} なら物を壊す。 */
    public long marshal(long proxy, int opcode, long newIface, int version, int flags, long args) {
        try {
            return (long) Wl.wl_proxy_marshal_array_flags.invokeExact(proxy, opcode, newIface, version, flags, args);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public boolean addDispatcher(long proxy, long dispatcher) {
        try {
            return (int) Wl.wl_proxy_add_dispatcher.invokeExact(proxy, dispatcher, 0L, 0L) == 0;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void destroyProxy(long proxy) { run(Wl.wl_proxy_destroy, proxy); }

    public int version(long proxy) { return call(Wl.wl_proxy_get_version, proxy); }

    // ------------------------------------------------------------------ ファイル記述子と、写したメモリ

    public int eventDescriptor() {
        try {
            return (int) Wl.eventfd.invokeExact(0, Wl.EFD_FLAGS);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** {@code bytes} バイトの、ほかのプロセスへ渡せるメモリ。 */
    public int sharedMemory(long bytes) {
        int fd;
        try (Arena a = Arena.ofConfined()) {
            fd = (int) Wl.memfd_create.invokeExact(a.allocateFrom("bulix-shm").address(), Wl.MFD_CLOEXEC);
            if (fd < 0 || (int) Wl.ftruncate.invokeExact(fd, bytes) == 0) return fd;
        } catch (Throwable t) {
            throw rethrow(t);
        }
        closeDescriptor(fd);
        return -1;
    }

    /** 読む側と書く側の 2 つの記述子を {@code pair} へ書く。 */
    public boolean pipe(long pair) { return call(Wl.pipe, pair) == 0; }

    public void closeDescriptor(int fd) {
        int r;
        try {
            r = (int) Wl.close.invokeExact(fd);
        } catch (Throwable t) {
            throw rethrow(t);
        }
        done("close", r == 0);
    }

    /** {@code fd} の頭の {@code bytes} バイトをメモリへ写す（{@code writable} ならほかのプロセスと共有して書く）。 */
    public long map(int fd, long bytes, boolean writable) {
        try {
            long at = (long) Wl.mmap.invokeExact(0L, bytes, writable ? Wl.PROT_READ | Wl.PROT_WRITE : Wl.PROT_READ,
                    writable ? Wl.MAP_SHARED : Wl.MAP_PRIVATE, fd, 0L);
            return at == Wl.MAP_FAILED ? 0L : at;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void unmap(long at, long bytes) {
        int r;
        try {
            r = (int) Wl.munmap.invokeExact(at, bytes);
        } catch (Throwable t) {
            throw rethrow(t);
        }
        done("munmap", r == 0);
    }

    public int poll(long descriptors, long count, int timeoutMs) {
        try {
            return (int) Wl.poll.invokeExact(descriptors, count, timeoutMs);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public long read(int fd, long at, long bytes) { return transfer(Wl.read, fd, at, bytes); }

    public long write(int fd, long at, long bytes) { return transfer(Wl.write, fd, at, bytes); }

    // ------------------------------------------------------------------ EGL・GL

    public long eglDisplay(long wlDisplay) {
        try {
            return (long) Egl.eglGetPlatformDisplay.invokeExact(Egl.EGL_PLATFORM_WAYLAND_KHR, wlDisplay, 0L);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public boolean eglInitialize(long display) {
        try (Arena a = Arena.ofConfined()) {
            long version = a.allocate(JAVA_INT, 2).address();
            return (int) Egl.eglInitialize.invokeExact(display, version, version + 4) == Egl.EGL_TRUE;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void eglTerminate(long display) { done("eglTerminate", call(Egl.eglTerminate, display) == Egl.EGL_TRUE); }

    /** 窓に OpenGL で描く形。 */
    public long eglConfig(long display) {
        try (Arena a = Arena.ofConfined()) {
            if ((int) Egl.eglBindAPI.invokeExact(Egl.EGL_OPENGL_API) != Egl.EGL_TRUE) return 0L;
            MemorySegment attribs = a.allocateFrom(JAVA_INT, Egl.EGL_SURFACE_TYPE, Egl.EGL_WINDOW_BIT, Egl.EGL_RENDERABLE_TYPE, Egl.EGL_OPENGL_BIT,
                    Egl.EGL_RED_SIZE, 8, Egl.EGL_GREEN_SIZE, 8, Egl.EGL_BLUE_SIZE, 8, Egl.EGL_ALPHA_SIZE, 8, Egl.EGL_NONE);
            MemorySegment config = a.allocate(JAVA_LONG), count = a.allocate(JAVA_INT);
            int ok = (int) Egl.eglChooseConfig.invokeExact(display, attribs.address(), config.address(), 1, count.address());
            return ok != Egl.EGL_TRUE || count.get(JAVA_INT, 0) < 1 ? 0L : config.get(JAVA_LONG, 0);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** 面 {@code surface} に付ける {@code wl_egl_window}。 */
    public long createEglWindow(long surface, int width, int height) {
        try {
            return (long) Egl.wl_egl_window_create.invokeExact(surface, width, height);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void resizeEglWindow(long window, int width, int height) {
        try {
            Egl.wl_egl_window_resize.invokeExact(window, width, height, 0, 0);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void destroyEglWindow(long window) { run(Egl.wl_egl_window_destroy, window); }

    /** OpenGL 3.2 core（前方互換）のコンテキスト。 */
    public long createContext(long display, long config) {
        try (Arena a = Arena.ofConfined()) {
            var attribs = a.allocateFrom(JAVA_INT, Egl.EGL_CONTEXT_MAJOR_VERSION, 3, Egl.EGL_CONTEXT_MINOR_VERSION, 2,
                    Egl.EGL_CONTEXT_OPENGL_PROFILE_MASK, Egl.EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT,
                    Egl.EGL_CONTEXT_OPENGL_FORWARD_COMPATIBLE, Egl.EGL_TRUE, Egl.EGL_NONE);
            return (long) Egl.eglCreateContext.invokeExact(display, config, 0L, attribs.address());
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void destroyContext(long display, long context) { done("eglDestroyContext", call(Egl.eglDestroyContext, display, context) == Egl.EGL_TRUE); }

    public long createSurface(long display, long config, long window) {
        try {
            return (long) Egl.eglCreateWindowSurface.invokeExact(display, config, window, 0L);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void destroySurface(long display, long surface) { done("eglDestroySurface", call(Egl.eglDestroySurface, display, surface) == Egl.EGL_TRUE); }

    /** コンテキストと面を現在にする（0 なら外す）。 */
    public boolean makeCurrent(long display, long surface, long context) {
        try {
            return (int) Egl.eglMakeCurrent.invokeExact(display, surface, surface, context) == Egl.EGL_TRUE;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public long currentContext() {
        try {
            return (long) Egl.eglGetCurrentContext.invokeExact();
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public long currentDisplay() {
        try {
            return (long) Egl.eglGetCurrentDisplay.invokeExact();
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public long currentSurface() {
        try {
            return (long) Egl.eglGetCurrentSurface.invokeExact(Egl.EGL_DRAW);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void swapInterval(long display, int interval) {
        try {
            int ok = (int) Egl.eglSwapInterval.invokeExact(display, interval);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void swapBuffers(long display, long surface) { call(Egl.eglSwapBuffers, display, surface); }

    /** 最後の EGL の誤りの番号（16 進）。 */
    public String eglError() {
        try {
            return "0x" + Integer.toHexString((int) Egl.eglGetError.invokeExact());
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** 現在のコンテキストの GL の口（受け渡しの面は {@code arena} に取る）。OpenGL 3.2 に満たなければ投げる。 */
    public GlApi openGl(Arena arena) {
        GlFunctions functions = new GlFunctions(WaylandHandles::proc);
        if (!functions.has("glBlitFramebuffer")) throw new IllegalStateException("OpenGL 3.2 の関数が無い: " + functions.missing());
        FfmGlApi gl = new FfmGlApi(functions, arena);
        if (!gl.version(3, 2)) throw new IllegalStateException("OpenGL 3.2 に満たない: " + gl.describe());
        return gl;
    }

    /** OpenGL の関数の番地（EGL 1.5 は核の関数も返す。無ければ {@code MemorySegment#NULL}）。 */
    static MemorySegment proc(String name) {
        try (Arena a = Arena.ofConfined()) {
            return MemorySegment.ofAddress(get(Egl.eglGetProcAddress, a.allocateFrom(name).address()));
        }
    }

    // ------------------------------------------------------------------ ポインタの形のテーマ

    /** 既定の XCursor のテーマ（画素の大きさ {@code size}）。 */
    public long loadTheme(int size, long shm) {
        try {
            return (long) Cursor.load.invokeExact(0L, size, shm);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void destroyTheme(long theme) { run(Cursor.destroy, theme); }

    /** テーマの中の形 {@code name}（{@code struct wl_cursor}。テーマが持つ）。 */
    public long cursor(long theme, String name) {
        try (Arena a = Arena.ofConfined()) {
            return (long) Cursor.get.invokeExact(theme, a.allocateFrom(name).address());
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** 形の画像の {@code wl_buffer}（テーマが持つ）。 */
    public long cursorBuffer(long image) { return get(Cursor.buffer, image); }

    // ------------------------------------------------------------------ キーボードの配列

    public long newKeyContext() {
        try {
            return (long) Xkb.xkb_context_new.invokeExact(0);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void freeKeyContext(long context) { run(Xkb.xkb_context_unref, context); }

    /** XKB の文字の形 {@code text} の配列。 */
    public long newKeymap(long context, String text) {
        try (Arena a = Arena.ofConfined()) {
            return (long) Xkb.xkb_keymap_new_from_string.invokeExact(context, a.allocateFrom(text).address(), Xkb.KEYMAP_FORMAT_TEXT_V1, 0);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** 名前 {@code layout}（例 {@code us}）の配列。 */
    public long newKeymapOfLayout(long context, String layout) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment names = a.allocate(40, 8); // struct xkb_rule_names { rules, model, layout, variant, options }
            names.set(JAVA_LONG, 16, a.allocateFrom(layout).address());
            return (long) Xkb.xkb_keymap_new_from_names.invokeExact(context, names.address(), 0);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public void freeKeymap(long keymap) { run(Xkb.xkb_keymap_unref, keymap); }

    public long newKeyState(long keymap) { return get(Xkb.xkb_state_new, keymap); }

    public void freeKeyState(long state) { run(Xkb.xkb_state_unref, state); }

    /** 修飾キー {@code name} の番号（無ければ負）。 */
    public int modIndex(long keymap, String name) {
        try (Arena a = Arena.ofConfined()) {
            return call(Xkb.xkb_keymap_mod_get_index, keymap, a.allocateFrom(name).address());
        }
    }

    public void updateMods(long state, int depressed, int latched, int locked, int group) {
        try {
            int changed = (int) Xkb.xkb_state_update_mask.invokeExact(state, depressed, latched, locked, 0, 0, group);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public boolean modActive(long state, int index) {
        try {
            return (int) Xkb.xkb_state_mod_index_is_active.invokeExact(state, index, Xkb.STATE_MODS_EFFECTIVE) > 0;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** xkb の番号のキーが今の修飾で打つ文字（無ければ 0）。 */
    public int codePoint(long state, int key) {
        try {
            return (int) Xkb.xkb_state_key_get_utf32.invokeExact(state, key);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public boolean keyRepeats(long keymap, int key) {
        try {
            return (int) Xkb.xkb_keymap_key_repeats.invokeExact(keymap, key) != 0;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ------------------------------------------------------------------

    /** 例外をそのまま（検査例外は包んで）投げ直す。 */
    public static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException(t);
    }

    private static void done(String name, boolean ok) {
        if (!ok) throw new IllegalStateException(name + " に失敗した");
    }

    private static void run(MethodHandle fn, long a) {
        try {
            fn.invokeExact(a);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    private static int call(MethodHandle fn, long a) {
        try {
            return (int) fn.invokeExact(a);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    private static int call(MethodHandle fn, long a, long b) {
        try {
            return (int) fn.invokeExact(a, b);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    private static long get(MethodHandle fn, long a) {
        try {
            return (long) fn.invokeExact(a);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    private static long transfer(MethodHandle fn, int fd, long at, long bytes) {
        try {
            return (long) fn.invokeExact(fd, at, bytes);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }
}
