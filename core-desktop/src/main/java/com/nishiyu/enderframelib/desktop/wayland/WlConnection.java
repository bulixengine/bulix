package com.nishiyu.enderframelib.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Map;

/**
 * Wayland の接続 1 つ（FFM。計画書 §3.8 M6j）: {@code wl_display} と、作った物（proxy）ごとの interface と受け手。要求は
 * {@link #req} で引数を詰めて送り、出来事は全ての物に付けた 1 つの {@code wl_dispatcher_func_t}（upcall）が受けて、物の受け手へ
 * {@link WlEvent} で渡す。待つのは {@code wl_display_prepare_read} → {@code poll} → {@code wl_display_read_events} の作法で行う。
 *
 * <p>接続を作ったスレッドだけが触る（出来事はそのスレッドの {@link #dispatch}・{@link #roundtrip}・{@link #waitFor} の中で届く）。
 * 受け手の中の例外は JVM を落とすので受けて持ち、出来事を配った後に投げ直す。プロトコルの誤りで接続が切れたら、
 * 誤った interface と番号を言って投げる。</p>
 */
final class WlConnection implements AutoCloseable {

    /** 物の出来事の受け手。 */
    @FunctionalInterface
    interface Listener {
        void event(long proxy, int opcode, WlEvent event) throws Throwable;
    }

    private record Proxy(WlInterface iface, Listener listener) {}

    /** upcall の形（{@code int (*)(const void *impl, void *proxy, uint32_t opcode, const struct wl_message *, union wl_argument *)}）。 */
    @FunctionalInterface
    private interface Dispatcher {
        int call(long impl, long proxy, int opcode, long message, long args);
    }

    private final Arena arena = Arena.ofConfined();
    private final WlInterfaces interfaces;
    private final long display;
    private final MemorySegment dispatcher;
    private final Map<Long, Proxy> proxies = new HashMap<>();
    private final WlEvent event = new WlEvent();
    private final Req req = new Req();
    /** {@code poll} に渡す 2 つの {@code pollfd}（接続と、起こす合図）。 */
    private final MemorySegment pollFd = arena.allocate(16, 4);
    /** 起こす合図の {@code eventfd}（M6a-1。{@link #wake} はどのスレッドからも書く。作れなければ -1 で、接続だけを待つ）。 */
    private final int wakeFd;
    /** 閉じたか（閉じた後の {@link #wake} は何もしない。窓は閉じる前に知らせの口を外す）。 */
    private volatile boolean closed;
    private Throwable failure;

