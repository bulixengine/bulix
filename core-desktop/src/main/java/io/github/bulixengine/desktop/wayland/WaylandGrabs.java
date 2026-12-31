package io.github.bulixengine.desktop.wayland;

import io.github.bulixengine.desktop.wayland.wire_protocol.WlConnection;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import java.util.function.LongSupplier;

/**
 * 窓をコンポジタに動かさせる求め（計画書 §3.8 BX-258 ②）: 題の棒と頁の {@code app-region: drag} の押下は {@code xdg_toplevel.move}
 * （続けて近くを押せば最大化と元に戻す）、縁の押下は {@code resize}、右の押下は {@code show_window_menu}。席が無いコンポジタ（ヘッドレス）
 * では求めを送らず、行ったことだけを返す。座標は窓の面の論理 px。窓 1 つに 1 つで、窓の系のスレッドだけが触る。
 */
final class WaylandGrabs {
    /** 二度押しとみなす間（ms）と隔たり（論理 px）。 */
    static final long DOUBLE_CLICK_MS = 400;
    static final double DOUBLE_CLICK_SLOP = 4;

    /** 押下で窓が行ったこと（試験が確かめる。席は捨てる）。{@code edges} は大きさを変える辺（{@code WaylandFrame#TOP} ほか）。 */
    record Grab(Kind kind, int edges) {
        enum Kind { NONE, PAGE, TITLE, MOVE, RESIZE, MENU, MAXIMIZE }

        static Grab of(Kind kind) {
            return new Grab(kind, 0);
        }
    }

    private final WlConnection connection;
    private final WaylandGlobals globals;
    private final long toplevel;
    private final LongSupplier clock;
    private long lastPress = Long.MIN_VALUE;
    private double lastX, lastY;

    WaylandGrabs(WlConnection connection, WaylandGlobals globals, long toplevel, LongSupplier clock) {
        this.connection = connection;
        this.globals = globals;
        this.toplevel = toplevel;
        this.clock = clock;
    }

    /** 題の棒の左の押下: 窓を動かす。続けて近くを押したら {@code toggle}（最大化できない窓は {@code null}。何もしない）。 */
    Grab caption(int serial, double x, double y, Runnable toggle) {
        long now = clock.getAsLong() / 1_000_000L;
        boolean second = lastPress != Long.MIN_VALUE && now - lastPress <= DOUBLE_CLICK_MS
                && Math.abs(x - lastX) <= DOUBLE_CLICK_SLOP && Math.abs(y - lastY) <= DOUBLE_CLICK_SLOP;
        if (second) {
            lastPress = Long.MIN_VALUE;
            if (toggle == null) return Grab.of(Grab.Kind.NONE);
            toggle.run();
            return Grab.of(Grab.Kind.MAXIMIZE);
        }
        lastPress = now;
        lastX = x;
        lastY = y;
        if (globals.seat != 0L) connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_MOVE).o(globals.seat).u(serial).send();
        return Grab.of(Grab.Kind.MOVE);
    }

    Grab resize(int serial, int edges) {
        if (globals.seat != 0L) connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_RESIZE).o(globals.seat).u(serial).u(edges).send();
        return new Grab(Grab.Kind.RESIZE, edges);
    }

    /** 窓のメニュー（コンポジタが {@code wm_capabilities} で使えると答えたときだけ。{@code available}）。 */
    Grab menu(int serial, double x, double y, boolean available) {
        if (!available) return Grab.of(Grab.Kind.NONE);
        if (globals.seat != 0L) {
            connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SHOW_WINDOW_MENU).o(globals.seat).u(serial).i((int) x).i((int) y).send();
        }
        return Grab.of(Grab.Kind.MENU);
    }
}
