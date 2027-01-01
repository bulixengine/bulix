package io.github.bulixengine.desktop.wayland.wire_protocol;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.desktop.wayland.native_calls.Wl;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Map;

/**
 * Wayland の接続 1 つ（FFM。計画書 §3.8 BX-258）: {@code wl_display} と、作った物（proxy）ごとの interface と受け手。要求は
 * {@link #req} で引数を詰めて送り、出来事は全ての物に付けた 1 つの {@code wl_dispatcher_func_t}（upcall）が受けて、物の受け手へ
 * {@link WlEvent} で渡す。待つのは {@code wl_display_prepare_read} → {@code poll} → {@code wl_display_read_events} の作法で行う。
 *
 * <p>接続を作ったスレッドだけが触る（出来事はそのスレッドの {@link #dispatch}・{@link #roundtrip}・{@link #waitFor} の中で届く）。
 * 受け手の中の例外は JVM を落とすので受けて持ち、出来事を配った後に投げ直す。プロトコルの誤りで接続が切れたら、
 * 誤った interface と番号を言って投げる。</p>
 *
 * <p>作った物の持ち主は接続（BX-389）: 窓や席が先に壊さなかった物は、切る前に手元で壊す（libwayland は切るときに物を返さない）。</p>
 */
public final class WlConnection implements AutoCloseable {

    /** 物の出来事の受け手。 */
    @FunctionalInterface
    public interface Listener {
        void event(long proxy, int opcode, WlEvent event) throws Throwable;
    }

    /** この接続の物 1 つ。 */
    private final class Proxy implements AutoCloseable {
        final long address;
        final WlInterface iface;
        final Listener listener;
        /** 壊す要求（{@link #req} に詰めてある）を送って壊すか。偽なら手元だけで壊す。 */
        boolean byRequest;

        Proxy(long address, WlInterface iface, Listener listener) {
            this.address = address;
            this.iface = iface;
            this.listener = listener;
        }

        @Override
        public void close() {
            proxies.remove(address);
            if (byRequest) req.marshal(0L, 0, Wl.MARSHAL_FLAG_DESTROY);
            else handles.destroyProxy(address);
        }
    }

    /** upcall の形（{@code int (*)(const void *impl, void *proxy, uint32_t opcode, const struct wl_message *, union wl_argument *)}）。 */
    @FunctionalInterface
    private interface Dispatcher {
        int call(long impl, long proxy, int opcode, long message, long args);
    }

    private final WaylandHandles handles;
    private final OwnedResources mine = new OwnedResources();
    /** 作った物（proxy）。接続を切る前に全て壊す。 */
    private final OwnedResources objects;
    private final Arena arena;
    private final WlInterfaces interfaces;
    private final long display;
    private final MemorySegment dispatcher;
    private final Map<Long, Proxy> proxies = new HashMap<>();
    private final WlEvent event = new WlEvent();
    private final Req req;
    /** {@code poll} に渡す 2 つの {@code pollfd}（接続と、起こす合図）。 */
    private final MemorySegment pollFd;
    /** 起こす合図の {@code eventfd}（BX-338。作れなければ -1 で、接続だけを待つ）。{@link #wake} はどのスレッドからも書くので、消すのと同じ鍵で使う。 */
    private final Object waking = new Object();
    private int wakeFd;
    private Throwable failure;