    private WlConnection(long display) {
        this.display = display;
        int fd;
        try {
            fd = (int) Wl.eventfd.invokeExact(0, Wl.EFD_FLAGS);
        } catch (Throwable t) {
            fd = -1;
        }
        this.wakeFd = fd;
        this.interfaces = new WlInterfaces(WlProtocol.ALL, arena);
        try {
            Dispatcher d = this::onEvent;
            var target = MethodHandles.lookup().findVirtual(Dispatcher.class, "call",
                    MethodType.methodType(int.class, long.class, long.class, int.class, long.class, long.class)).bindTo(d);
            this.dispatcher = Linker.nativeLinker().upcallStub(target,
                    FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG), arena);
        } catch (ReflectiveOperationException e) {
            arena.close();
            throw new IllegalStateException(e);
        }
    }

    /** 名前 {@code name}（{@code null} なら {@code WAYLAND_DISPLAY} か {@code wayland-0}）のコンポジタへ繋ぐ。繋げなければ投げる。 */
    static WlConnection connect(String name) {
        long d;
        try (Arena a = Arena.ofConfined()) {
            d = (long) Wl.wl_display_connect.invokeExact(name == null ? 0L : a.allocateFrom(name).address());
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
        if (d == 0L) throw new IllegalStateException("Wayland のコンポジタに繋げない（" + (name != null ? name : "WAYLAND_DISPLAY") + "）");
        return new WlConnection(d);
    }

    long display() {
        return display;
    }

    /** {@code wl_display} の物の上に要求を詰める（{@code wl_display} は受け手を持たない。出来事は libwayland が受ける）。 */
    Req display(int opcode) {
        return req.start(display, WlProtocol.WL_DISPLAY, 1, opcode);
    }

    /** 物 {@code proxy} の要求 {@code opcode} の引数を詰め始める（物の版が要求の版より古ければ投げる）。 */
    Req req(long proxy, int opcode) {
        Proxy p = proxies.get(proxy);
        if (p == null) throw new IllegalArgumentException("この接続の物でない（壊した後か）: 0x" + Long.toHexString(proxy));
        return req.start(proxy, p.iface(), version(proxy), opcode);
    }

    /** 物の版。 */
    int version(long proxy) {
        try {
            return (int) Wl.wl_proxy_get_version.invokeExact(proxy);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 出来事で届いた新しい物（{@code n} の引数）に受け手を付ける。 */
    void listen(long proxy, WlInterface iface, Listener listener) {
        try {
            int r = (int) Wl.wl_proxy_add_dispatcher.invokeExact(proxy, dispatcher.address(), 0L, 0L);
            if (r != 0) throw new IllegalStateException(iface.name() + " に受け手を付けられない");
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
        proxies.put(proxy, new Proxy(iface, listener));
    }

    /** 壊す要求の無い物（{@code wl_callback} ほか）を手元で壊す。 */
    void destroyProxy(long proxy) {
        if (proxy == 0L) return;
        proxies.remove(proxy);
        try {
            Wl.wl_proxy_destroy.invokeExact(proxy);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 物の要求の引数を詰めて送る口（1 つを使い回す。詰め終えたら {@link #send}・{@link #create}・{@link #destroy} のどれかで送る）。 */
    final class Req {
        private final MemorySegment args = arena.allocate(8L * 16, 8);
        /** 文字列の引数の置き場（文字列を詰めた要求だけが作り、送ったら閉じる）。 */
        private Arena strings;
        private boolean open;
        private long proxy;
        private WlInterface iface;
        private WlMessage message;
        private int opcode, n;

        private Req start(long proxy, WlInterface iface, int version, int opcode) {
            if (open) throw new IllegalStateException("前の要求を送っていない: " + message.name());
            WlMessage m = iface.request(opcode);
            if (m.since() > version) {
                throw new IllegalStateException(iface.name() + "." + m.name() + " は版 " + m.since() + " から（この物は版 " + version + "）");
            }
            this.proxy = proxy;
            this.iface = iface;
            this.message = m;
            this.opcode = opcode;
            this.n = 0;
            this.open = true;
            return this;
        }

        private Req put(char type, long bits) {
            if (n >= message.argCount() || message.argType(n) != type) {
                char want = n < message.argCount() ? message.argType(n) : '-';
                finish();
                throw new IllegalArgumentException(iface.name() + "." + message.name() + " の引数 " + n + " は " + want + "（" + type + " を渡した）");
            }
            args.set(JAVA_LONG, 8L * n++, bits);
            return this;
        }

        Req i(int v) { return put('i', v); }
        Req u(int v) { return put('u', v & 0xFFFFFFFFL); }
        Req f(double v) { return put('f', Math.round(v * 256.0)); }
        Req h(int fd) { return put('h', fd); }
        Req o(long proxy) { return put('o', proxy); }
        Req n() { return put('n', 0L); }
        Req s(String v) {
            if (v == null) return put('s', 0L);
            if (strings == null) strings = Arena.ofConfined();
            return put('s', strings.allocateFrom(v).address());
        }

        /** 新しい物を作らない要求を送る。 */
        void send() {
            marshal(0L, 0, 0);
        }

        /** 新しい物（{@code n}）を作る要求を送り、受け手を付けて返す（版は物の版。{@code wl_registry.bind} は求めた版）。 */
        long create(WlInterface newIface, int newVersion, Listener listener) {
            long p = marshal(interfaces.address(newIface), newVersion, 0);
            if (p == 0L) throw new IllegalStateException(iface.name() + "." + message.name() + " で " + newIface.name() + " を作れない");
            listen(p, newIface, listener);
            return p;
        }

        /** 壊す要求を送り、物を壊す。 */
        void destroy() {
            proxies.remove(proxy);
            marshal(0L, 0, Wl.MARSHAL_FLAG_DESTROY);
        }

        private long marshal(long newIface, int version, int flags) {
            try {
                if (n != message.argCount()) {
                    throw new IllegalArgumentException(iface.name() + "." + message.name() + " の引数は " + message.argCount() + "（" + n + " 個詰めた）");
                }
                return (long) Wl.wl_proxy_marshal_array_flags.invokeExact(proxy, opcode, newIface, version, flags, args.address());
            } catch (Throwable t) {
                throw Wl.rethrow(t);
            } finally {
                finish();
            }
        }

        private void finish() {
            open = false;
            if (strings != null) strings.close();
            strings = null;
        }
    }

    /** {@code wl_registry} を作る（受け手は {@code listener}）。 */
    long registry(Listener listener) {
        return display(WlProtocol.WL_DISPLAY_GET_REGISTRY).n().create(WlProtocol.WL_REGISTRY, 1, listener);
    }

    /** 送っていない要求を送り、溜まった出来事を全て配る（待たない）。 */
    void dispatch() {
        waitFor(0);
    }

    /** 要求を全て送り、コンポジタが全てを処理して出来事を返し終えるまで待つ。 */
    void roundtrip() {
        int r;
        try {
            r = (int) Wl.wl_display_roundtrip.invokeExact(display);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
        afterDispatch(r);
    }

    /**
     * 要求を送り、出来事が来るか {@code timeoutMs} が過ぎるまで待って配る（{@code 0} は待たない）。出来事が来たか。
     */
    boolean waitFor(long timeoutMs) {
        try {
            while ((int) Wl.wl_display_prepare_read.invokeExact(display) != 0) {
                afterDispatch((int) Wl.wl_display_dispatch_pending.invokeExact(display));
            }
            int flushed = (int) Wl.wl_display_flush.invokeExact(display);
            pollFd.set(JAVA_INT, 0, (int) Wl.wl_display_get_fd.invokeExact(display));
            pollFd.set(JAVA_SHORT, 4, Wl.POLLIN);
            pollFd.set(JAVA_SHORT, 6, (short) 0);
            pollFd.set(JAVA_INT, 8, wakeFd);
            pollFd.set(JAVA_SHORT, 12, Wl.POLLIN);
            pollFd.set(JAVA_SHORT, 14, (short) 0);
            long count = wakeFd >= 0 ? 2L : 1L;
            int ready = (int) Wl.poll.invokeExact(pollFd.address(), count, (int) Math.max(0, Math.min(Integer.MAX_VALUE, timeoutMs)));
            boolean readable = ready > 0 && (pollFd.get(JAVA_SHORT, 6) & Wl.POLLIN) != 0;
            if (ready > 0 && wakeFd >= 0 && (pollFd.get(JAVA_SHORT, 14) & Wl.POLLIN) != 0) {
                try (Arena a = Arena.ofConfined()) { // 合図を読んで下ろす（溜まった回数は 1 回にまとまる）
                    long n = (long) Wl.read.invokeExact(wakeFd, a.allocate(8, 8).address(), 8L);
                }
            }
            if (readable) {
                int r = (int) Wl.wl_display_read_events.invokeExact(display);
            } else {
                Wl.wl_display_cancel_read.invokeExact(display);
            }
            int got = (int) Wl.wl_display_dispatch_pending.invokeExact(display);
            afterDispatch(got);
            return got > 0;
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 配った後: 受け手の例外とプロトコルの誤りを投げる。 */
    private void afterDispatch(int result) {
        Throwable t = failure;
        if (t != null) {
            failure = null;
            throw Wl.rethrow(t);
        }
        if (result < 0) checkError();
    }

    /** 接続が誤りで切れていれば投げる。 */
    void checkError() {
        try {
            int err = (int) Wl.wl_display_get_error.invokeExact(display);
            if (err == 0) return;
            try (Arena a = Arena.ofConfined()) {
                MemorySegment ifacePtr = a.allocate(JAVA_LONG), id = a.allocate(JAVA_INT);
                int code = (int) Wl.wl_display_get_protocol_error.invokeExact(display, ifacePtr.address(), id.address());
                long ip = ifacePtr.get(JAVA_LONG, 0);
                String name = ip == 0L ? null : MemorySegment.ofAddress(MemorySegment.ofAddress(ip).reinterpret(8).get(JAVA_LONG, 0))
                        .reinterpret(256).getString(0);
                throw new IllegalStateException(name == null ? "Wayland の接続が切れた（errno " + err + "）"
                        : "Wayland のプロトコルの誤り: " + name + "@" + id.get(JAVA_INT, 0) + " の誤り " + code);
            }
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** upcall: 物の受け手へ渡す（受け手の例外は持って、配った後に投げ直す）。 */
    private int onEvent(long impl, long proxy, int opcode, long message, long args) {
        try {
            deliver(proxy, opcode, args);
        } catch (Throwable t) {
            if (failure == null) failure = t;
        }
        return 0;
    }

    /** 出来事を物の受け手へ渡す（試験は組み立てた引数の配列で直に呼ぶ）。 */
    void deliver(long proxy, int opcode, long args) throws Throwable {
        Proxy p = proxies.get(proxy);
        if (p == null) return; // 壊した物へ遅れて届いた出来事
        p.listener().event(proxy, opcode, event.at(p.iface().event(opcode), args));
    }

    /**
     * 待っている {@link #waitFor} を起こす（M6a-1。どのスレッドから呼んでもよい。待つ前に呼んだ分も残り、次の待ちがすぐ戻る）。
     */
    void wake() {
        if (wakeFd < 0 || closed) return;
        try (Arena a = Arena.ofConfined()) {
            MemorySegment one = a.allocate(8, 8);
            one.set(java.lang.foreign.ValueLayout.JAVA_LONG, 0, 1L);
            long n = (long) Wl.write.invokeExact(wakeFd, one.address(), 8L);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    @Override
    public void close() {
        if (!arena.scope().isAlive()) return;
        proxies.clear();
        closed = true;
        if (wakeFd >= 0) {
            try {
                int r = (int) Wl.close.invokeExact(wakeFd);
            } catch (Throwable t) {
                throw Wl.rethrow(t);
            }
        }
        try {
            Wl.wl_display_disconnect.invokeExact(display);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        } finally {
            arena.close();
        }
    }
}
