package io.github.bulixengine.desktop.wayland.native_calls;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * Wayland のホストの呼び出しの部品（FFM。計画書 §3.8 BX-258）: {@code libwayland-client} の接続と物（proxy）の関数と、共有の画素に要る
 * libc の関数（{@code memfd_create}・{@code mmap} ほか）。ほかのライブラリは入れ子のクラスに分け、使うときに引く。64 ビットの Linux だけ
 * （ポインタは {@code long} で渡す）。関数の口は不変で、呼ぶのは {@link WaylandHandles} だけ。このクラスを初期化する（ライブラリを引く）のは
 * {@code WaylandWindowSystem#available()} で確かめてからにする。
 *
 * <p>要求は可変長の引数の {@code wl_proxy_marshal_flags} ではなく、{@code union wl_argument} の配列を渡す
 * {@code wl_proxy_marshal_array_flags}（libwayland 1.20 以降）で送り、出来事は物ごとの関数の表の代わりに 1 つの
 * {@code wl_dispatcher_func_t}（{@code wl_proxy_add_dispatcher}）で受ける（{@code WlConnection}）。</p>
 */
public final class Wl {
    private Wl() {}

    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup CLIENT = SymbolLookup.libraryLookup("libwayland-client.so.0", Arena.global());
    private static final SymbolLookup LIBC = LINKER.defaultLookup();

    static MethodHandle fn(SymbolLookup lib, String name, FunctionDescriptor d) {
        return LINKER.downcallHandle(lib.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), d);
    }

    static FunctionDescriptor j(MemoryLayout... args) { return FunctionDescriptor.of(JAVA_LONG, args); }
    static FunctionDescriptor i(MemoryLayout... args) { return FunctionDescriptor.of(JAVA_INT, args); }
    static FunctionDescriptor v(MemoryLayout... args) { return FunctionDescriptor.ofVoid(args); }

    // ---- libwayland-client: 接続
    static final MethodHandle wl_display_connect = fn(CLIENT, "wl_display_connect", j(JAVA_LONG));
    static final MethodHandle wl_display_disconnect = fn(CLIENT, "wl_display_disconnect", v(JAVA_LONG));
    static final MethodHandle wl_display_get_fd = fn(CLIENT, "wl_display_get_fd", i(JAVA_LONG));
    static final MethodHandle wl_display_roundtrip = fn(CLIENT, "wl_display_roundtrip", i(JAVA_LONG));
    static final MethodHandle wl_display_dispatch_pending = fn(CLIENT, "wl_display_dispatch_pending", i(JAVA_LONG));
    static final MethodHandle wl_display_prepare_read = fn(CLIENT, "wl_display_prepare_read", i(JAVA_LONG));
    static final MethodHandle wl_display_read_events = fn(CLIENT, "wl_display_read_events", i(JAVA_LONG));
    static final MethodHandle wl_display_cancel_read = fn(CLIENT, "wl_display_cancel_read", v(JAVA_LONG));
    static final MethodHandle wl_display_flush = fn(CLIENT, "wl_display_flush", i(JAVA_LONG));
    static final MethodHandle wl_display_get_error = fn(CLIENT, "wl_display_get_error", i(JAVA_LONG));
    static final MethodHandle wl_display_get_protocol_error = fn(CLIENT, "wl_display_get_protocol_error", i(JAVA_LONG, JAVA_LONG, JAVA_LONG));

    // ---- libwayland-client: 物
    static final MethodHandle wl_proxy_marshal_array_flags = fn(CLIENT, "wl_proxy_marshal_array_flags",
            j(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    static final MethodHandle wl_proxy_add_dispatcher = fn(CLIENT, "wl_proxy_add_dispatcher", i(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    static final MethodHandle wl_proxy_destroy = fn(CLIENT, "wl_proxy_destroy", v(JAVA_LONG));
    static final MethodHandle wl_proxy_get_version = fn(CLIENT, "wl_proxy_get_version", i(JAVA_LONG));
    static final MethodHandle wl_proxy_get_id = fn(CLIENT, "wl_proxy_get_id", i(JAVA_LONG));

    /** {@code wl_proxy_marshal_array_flags} の印: 送った後に物を壊す。 */
    public static final int MARSHAL_FLAG_DESTROY = 1;

    // ---- libc: 共有の画素（memfd）と待ち
    static final MethodHandle memfd_create = fn(LIBC, "memfd_create", i(JAVA_LONG, JAVA_INT));
    static final MethodHandle ftruncate = fn(LIBC, "ftruncate", i(JAVA_INT, JAVA_LONG));
    static final MethodHandle mmap = fn(LIBC, "mmap", j(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG));
    static final MethodHandle munmap = fn(LIBC, "munmap", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle close = fn(LIBC, "close", i(JAVA_INT));
    static final MethodHandle poll = fn(LIBC, "poll", i(JAVA_LONG, JAVA_LONG, JAVA_INT));
    static final MethodHandle eventfd = fn(LIBC, "eventfd", i(JAVA_INT, JAVA_INT));
    static final MethodHandle read = fn(LIBC, "read", j(JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle write = fn(LIBC, "write", j(JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle pipe = fn(LIBC, "pipe", i(JAVA_LONG));
    /** {@code eventfd} の旗: {@code EFD_CLOEXEC | EFD_NONBLOCK}。 */
    static final int EFD_FLAGS = 0x80000 | 0x800;

    static final int MFD_CLOEXEC = 1, MFD_ALLOW_SEALING = 2;
    static final int PROT_READ = 1, PROT_WRITE = 2, MAP_SHARED = 1, MAP_PRIVATE = 2;
    static final long MAP_FAILED = -1L;
    public static final short POLLIN = 1;

    /** {@code libEGL}（EGL 1.5。Mesa・libglvnd）と {@code libwayland-egl}（GL の窓を開くときだけ引く）。 */
    static final class Egl {
        private Egl() {}

        private static final SymbolLookup EGL = SymbolLookup.libraryLookup("libEGL.so.1", Arena.global());
        private static final SymbolLookup WL_EGL = SymbolLookup.libraryLookup("libwayland-egl.so.1", Arena.global());

        static final MethodHandle eglGetPlatformDisplay = fn(EGL, "eglGetPlatformDisplay", j(JAVA_INT, JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglInitialize = fn(EGL, "eglInitialize", i(JAVA_LONG, JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglTerminate = fn(EGL, "eglTerminate", i(JAVA_LONG));
        static final MethodHandle eglBindAPI = fn(EGL, "eglBindAPI", i(JAVA_INT));
        static final MethodHandle eglChooseConfig = fn(EGL, "eglChooseConfig", i(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG));
        static final MethodHandle eglCreateContext = fn(EGL, "eglCreateContext", j(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglDestroyContext = fn(EGL, "eglDestroyContext", i(JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglCreateWindowSurface = fn(EGL, "eglCreateWindowSurface", j(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglDestroySurface = fn(EGL, "eglDestroySurface", i(JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglMakeCurrent = fn(EGL, "eglMakeCurrent", i(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglGetCurrentContext = fn(EGL, "eglGetCurrentContext", j());
        static final MethodHandle eglSwapBuffers = fn(EGL, "eglSwapBuffers", i(JAVA_LONG, JAVA_LONG));
        static final MethodHandle eglSwapInterval = fn(EGL, "eglSwapInterval", i(JAVA_LONG, JAVA_INT));
        static final MethodHandle eglGetError = fn(EGL, "eglGetError", i());
        static final MethodHandle eglGetProcAddress = fn(EGL, "eglGetProcAddress", j(JAVA_LONG));
        static final MethodHandle wl_egl_window_create = fn(WL_EGL, "wl_egl_window_create", j(JAVA_LONG, JAVA_INT, JAVA_INT));
        static final MethodHandle wl_egl_window_resize = fn(WL_EGL, "wl_egl_window_resize", v(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        static final MethodHandle wl_egl_window_destroy = fn(WL_EGL, "wl_egl_window_destroy", v(JAVA_LONG));
        static final MethodHandle eglGetCurrentDisplay = fn(EGL, "eglGetCurrentDisplay", j());
        static final MethodHandle eglGetCurrentSurface = fn(EGL, "eglGetCurrentSurface", j(JAVA_INT));

        static final int EGL_PLATFORM_WAYLAND_KHR = 0x31D8, EGL_OPENGL_API = 0x30A2, EGL_NONE = 0x3038;
        static final int EGL_SURFACE_TYPE = 0x3033, EGL_WINDOW_BIT = 0x0004, EGL_RENDERABLE_TYPE = 0x3040, EGL_OPENGL_BIT = 0x0008;
        static final int EGL_RED_SIZE = 0x3024, EGL_GREEN_SIZE = 0x3023, EGL_BLUE_SIZE = 0x3022, EGL_ALPHA_SIZE = 0x3021;
        static final int EGL_CONTEXT_MAJOR_VERSION = 0x3098, EGL_CONTEXT_MINOR_VERSION = 0x30FB;
        static final int EGL_CONTEXT_OPENGL_PROFILE_MASK = 0x30FD, EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT = 0x1;
        static final int EGL_CONTEXT_OPENGL_FORWARD_COMPATIBLE = 0x31B0, EGL_TRUE = 1, EGL_DRAW = 0x3059;
    }

    /** {@code libwayland-cursor}（形の番号を受けないコンポジタでだけ引く）。 */
    static final class Cursor {
        private Cursor() {}

        private static final SymbolLookup LIB = SymbolLookup.libraryLookup("libwayland-cursor.so.0", Arena.global());

        static final MethodHandle load = fn(LIB, "wl_cursor_theme_load", j(JAVA_LONG, JAVA_INT, JAVA_LONG));
        static final MethodHandle destroy = fn(LIB, "wl_cursor_theme_destroy", v(JAVA_LONG));
        static final MethodHandle get = fn(LIB, "wl_cursor_theme_get_cursor", j(JAVA_LONG, JAVA_LONG));
        static final MethodHandle buffer = fn(LIB, "wl_cursor_image_get_buffer", j(JAVA_LONG));
    }

    /** {@code libxkbcommon}（キーボードの配列が届いたら引く）。 */
    static final class Xkb {
        private Xkb() {}

        private static final SymbolLookup LIB = SymbolLookup.libraryLookup("libxkbcommon.so.0", Arena.global());

        static final MethodHandle xkb_context_new = fn(LIB, "xkb_context_new", j(JAVA_INT));
        static final MethodHandle xkb_context_unref = fn(LIB, "xkb_context_unref", v(JAVA_LONG));
        static final MethodHandle xkb_keymap_new_from_string = fn(LIB, "xkb_keymap_new_from_string", j(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT));
        static final MethodHandle xkb_keymap_new_from_names = fn(LIB, "xkb_keymap_new_from_names", j(JAVA_LONG, JAVA_LONG, JAVA_INT));
        static final MethodHandle xkb_keymap_unref = fn(LIB, "xkb_keymap_unref", v(JAVA_LONG));
        static final MethodHandle xkb_keymap_key_repeats = fn(LIB, "xkb_keymap_key_repeats", i(JAVA_LONG, JAVA_INT));
        static final MethodHandle xkb_keymap_mod_get_index = fn(LIB, "xkb_keymap_mod_get_index", i(JAVA_LONG, JAVA_LONG));
        static final MethodHandle xkb_state_new = fn(LIB, "xkb_state_new", j(JAVA_LONG));
        static final MethodHandle xkb_state_unref = fn(LIB, "xkb_state_unref", v(JAVA_LONG));
        static final MethodHandle xkb_state_update_mask = fn(LIB, "xkb_state_update_mask",
            i(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        static final MethodHandle xkb_state_key_get_utf32 = fn(LIB, "xkb_state_key_get_utf32", i(JAVA_LONG, JAVA_INT));
        static final MethodHandle xkb_state_mod_index_is_active = fn(LIB, "xkb_state_mod_index_is_active", i(JAVA_LONG, JAVA_INT, JAVA_INT));

        static final int KEYMAP_FORMAT_TEXT_V1 = 1, STATE_MODS_EFFECTIVE = 1 << 3;
    }
}
