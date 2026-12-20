package io.github.bulixengine.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * Wayland のホストの呼び出しの部品（FFM。計画書 §3.8 M6j）: {@code libwayland-client} の接続と物（proxy）の関数と、共有の画素に要る
 * libc の関数（{@code memfd_create}・{@code mmap} ほか）。64 ビットの Linux だけ（ポインタは {@code long} で渡す）。関数の口は不変で、
 * このクラスを初期化する（ライブラリを引く）のは {@link WaylandWindowSystem#available()} で確かめてからにする。
 *
 * <p>要求は可変長の引数の {@code wl_proxy_marshal_flags} ではなく、{@code union wl_argument} の配列を渡す
 * {@code wl_proxy_marshal_array_flags}（libwayland 1.20 以降）で送り、出来事は物ごとの関数の表の代わりに 1 つの
 * {@code wl_dispatcher_func_t}（{@code wl_proxy_add_dispatcher}）で受ける（{@link WlConnection}）。</p>
 */
final class Wl {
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
    static final int MARSHAL_FLAG_DESTROY = 1;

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
    static final short POLLIN = 1;

    /** 例外をそのまま（検査例外は包んで）投げ直す。 */
    static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException(t);
    }
}
