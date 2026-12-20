package io.github.bulixengine.desktop.wayland;
import io.github.bulixengine.platform.window.Clipboard;

import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Wayland の窓の系（FFM。計画書 §3.8 M6j。{@code META-INF/services} に登録。64 ビットの Linux で Wayland のコンポジタがあるときだけ
 * 使える）: 最初の窓を開くときにコンポジタへ繋ぎ（{@code WAYLAND_DISPLAY}）、グローバル（{@link WaylandGlobals}）と席の入力
 * （{@link WaylandSeat}）を持ち、出来事を配る。待つのは接続のファイル記述子の {@code poll} で、押しっぱなしの繰り返しの時刻が来れば
 * 早めに起きる。
 *
 * <p>描画先は CPU（{@code wl_shm}）・GL（EGL。{@link EglPlatform}）・Vulkan（{@code VK_KHR_wayland_surface}）。分数の倍率・IME・
 * クリップボードの共有は後の段（M6j ④）。それまで Linux の既定は GLFW の窓のままで（{@link #priority()} が低い）、{@code --window wayland}
 * で選ぶ。</p>
 *
 * <p>窓を開いたスレッドだけが触る（出来事はそのスレッドの {@link #pollEvents()}・{@link #waitEvents} の中で届く）。</p>
 */
public final class WaylandWindowSystem implements WindowSystem {
    private final String displayName;
    private final LongSupplier clock;
    /** コンポジタへの接続（{@link #wakeUp} がほかのスレッドから読む）。 */
    private volatile WlConnection connection;
    private WaylandGlobals globals;
    private WaylandSeat seat;
    private WaylandDataDevice dataDevice;
    private final List<WaylandWindow> windows = new ArrayList<>();
    /** 接続の EGL の画面（GL の窓を最初に開いたときに作り、窓の系と一緒に閉じる。作れなければ GL の窓を開かない）。 */
    private Egl egl;
    /** 窓の間で共有するクリップボード（OS のクリップボードとの受け渡しは後の段の {@code wl_data_device}）。 */
    private final Clipboard clipboard = Clipboard.inMemory();

    /** {@code WAYLAND_DISPLAY} のコンポジタへ繋ぎ、実時計で押しっぱなしを繰り返す窓の系（{@code ServiceLoader} が使う）。 */
    public WaylandWindowSystem() {
        this(null, System::nanoTime);
    }

    /** コンポジタ {@code displayName}（null なら {@code WAYLAND_DISPLAY}）と時計（単調増加のナノ秒）を選ぶ（試験: ヘッドレスの Weston と手で進める時計）。 */
    public WaylandWindowSystem(String displayName, LongSupplier clock) {
        this.displayName = displayName;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "wayland";
    }

    /** 64 ビットの Linux で、コンポジタのソケット（{@code $XDG_RUNTIME_DIR/$WAYLAND_DISPLAY}）があるか（ネイティブを引かない）。 */
    @Override
    public boolean available() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("linux")) return false;
        if (!"64".equals(System.getProperty("sun.arch.data.model", "64"))) return false;
        String name = displayName != null ? displayName : System.getenv("WAYLAND_DISPLAY");
        if (name == null || name.isEmpty()) return false;
        if (name.startsWith("/")) return Files.exists(Path.of(name));
        String runtime = System.getenv("XDG_RUNTIME_DIR");
        return runtime != null && !runtime.isEmpty() && Files.exists(Path.of(runtime, name));
    }

    /** GLFW の窓（0）より下: 自前の枠と GPU の描画先ができるまで、Linux の既定は GLFW のまま（M6j の最後の段で上げる）。 */
    @Override
    public int priority() {
        return -10;
    }

    @Override
    public PlatformWindow open(WindowSpec spec, WindowEvents events) {
        connect();
        WaylandWindow w = new WaylandWindow(this, spec, events);
        windows.add(w);
        return w;
    }

    /** 最初の窓を開くときに繋ぎ、グローバルと席の能力が届くまで往復する。 */
    private void connect() {
        if (connection != null) return;
        WlConnection c = WlConnection.connect(displayName);
        try {
            connection = c;
            globals = new WaylandGlobals(c, (p, op, e) -> seat.onSeat(p, op, e), this::outputsChanged);
            seat = new WaylandSeat(c, globals, this::windowFor, clock);
            c.roundtrip(); // グローバル
            c.roundtrip(); // 席の能力・画面の倍率・キーボードの配列
            List<String> missing = new ArrayList<>();
            if (globals.compositor == 0L) missing.add("wl_compositor");
            if (globals.shm == 0L) missing.add("wl_shm");
            if (globals.wmBase == 0L) missing.add("xdg_wm_base");
            if (!missing.isEmpty()) throw new IllegalStateException("コンポジタに無いグローバル: " + missing);
            dataDevice = WaylandDataDevice.attach(c, globals, seat, this::windowFor);
        } catch (RuntimeException e) {
            close();
            throw e;
        }
    }

    WlConnection connection() {
        return connection;
    }

    WaylandGlobals globals() {
        return globals;
    }

    WaylandSeat seat() {
        return seat;
    }

    LongSupplier clock() {
        return clock;
    }

    /** 接続の EGL の画面（無ければ開く。使えなければ投げる）。 */
    Egl egl() {
        if (egl == null) egl = Egl.open(connection.display());
        return egl;
    }

    Clipboard clipboard() {
        return clipboard;
    }

    /** 面 {@code surface} の窓（無ければ null）。 */
    private WaylandWindow windowFor(long surface) {
        for (WaylandWindow w : windows) if (w.surface() == surface) return w;
        return null;
    }

    private void outputsChanged() {
        for (WaylandWindow w : List.copyOf(windows)) w.outputsChanged();
    }

    /** 窓が閉じた（{@link WaylandWindow#close()} が呼ぶ）。 */
    void closed(WaylandWindow w) {
        windows.remove(w);
        if (seat != null) seat.windowClosed(w);
        if (dataDevice != null) dataDevice.windowClosed(w);
    }

    boolean startDrag(WaylandWindow origin, DragData data, Consumer<DropEffect> onComplete) {
        return dataDevice != null && dataDevice.startDrag(origin, data, onComplete);
    }

    @Override
    public void pollEvents() {
        if (connection == null) return;
        connection.dispatch();
        seat.repeat();
    }

    @Override
    public void waitEvents(long timeoutMs) {
        if (connection == null) return;
        connection.waitFor(Math.min(Math.max(0, timeoutMs), seat.untilRepeatMs()));
        seat.repeat();
    }

    @Override
    public void wakeUp() {
        WlConnection c = connection;
        if (c != null) c.wake();
    }

    /** 開いている窓（試験と診断用）。 */
    List<WaylandWindow> windows() {
        return List.copyOf(windows);
    }

    @Override
    public void close() {
        for (WaylandWindow w : List.copyOf(windows)) w.close();
        try {
            if (egl != null) egl.close(); // 窓のコンテキストと面は消えている
            egl = null;
            if (dataDevice != null) dataDevice.close();
            if (seat != null) seat.close();
        } finally {
            dataDevice = null;
            seat = null;
            globals = null;
            if (connection != null) connection.close(); // 結んだグローバルは接続と一緒に消える
            connection = null;
        }
    }
}
