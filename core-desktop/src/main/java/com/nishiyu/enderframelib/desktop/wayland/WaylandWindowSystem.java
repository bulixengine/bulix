package com.nishiyu.enderframelib.desktop.wayland;

import com.nishiyu.enderframelib.common.PlatformWindow;
import com.nishiyu.enderframelib.common.TextEditing;
import com.nishiyu.enderframelib.common.WindowEvents;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.common.WindowSystem;
import com.nishiyu.enderframelib.core.kernel.Clock;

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
 * <p>今の段（M6j ①）では窓を CPU で描き（{@code wl_shm}）、自前の枠・GL と Vulkan の描画先・分数の倍率・IME・クリップボードの共有は
 * 後の段。それまで Linux の既定は GLFW の窓のままで（{@link #priority()} が低い）、{@code --window wayland} で選ぶ。</p>
 *
 * <p>窓を開いたスレッドだけが触る（出来事はそのスレッドの {@link #pollEvents()}・{@link #waitEvents} の中で届く）。</p>
 */
public final class WaylandWindowSystem implements WindowSystem {
    private final String displayName;
    private final Clock clock;
    private WlConnection connection;
    private WaylandGlobals globals;
    private WaylandSeat seat;
    private final List<WaylandWindow> windows = new ArrayList<>();
    /** 窓の間で共有するクリップボード（OS のクリップボードとの受け渡しは後の段の {@code wl_data_device}）。 */
    private final TextEditing.Clipboard clipboard = TextEditing.Clipboard.inMemory();

    /** {@code WAYLAND_DISPLAY} のコンポジタへ繋ぎ、実時計で押しっぱなしを繰り返す窓の系（{@code ServiceLoader} が使う）。 */
    public WaylandWindowSystem() {
        this(null, Clock.SYSTEM);
    }

    /** コンポジタ {@code displayName}（null なら {@code WAYLAND_DISPLAY}）と時計を選ぶ（試験: ヘッドレスの Weston と {@link Clock.Manual}）。 */
    public WaylandWindowSystem(String displayName, Clock clock) {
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

    Clock clock() {
        return clock;
    }

    TextEditing.Clipboard clipboard() {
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

    /** 開いている窓（試験と診断用）。 */
    List<WaylandWindow> windows() {
        return List.copyOf(windows);
    }

    @Override
    public void close() {
        for (WaylandWindow w : List.copyOf(windows)) w.close();
        try {
            if (seat != null) seat.close();
        } finally {
            seat = null;
            globals = null;
            if (connection != null) connection.close(); // 結んだグローバルは接続と一緒に消える
            connection = null;
        }
    }
}