    /** 名前 {@code name}（{@code null} なら {@code WAYLAND_DISPLAY} か {@code wayland-0}）のコンポジタへ繋ぐ。繋げなければ投げる。 */
    public WlConnection(WaylandHandles handles, String name) {
        this.handles = handles;
        try {
            this.arena = mine.own(handles.arena());
            long d = display = handles.connect(name);
            if (d == 0L) throw new IllegalStateException("Wayland のコンポジタに繋げない（" + (name != null ? name : "WAYLAND_DISPLAY") + "）");
            mine.own(() -> handles.disconnect(d));
            this.pollFd = arena.allocate(16, 4);
            this.req = new Req(arena.allocate(8L * 16, 8));
            this.interfaces = new WlInterfaces(WlProtocol.ALL, arena);
            Dispatcher onEvent = this::onEvent;
            var target = MethodHandles.lookup().findVirtual(Dispatcher.class, "call",
                    MethodType.methodType(int.class, long.class, long.class, int.class, long.class, long.class)).bindTo(onEvent);
            this.dispatcher = Linker.nativeLinker().upcallStub(target,
                    FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG), arena);
            this.wakeFd = handles.eventDescriptor();
            if (wakeFd >= 0) mine.own(this::stopWaking);
            this.objects = mine.own(new OwnedResources());
        } catch (Throwable t) {
            mine.closeAfter(t);
            throw WaylandHandles.rethrow(t);
        }
    }

    public WaylandHandles handles() {
        return handles;
    }

    /** 今のスレッドが接続を作ったスレッドでなければ投げる（ほかのスレッドから閉じると、途中まで消えた接続が残る）。 */
    public void requireOwnThread() {
        if (!pollFd.isAccessibleBy(Thread.currentThread())) throw new WrongThreadException("Wayland の窓は、開いたスレッドで閉じる");
    }

    public long display() {
        return display;
    }

    /** {@code wl_display} の物の上に要求を詰める（{@code wl_display} は受け手を持たない。出来事は libwayland が受ける）。 */
    Req display(int opcode) {
        return req.start(display, WlProtocol.WL_DISPLAY, 1, opcode);
    }

    /** 物 {@code proxy} の要求 {@code opcode} の引数を詰め始める（物の版が要求の版より古ければ投げる）。 */
    public Req req(long proxy, int opcode) {
        Proxy p = proxies.get(proxy);
        if (p == null) throw new IllegalArgumentException("この接続の物でない（壊した後か）: 0x" + Long.toHexString(proxy));
        return req.start(proxy, p.iface, version(proxy), opcode);
    }

    /** 物の版。 */
    public int version(long proxy) {
        return handles.version(proxy);
    }

    /** 出来事で届いた新しい物（{@code n} の引数）に受け手を付け、持ち主になる（付けられなければ壊して投げる）。 */
    public void listen(long proxy, WlInterface iface, Listener listener) {
        Proxy p = objects.own(new Proxy(proxy, iface, listener));
        proxies.put(proxy, p);
        try {
            if (!handles.addDispatcher(proxy, dispatcher.address())) throw new IllegalStateException(iface.name() + " に受け手を付けられない");
        } catch (RuntimeException | Error e) {
            OwnedResources undo = new OwnedResources();
            undo.own(() -> objects.release(p));
            undo.closeAfter(e);
            throw e;
        }
    }

    /** 壊す要求の無い物（{@code wl_callback} ほか）を手元で壊す（0 と、もう壊した物なら何もしない）。 */
    public void destroyProxy(long proxy) {
        objects.release(proxies.get(proxy));
    }

    /** 物 {@code proxy} を、{@code owner} が閉じるときに要求 {@code destroy} で壊す。{@code proxy} を返す。 */
    public long owned(OwnedResources owner, long proxy, int destroy) {
        owner.own(() -> req(proxy, destroy).destroy());
        return proxy;
    }

    /** 物の要求の引数を詰めて送る口（1 つを使い回す。詰め終えたら {@link #send}・{@link #create}・{@link #destroy} のどれかで送る）。 */
    public final class Req {
        private final MemorySegment args;
        /** 文字列の引数の置き場（文字列を詰めた要求だけが作り、送ったら閉じる）。 */
        private Arena strings;
        private boolean open;
        private long proxy;
        private WlInterface iface;
        private WlMessage message;
        private int opcode, n;

        private Req(MemorySegment args) {
            this.args = args;
        }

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

        public Req i(int v) { return put('i', v); }
        public Req u(int v) { return put('u', v & 0xFFFFFFFFL); }
        Req f(double v) { return put('f', Math.round(v * 256.0)); }
        public Req h(int fd) { return put('h', fd); }
        public Req o(long proxy) { return put('o', proxy); }
        public Req n() { return put('n', 0L); }
        public Req s(String v) {
            if (v == null) return put('s', 0L);
            if (strings == null) strings = Arena.ofConfined();
            return put('s', strings.allocateFrom(v).address());
        }

        /** 新しい物を作らない要求を送る。 */
        public void send() {
            marshal(0L, 0, 0);
        }

        /** 新しい物（{@code n}）を作る要求を送り、受け手を付けて返す（版は物の版。{@code wl_registry.bind} は求めた版）。 */
        public long create(WlInterface newIface, int newVersion, Listener listener) {
            long p = marshal(interfaces.address(newIface), newVersion, 0);
            if (p == 0L) throw new IllegalStateException(iface.name() + "." + message.name() + " で " + newIface.name() + " を作れない");
            listen(p, newIface, listener);
            return p;
        }

        /** 壊す要求を送り、物を壊す。 */
        public void destroy() {
            Proxy p = proxies.get(proxy);
            p.byRequest = true;
            objects.release(p);
        }

        private long marshal(long newIface, int version, int flags) {
            try {
                if (n != message.argCount()) {
                    throw new IllegalArgumentException(iface.name() + "." + message.name() + " の引数は " + message.argCount() + "（" + n + " 個詰めた）");
                }
                return handles.marshal(proxy, opcode, newIface, version, flags, args.address());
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
    public long registry(Listener listener) {
        return display(WlProtocol.WL_DISPLAY_GET_REGISTRY).n().create(WlProtocol.WL_REGISTRY, 1, listener);
    }

    /** 送っていない要求を送り、溜まった出来事を全て配る（待たない）。 */
    public void dispatch() {
        waitFor(0);
    }

    /** 溜めた要求を送る（出来事は配らない。切れた接続では何もしない: 次に出来事を配るときに投げる）。 */
    public void flush() {
        handles.flush(display);
    }

    /** 要求を全て送り、コンポジタが全てを処理して出来事を返し終えるまで待つ。 */
    public void roundtrip() {
        afterDispatch(handles.roundtrip(display));
    }

    /**
     * 要求を送り、出来事が来るか {@code timeoutMs} が過ぎるまで待って配る（{@code 0} は待たない）。出来事が来たか。
     */
    public boolean waitFor(long timeoutMs) {
        while (handles.prepareRead(display) != 0) afterDispatch(handles.dispatchPending(display));
        boolean readable = false;
        try {
            flush();
            readable = poll(timeoutMs);
        } finally {
            if (!readable) handles.cancelRead(display); // 読むと言ったままにすると、次に読む者が待ち続ける
        }
        if (readable) handles.readEvents(display);
        int got = handles.dispatchPending(display);
        afterDispatch(got);
        return got > 0;
    }

    /** 接続か、起こす合図が来るのを待つ。接続から読めるか。 */
    private boolean poll(long timeoutMs) {
        pollFd.set(JAVA_INT, 0, handles.descriptor(display));
        pollFd.set(JAVA_SHORT, 4, Wl.POLLIN);
        pollFd.set(JAVA_SHORT, 6, (short) 0);
        pollFd.set(JAVA_INT, 8, wakeFd);
        pollFd.set(JAVA_SHORT, 12, Wl.POLLIN);
        pollFd.set(JAVA_SHORT, 14, (short) 0);
        int ready = handles.poll(pollFd.address(), wakeFd >= 0 ? 2L : 1L, (int) Math.max(0, Math.min(Integer.MAX_VALUE, timeoutMs)));
        if (ready > 0 && wakeFd >= 0 && (pollFd.get(JAVA_SHORT, 14) & Wl.POLLIN) != 0) {
            try (Arena a = Arena.ofConfined()) { // 合図を読んで下ろす（溜まった回数は 1 回にまとまる）
                handles.read(wakeFd, a.allocate(8, 8).address(), 8L);
            }
        }
        return ready > 0 && (pollFd.get(JAVA_SHORT, 6) & Wl.POLLIN) != 0;
    }

    /** 配った後: 受け手の例外とプロトコルの誤りを投げる。 */
    private void afterDispatch(int result) {
        Throwable t = failure;
        if (t != null) {
            failure = null;
            throw WaylandHandles.rethrow(t);
        }
        if (result < 0) checkError();
    }

    /** 接続が誤りで切れていれば投げる。 */
    public void checkError() {
        int err = handles.error(display);
        if (err == 0) return;
        try (Arena a = Arena.ofConfined()) {
            MemorySegment ifacePtr = a.allocate(JAVA_LONG), id = a.allocate(JAVA_INT);
            int code = handles.protocolError(display, ifacePtr.address(), id.address());
            long ip = ifacePtr.get(JAVA_LONG, 0);
            String name = ip == 0L ? null : MemorySegment.ofAddress(MemorySegment.ofAddress(ip).reinterpret(8).get(JAVA_LONG, 0))
                    .reinterpret(256).getString(0);
            throw new IllegalStateException(name == null ? "Wayland の接続が切れた（errno " + err + "）"
                    : "Wayland のプロトコルの誤り: " + name + "@" + id.get(JAVA_INT, 0) + " の誤り " + code);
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
    public void deliver(long proxy, int opcode, long args) throws Throwable {
        Proxy p = proxies.get(proxy);
        if (p == null) return; // 壊した物へ遅れて届いた出来事
        p.listener.event(proxy, opcode, event.at(p.iface.event(opcode), args));
    }

    /**
     * 待っている {@link #waitFor} を起こす（BX-338。どのスレッドから呼んでもよい。待つ前に呼んだ分も残り、次の待ちがすぐ戻る）。
     */
    public void wake() {
        synchronized (waking) {
            if (wakeFd < 0) return;
            try (Arena a = Arena.ofConfined()) {
                MemorySegment one = a.allocate(8, 8);
                one.set(JAVA_LONG, 0, 1L);
                handles.write(wakeFd, one.address(), 8L);
            }
        }
    }

    private void stopWaking() {
        synchronized (waking) {
            int fd = wakeFd;
            wakeFd = -1;
            handles.closeDescriptor(fd);
        }
    }

    @Override
    public void close() {
        mine.close();
    }
}
