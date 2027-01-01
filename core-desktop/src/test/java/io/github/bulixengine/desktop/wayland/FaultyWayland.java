package io.github.bulixengine.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.desktop.gl.FfmGlApi;
import io.github.bulixengine.desktop.FaultyArena;
import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlInterface;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.gl.GlApi;
import io.github.bulixengine.test_support.Faults;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 失敗を注入できる、偽の Wayland（BX-389。コンポジタ・libwayland・EGL・キーボードの配列。どの OS でも動く）: 物・ファイル記述子・写したメモリ・
 * コンテキストを数え、窓を開くのに要る出来事（グローバル・席の能力・窓の大きさ）を返す。入力とドラッグの出来事は {@link #emit} で出す。接続の
 * 呼び出しを 1 つ失敗させると、本物と同じく、その後は切れたままになる。
 */
final class FaultyWayland extends WaylandHandles {
    private static final MethodHandle DISPATCH = Linker.nativeLinker().downcallHandle(
            FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final List<WlInterface> GLOBALS = List.of(WlProtocol.WL_COMPOSITOR, WlProtocol.WL_SHM, WlProtocol.XDG_WM_BASE, WlProtocol.WL_SEAT,
            WlProtocol.WL_OUTPUT, WlProtocol.WL_DATA_DEVICE_MANAGER, WlProtocol.ZXDG_DECORATION_MANAGER_V1,
            WlProtocol.ZWP_RELATIVE_POINTER_MANAGER_V1, WlProtocol.ZWP_POINTER_CONSTRAINTS_V1);

    /** 生きている物 1 つ。 */
    private record Thing(WlInterface iface, int version) { }

    private record Event(long proxy, int opcode, Supplier<long[]> args) { }

    final Faults faults;
    /** 出来事の引数と、形の画像の置き場。 */
    private final Arena memory = Arena.ofAuto();
    private final Map<Long, Thing> things = new HashMap<>();
    private final Map<Long, Long> dispatchers = new HashMap<>();
    private final ArrayDeque<Event> queue = new ArrayDeque<>();
    /** 面 → その {@code xdg_surface}・{@code xdg_surface} → その窓（大きさを知らせる前）。 */
    private final Map<Long, Long> shells = new HashMap<>(), toplevels = new HashMap<>();
    /** 写したメモリと、数えるための番号。 */
    private final Map<Long, Arena> maps = new HashMap<>();
    private final Map<Long, Integer> ids = new HashMap<>();
    private long display;
    private boolean broken;
    /** 読むと言って、まだ読むかやめるかしていない回数。 */
    int reading;
    /** 形の番号を受けるコンポジタか（偽なら XCursor のテーマの画像を使う）。 */
    boolean cursorShapes;
    private long context;
    private final Map<Long, List<String>> drawn = new HashMap<>();
    private final Map<String, Object> glState = new HashMap<>();

    FaultyWayland(Faults faults) { this.faults = faults; }

    private long make(String kind) { return faults.fails("作る " + kind) ? 0L : faults.made(kind); }

    private void drop(String kind, long id) { faults.delete(kind, id); }

    @Override public Arena arena() { return new FaultyArena(faults); }
    @Override public Arena sharedArena() { return new FaultyArena(faults, true); }

    // ------------------------------------------------------------------ 接続

    @Override public long connect(String name) { return display = make("接続"); }

    @Override
    public void disconnect(long d) {
        if (!things.isEmpty()) faults.misuse("物を残して接続を切った: " + things);
        drop("接続", d);
        queue.clear();
    }

    /** 接続の呼び出し 1 つ。失敗すると切れたままになる。 */
    private int talk(String call, java.util.function.IntSupplier does) {
        if (!faults.alive("接続", display)) faults.misuse("切った接続を使った: " + call);
        if (faults.fails(call)) broken = true;
        return broken ? -1 : does.getAsInt();
    }

    @Override public int roundtrip(long d) { return talk("roundtrip", this::deliverAll); }
    @Override public int dispatchPending(long d) { return talk("dispatchPending", this::deliverAll); }
    @Override public int flush(long d) { return talk("flush", () -> 0); }
    @Override public int descriptor(long d) { return 3; }
    @Override public int error(long d) { return broken ? 32 : 0; }
    @Override public int protocolError(long d, long iface, long id) { return 0; }

    @Override
    public int prepareRead(long d) {
        if (broken) queue.clear(); // 切れた接続の出来事は配れない
        if (!queue.isEmpty()) return -1; // 先に溜まった分を配る
        reading++;
        return 0;
    }

    @Override public int readEvents(long d) {
        reading--;
        return talk("readEvents", () -> 0);
    }

    @Override public void cancelRead(long d) { faults.step("cancelRead", false, () -> reading--); }

    private int deliverAll() {
        int n = 0;
        for (Event e; (e = queue.poll()) != null; n++) {
            Long dispatcher = dispatchers.get(e.proxy);
            if (dispatcher == null || !things.containsKey(e.proxy)) continue; // 壊した物の出来事
            long[] values = e.args.get();
            MemorySegment args = memory.allocate(8L * Math.max(1, values.length), 8);
            for (int i = 0; i < values.length; i++) args.set(JAVA_LONG, 8L * i, values[i]);
            try {
                int r = (int) DISPATCH.invokeExact(MemorySegment.ofAddress(dispatcher), 0L, e.proxy, e.opcode, 0L, args.address());
            } catch (Throwable t) {
                throw new AssertionError(t);
            }
        }
        return n;
    }

    /** 物 {@code proxy} の出来事を溜める（次に配る。引数は {@code union wl_argument} の値）。 */
    void emit(long proxy, int opcode, long... args) { queue.add(new Event(proxy, opcode, () -> args)); }

    /** 引数を配るときに作る（コンポジタが渡す物・ファイル記述子）。 */
    void emit(long proxy, int opcode, Supplier<long[]> args) { queue.add(new Event(proxy, opcode, args)); }

    /** コンポジタが作って渡す物。 */
    long given(WlInterface iface) {
        long id = faults.made(iface.name());
        things.put(id, new Thing(iface, iface.version()));
        return id;
    }

    /** コンポジタが渡すファイル記述子（受け取った側が閉じる）。 */
    long givenDescriptor() { return faults.made("記述子"); }

    long string(String s) { return memory.allocateFrom(s).address(); }

    long ints(int... values) {
        MemorySegment array = memory.allocate(24, 8);
        array.set(JAVA_LONG, 0, 4L * values.length);
        array.set(JAVA_LONG, 16, memory.allocateFrom(JAVA_INT, values).address());
        return array.address();
    }

    /** 今ある {@code iface} の物のうち最後に作ったもの（無ければ 0）。 */
    long last(WlInterface iface) {
        return things.entrySet().stream().filter(e -> e.getValue().iface == iface).mapToLong(Map.Entry::getKey).max().orElse(0L);
    }

    // ------------------------------------------------------------------ 物

    @Override
    public long marshal(long proxy, int opcode, long newIface, int version, int flags, long args) {
        Thing t = proxy == display ? new Thing(WlProtocol.WL_DISPLAY, 1) : things.get(proxy);
        if (t == null) {
            faults.misuse("もう無い物へ要求した: " + proxy);
            return 0L;
        }
        String call = t.iface.name() + "." + t.iface.request(opcode).name();
        if (flags != 0) {
            faults.step(call, false, () -> destroyed(proxy));
            return 0L;
        }
        if (newIface == 0L) {
            faults.step(call, false, () -> sent(proxy, t, opcode));
            return 0L;
        }
        if (faults.fails(call)) return 0L;
        String name = MemorySegment.ofAddress(MemorySegment.ofAddress(newIface).reinterpret(8).get(JAVA_LONG, 0)).reinterpret(64).getString(0);
        WlInterface made = WlProtocol.ALL.stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
        long id = faults.made(name);
        things.put(id, new Thing(made, version));
        created(id, made, MemorySegment.ofAddress(args).reinterpret(8L * 16));
        return id;
    }

    private void created(long id, WlInterface iface, MemorySegment args) {
        if (iface == WlProtocol.WL_REGISTRY) {
            for (int i = 0; i < GLOBALS.size(); i++) advertise(id, i + 1, GLOBALS.get(i));
            if (cursorShapes) advertise(id, 100, WlProtocol.WP_CURSOR_SHAPE_MANAGER_V1);
        } else if (iface == WlProtocol.WL_SEAT) {
            emit(id, WlProtocol.WL_SEAT_EV_CAPABILITIES, 3);
        } else if (iface == WlProtocol.WL_OUTPUT) {
            emit(id, WlProtocol.WL_OUTPUT_EV_SCALE, 1);
        } else if (iface == WlProtocol.XDG_SURFACE) {
            shells.put(args.get(JAVA_LONG, 8), id);
        } else if (iface == WlProtocol.XDG_TOPLEVEL) {
            toplevels.put(shells.values().stream().mapToLong(Long::longValue).max().orElseThrow(), id);
        } else if (iface == WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1) {
            emit(id, WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_EV_CONFIGURE, WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_MODE_CLIENT_SIDE);
        } else if (iface == WlProtocol.WL_CALLBACK) {
            emit(id, WlProtocol.WL_CALLBACK_EV_DONE, 0);
        } else if (iface == WlProtocol.WL_BUFFER) {
            emit(id, WlProtocol.WL_BUFFER_EV_RELEASE);
        }
    }

    private void advertise(long registry, int name, WlInterface iface) {
        emit(registry, WlProtocol.WL_REGISTRY_EV_GLOBAL, name, string(iface.name()), iface.version());
    }

    private void sent(long proxy, Thing t, int opcode) {
        if (t.iface != WlProtocol.WL_SURFACE || opcode != WlProtocol.WL_SURFACE_COMMIT) return;
        Long shell = shells.get(proxy), top = shell == null ? null : toplevels.remove(shell);
        if (top != null) resize(proxy, top, 0, 0);
    }

    /** 面 {@code surface} の窓 {@code toplevel} の大きさを知らせる（0 はクライアントが決める）。 */
    void resize(long surface, long toplevel, int width, int height) {
        emit(toplevel, WlProtocol.XDG_TOPLEVEL_EV_CONFIGURE, width, height, ints(WlProtocol.XDG_TOPLEVEL_STATE_ACTIVATED));
        emit(shells.get(surface), WlProtocol.XDG_SURFACE_EV_CONFIGURE, 1);
    }

    private void destroyed(long proxy) {
        Thing t = things.remove(proxy);
        faults.gone(t == null ? "物" : t.iface.name(), proxy);
    }

    @Override
    public boolean addDispatcher(long proxy, long dispatcher) {
        if (faults.fails("addDispatcher")) return false;
        dispatchers.put(proxy, dispatcher);
        return true;
    }

    @Override public void destroyProxy(long proxy) { faults.step("destroyProxy", false, () -> destroyed(proxy)); }
    @Override public int version(long proxy) {
        Thing t = things.get(proxy);
        if (t == null) faults.misuse("もう無い物の版を読んだ: " + proxy);
        return t == null ? 1 : t.version;
    }

    // ------------------------------------------------------------------ ファイル記述子・メモリ

    @Override public int eventDescriptor() { return descriptorOr("eventfd"); }
    @Override public int sharedMemory(long bytes) { return descriptorOr("memfd"); }

    private int descriptorOr(String call) { return faults.fails(call) ? -1 : faults.made("記述子"); }

    @Override
    public boolean pipe(long pair) {
        if (faults.fails("pipe")) return false;
        MemorySegment p = MemorySegment.ofAddress(pair).reinterpret(8);
        p.set(JAVA_INT, 0, faults.made("記述子"));
        p.set(JAVA_INT, 4, faults.made("記述子"));
        return true;
    }

    @Override public void closeDescriptor(int fd) { drop("記述子", fd); }

    @Override
    public long map(int fd, long bytes, boolean writable) {
        if (!faults.alive("記述子", fd)) faults.misuse("閉じた記述子を写した");
        if (faults.fails("mmap")) return 0L;
        Arena a = Arena.ofConfined();
        long at = a.allocate(bytes, 4096).address();
        maps.put(at, a);
        ids.put(at, faults.made("写し"));
        return at;
    }

    @Override
    public void unmap(long at, long bytes) {
        faults.step("munmap", false, () -> {
            faults.gone("写し", ids.getOrDefault(at, -1));
            Arena a = maps.remove(at);
            if (a != null) a.close();
        });
    }

    private int reads;

    @Override public int poll(long descriptors, long count, int timeoutMs) { return faults.fails("poll") ? -1 : timeoutMs == 500 ? 1 : 0; }
    @Override public long read(int fd, long at, long bytes) { return faults.fails("read") ? -1 : ++reads % 2 == 1 ? 3 : 0; }
    @Override public long write(int fd, long at, long bytes) {
        if (!faults.alive("記述子", fd)) faults.misuse("閉じた記述子へ書いた");
        return faults.fails("write") ? -1 : bytes;
    }

    // ------------------------------------------------------------------ EGL・GL

    private long egl;

    @Override public long eglDisplay(long wlDisplay) { return faults.fails("eglDisplay") ? 0L : 77L; }
    @Override public boolean eglInitialize(long d) { return (egl = make("EGL")) != 0L; }
    @Override public void eglTerminate(long d) { drop("EGL", egl); }
    @Override public long eglConfig(long d) { return faults.fails("eglConfig") ? 0L : 78L; }
    @Override public boolean bindOpenGl() { return !faults.fails("eglBindAPI"); }
    @Override public String eglError() { return "0x0"; }
    @Override public long createEglWindow(long surface, int width, int height) { return make("EGL の窓"); }
    @Override public void resizeEglWindow(long window, int width, int height) { faults.step("wl_egl_window_resize"); }
    @Override public void destroyEglWindow(long window) { drop("EGL の窓", window); }
    @Override public long createContext(long d, long config) { return make("コンテキスト"); }
    @Override public long createSurface(long d, long config, long window) { return make("EGL の面"); }
    @Override public void destroySurface(long d, long surface) { drop("EGL の面", surface); }

    @Override
    public void destroyContext(long d, long c) {
        if (context == c && !"eglMakeCurrent".equals(faults.failed)) faults.misuse("現在のコンテキストを消した");
        if (context == c) context = 0L; // 外せなかった
        faults.step("eglDestroyContext", false, () -> {
            faults.gone("コンテキスト", c);
            for (String name : drawn.getOrDefault(c, List.of())) { // 中の物も消える
                String[] kindAndId = name.split(":");
                if (faults.alive(kindAndId[0], Long.parseLong(kindAndId[1]))) faults.gone(kindAndId[0], Long.parseLong(kindAndId[1]));
            }
        });
    }

    @Override
    public boolean makeCurrent(long d, long surface, long c) {
        if (faults.fails("eglMakeCurrent")) return false;
        if (c != 0L && !faults.alive("コンテキスト", c)) faults.misuse("もう無いコンテキストを現在にした");
        context = c;
        return true;
    }

    @Override public long currentContext() { return context; }
    @Override public long currentDisplay() { return context == 0L ? 0L : 77L; }
    @Override public long currentSurface() { return 0L; }
    @Override public void swapInterval(long d, int interval) { faults.step("eglSwapInterval"); }

    @Override
    public void swapBuffers(long d, long surface) {
        for (String bound : List.of("read", "draw", "texture")) {
            if (!Integer.valueOf(0).equals(glState.getOrDefault(context + bound, 0))) faults.misuse("結んだまま表へ出した: " + bound);
        }
        faults.step("eglSwapBuffers");
    }

    @Override
    public FfmGlApi.Opener gl() {
        return this::fakeGl;
    }

    private GlApi fakeGl(Arena arena) {
        if (faults.fails("gl")) throw new IllegalStateException("OpenGL 3.2 に満たない");
        long mine = context;
        return (GlApi) Proxy.newProxyInstance(GlApi.class.getClassLoader(), new Class<?>[]{GlApi.class}, (p, m, a) -> {
            String name = m.getName();
            switch (name) {
                case "version" -> { return (int) a[0] <= 3; }
                case "extension" -> { return false; }
                case "toString" -> { return "FaultyGl"; }
                default -> { }
            }
            if (context != mine) faults.misuse(name + " を別のコンテキストで呼んだ");
            boolean makes = name.startsWith("glGen") || name.startsWith("glCreate") || name.equals("glFenceSync");
            Object[] r = new Object[1];
            faults.step(name, makes, () -> r[0] = run(mine, name, a, m.getReturnType()));
            return r[0];
        });
    }

    private Object run(long c, String name, Object[] a, Class<?> type) {
        String kind = name.startsWith("glGen") ? name.substring(5) : name.startsWith("glCreate") ? name.substring(8) + "s"
                : name.equals("glFenceSync") ? "Syncs" : null;
        if (kind != null) {
            int id = faults.made(kind);
            drawn.computeIfAbsent(c, k -> new ArrayList<>()).add(kind + ":" + id);
            return type == long.class ? (Object) (long) id : id;
        }
        if (name.startsWith("glDelete")) {
            String dead = name.substring(8);
            long id = ((Number) a[0]).longValue();
            if (id != 0) faults.gone(dead.endsWith("s") ? dead : dead + "s", id);
            return null;
        }
        switch (name) {
            case "glMapBufferRange" -> { return ByteBuffer.allocateDirect((int) (long) (Long) a[2]).order(ByteOrder.nativeOrder()); }
            case "glUnmapBuffer" -> { return true; }
            case "glCheckFramebufferStatus" -> { return 0x8CD5; } // GL_FRAMEBUFFER_COMPLETE
            case "glGetShaderi", "glGetProgrami" -> { return 1; }
            case "glClientWaitSync" -> { return 0x911A; } // GL_ALREADY_SIGNALED
            case "glGetInteger" -> { return (int) a[0] == 0x0D33 ? 16384 : 0; } // GL_MAX_TEXTURE_SIZE
            case "glBindTexture" -> glState.put(c + "texture", a[1]);
            case "glBindFramebuffer" -> {
                if ((int) a[0] != 0x8CA9) glState.put(c + "read", a[1]);
                if ((int) a[0] != 0x8CA8) glState.put(c + "draw", a[1]);
            }
            default -> { }
        }
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == boolean.class) return false;
        return type == String.class ? "" : null;
    }

    // ------------------------------------------------------------------ ポインタの形・キーボードの配列

    @Override public long loadTheme(int size, long shm) { return make("テーマ"); }
    @Override public void destroyTheme(long theme) { drop("テーマ", theme); }

    @Override
    public long cursor(long theme, String name) {
        MemorySegment image = memory.allocate(20, 8), images = memory.allocate(8, 8), cursor = memory.allocate(24, 8);
        images.set(JAVA_LONG, 0, image.address());
        cursor.set(JAVA_LONG, 8, images.address());
        return cursor.address();
    }

    @Override public long cursorBuffer(long image) { return 5L; }
    @Override public long newKeyContext() { return make("配列の文脈"); }
    @Override public void freeKeyContext(long c) { drop("配列の文脈", c); }
    @Override public long newKeymap(long c, String text) { return make("配列"); }
    @Override public long newKeymapOfLayout(long c, String layout) { return make("配列"); }
    @Override public void freeKeymap(long keymap) { drop("配列", keymap); }
    @Override public long newKeyState(long keymap) { return make("配列の状態"); }
    @Override public void freeKeyState(long state) { drop("配列の状態", state); }
    @Override public int modIndex(long keymap, String name) { return 0; }
    @Override public void updateMods(long state, int depressed, int latched, int locked, int group) { faults.step("updateMods"); }
    @Override public boolean modActive(long state, int index) { return false; }
    @Override public int codePoint(long state, int key) { return 'a'; }
    @Override public boolean keyRepeats(long keymap, int key) { return true; }
}
