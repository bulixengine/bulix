package io.github.bulixengine.desktop.wayland;

import io.github.bulixengine.desktop.wayland.keyboard.WaylandKeys;
import io.github.bulixengine.desktop.wayland.keyboard.Xkb;
import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlConnection;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlEvent;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.CursorShape;
import java.util.function.LongSupplier;

import java.lang.foreign.MemorySegment;
import java.util.function.LongFunction;

/**
 * 席の入力（計画書 §3.8 BX-258。{@code wl_seat} の {@code wl_pointer}・{@code wl_keyboard}）: ポインタとキーの出来事を、その面（surface）の
 * 窓の {@code WindowEvents} へ写す。座標は面の座標（論理 px）× 窓の倍率の画素。ホイールは 1 ノッチが 1（{@code axis_value120}・
 * {@code axis_discrete} があればその数、無ければ面の座標の 10 で 1。上・左が正）。キーは evdev の番号を {@link WaylandKeys} で写し、
 * 文字と修飾キーは配列 {@link Xkb} から引く。押しっぱなしの繰り返しはクライアントの仕事なので（{@code repeat_info} の速さと遅れ）、
 * 注入した時計（単調増加のナノ秒）で {@link #repeat} が送る。窓の系のスレッドだけが触る。
 */
final class WaylandSeat implements AutoCloseable {
    /** {@code linux/input-event-codes.h} の BTN_LEFT・BTN_RIGHT・BTN_MIDDLE。 */
    static final int BTN_LEFT = 0x110, BTN_RIGHT = 0x111, BTN_MIDDLE = 0x112;

    private final WlConnection connection;
    private final WaylandHandles handles;
    private final WaylandGlobals globals;
    private final OwnedResources mine = new OwnedResources();
    /** ポインタ（と形）・キーボード・捕捉（相対の移動と留める物）の物の持ち主（無い間は null）。 */
    private OwnedResources pointerNames, keyboardNames, lockNames;
    private final LongFunction<WaylandWindow> windows;
    private final LongSupplier clock;
    private long pointer, keyboard;
    /** ポインタの版（版 5 から出来事の区切り frame がある）。 */
    private int pointerVersion;
    private WaylandCursors cursors;
    private Xkb xkb;
    /** 印字キーの名前の表（不変。配列を替えると表ごと差し替え、論理のスレッドが読む）。 */
    private volatile java.util.function.IntFunction<String> names = code -> null;
    /** ポインタ・キーボードが入っている窓（無ければ null）。 */
    private WaylandWindow pointerFocus, keyboardFocus;
    /** ポインタを捕捉している窓（無ければ null）。 */
    private WaylandWindow locked;
    /** ポインタの最後の入る・押す知らせの番号（形の変更・窓の移動に要る）。 */
    private int enterSerial, buttonSerial;
    private double wheelX, wheelY;
    private int stepsX, stepsY;
    private boolean stepped;
    /** 押しっぱなしの繰り返し: 速さ（回/秒。0 は繰り返さない）・遅れ（ms）・押しているキー（evdev。無ければ -1）・次の時刻（ns）。 */
    private int repeatRate = 25, repeatDelay = 600, repeatKey = -1;
    private long repeatAt;

    WaylandSeat(WlConnection connection, WaylandGlobals globals, LongFunction<WaylandWindow> windows, LongSupplier clock) {
        this.connection = connection;
        this.handles = connection.handles();
        this.globals = globals;
        this.windows = windows;
        this.clock = clock;
    }

    /** 席の出来事（{@link WaylandGlobals} が席を結ぶときに付ける受け手）。 */
    void onSeat(long seatProxy, int opcode, WlEvent e) {
        if (opcode != WlProtocol.WL_SEAT_EV_CAPABILITIES) return;
        int caps = e.i(0);
        boolean hasPointer = (caps & WlProtocol.WL_SEAT_CAPABILITY_POINTER) != 0;
        boolean hasKeyboard = (caps & WlProtocol.WL_SEAT_CAPABILITY_KEYBOARD) != 0;
        if (hasPointer && pointer == 0L) addPointer(seatProxy);
        else if (!hasPointer && pointer != 0L) removePointer();
        if (hasKeyboard && keyboard == 0L) addKeyboard(seatProxy);
        else if (!hasKeyboard && keyboard != 0L) removeKeyboard();
    }

    private void addPointer(long seatProxy) {
        int version = connection.version(seatProxy);
        OwnedResources names = new OwnedResources();
        try {
            long p = connection.req(seatProxy, WlProtocol.WL_SEAT_GET_POINTER).n().create(WlProtocol.WL_POINTER, version, this::onPointer);
            names.own(() -> give(p, version, WlProtocol.WL_POINTER_RELEASE));
            cursors = names.own(new WaylandCursors(connection, globals, p));
            pointer = p;
            pointerVersion = version;
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
        pointerNames = mine.own(names);
    }

    private void addKeyboard(long seatProxy) {
        int version = connection.version(seatProxy);
        long k = connection.req(seatProxy, WlProtocol.WL_SEAT_GET_KEYBOARD).n().create(WlProtocol.WL_KEYBOARD, version, this::onKeyboard);
        OwnedResources names = new OwnedResources();
        names.own(() -> give(k, version, WlProtocol.WL_KEYBOARD_RELEASE));
        keyboard = k;
        keyboardNames = mine.own(names);
    }

    /** 入力の物を返す（返す要求 {@code release} は版 3 から。前の版は手元で壊すだけ）。 */
    private void give(long proxy, int version, int release) {
        if (version >= 3) connection.req(proxy, release).destroy();
        else connection.destroyProxy(proxy);
    }

    private void removePointer() {
        OwnedResources names = pointerNames, end = new OwnedResources();
        end.own(() -> mine.release(names));
        end.own(this::lost);
        pointer = 0L;
        pointerNames = null;
        cursors = null;
        pointerFocus = null;
        end.close();
    }

    private void removeKeyboard() {
        OwnedResources names = keyboardNames;
        keyboard = 0L;
        keyboardNames = null;
        keyboardFocus = null;
        repeatKey = -1;
        mine.release(names);
    }

    // ------------------------------------------------------------------ ポインタ

    /** ポインタの出来事（試験は出来事を組み立てて直に渡す。ヘッドレスのコンポジタには入力の機器が無い）。 */
    void onPointer(long p, int opcode, WlEvent e) {
        switch (opcode) {
            case WlProtocol.WL_POINTER_EV_ENTER -> {
                enterSerial = e.i(0);
                pointerFocus = windows.apply(e.o(1));
                if (pointerFocus != null) pointerFocus.pointerEntered(e.f(2), e.f(3), mods()); // 形も窓が出し直させる
            }
            case WlProtocol.WL_POINTER_EV_LEAVE -> {
                WaylandWindow w = pointerFocus;
                pointerFocus = null;
                OwnedResources end = new OwnedResources();
                if (w != null) end.own(w::pointerLeft);
                end.own(this::lost); // 留まっているポインタは窓を出ない
                end.close();
            }
            case WlProtocol.WL_POINTER_EV_MOTION -> {
                if (pointerFocus != null && locked == null) pointerFocus.pointerMotion(e.f(1), e.f(2), mods());
            }
            case WlProtocol.WL_POINTER_EV_BUTTON -> {
                int button = switch (e.i(2)) {
                    case BTN_LEFT -> 0;
                    case BTN_RIGHT -> 1;
                    case BTN_MIDDLE -> 2;
                    default -> -1;
                };
                boolean down = e.i(3) == WlProtocol.WL_POINTER_BUTTON_STATE_PRESSED;
                if (down) buttonSerial = e.i(0);
                if (button >= 0 && pointerFocus != null) pointerFocus.pointerButton(button, down, e.i(0), mods());
            }
            case WlProtocol.WL_POINTER_EV_AXIS -> {
                double v = e.f(2);
                if (e.i(1) == WlProtocol.WL_POINTER_AXIS_VERTICAL_SCROLL) wheelY += v;
                else wheelX += v;
                if (pointerVersion < 5) flushWheel(); // 版 5 より前は frame が無い
            }
            case WlProtocol.WL_POINTER_EV_AXIS_DISCRETE -> step(e.i(0), e.i(1) * 120);
            case WlProtocol.WL_POINTER_EV_AXIS_VALUE120 -> step(e.i(0), e.i(1));
            case WlProtocol.WL_POINTER_EV_FRAME -> flushWheel();
            default -> {
            }
        }
    }

    private void step(int axis, int value120) {
        stepped = true;
        if (axis == WlProtocol.WL_POINTER_AXIS_VERTICAL_SCROLL) stepsY += value120;
        else stepsX += value120;
    }

    /** 1 フレーム分のホイールを送る（ノッチがあればその数、無ければ面の座標の 10 で 1。上・左が正）。 */
    private void flushWheel() {
        double dx = stepped ? stepsX / 120.0 : wheelX / 10.0, dy = stepped ? stepsY / 120.0 : wheelY / 10.0;
        wheelX = wheelY = 0;
        stepsX = stepsY = 0;
        stepped = false;
        if ((dx != 0 || dy != 0) && pointerFocus != null) pointerFocus.wheel(-dx, -dy, mods());
    }

    /** ポインタが窓 {@code w} の上にあれば、その窓の形を出し直す。 */
    void cursorChanged(WaylandWindow w) {
        if (w == pointerFocus) applyCursor();
    }

    private void applyCursor() {
        if (cursors == null || pointerFocus == null || locked != null) return;
        CursorShape shape = pointerFocus.cursorShape();
        cursors.set(enterSerial, shape == null ? CursorShape.DEFAULT : shape, pointerFocus.bufferScale());
    }

    /**
     * 窓 {@code w} の上のポインタを捕捉する・放す（{@code zwp_pointer_constraints_v1} でその場に留め、{@code zwp_relative_pointer_v1} の移動を
     * 窓へ送る。BX-213J）。ポインタがその窓に無い・コンポジタがどちらかを持たなければ捕捉できない。捕捉しているか。
     */
    boolean lockPointer(WaylandWindow w, boolean on) {
        if (!on) {
            if (locked == w) unlock();
            return false;
        }
        if (locked == w) return true;
        if (locked != null || pointer == 0L || pointerFocus != w || globals.relativePointerManager == 0L || globals.pointerConstraints == 0L) return false;
        OwnedResources names = new OwnedResources();
        names.own(() -> cursorChanged(w)); // 放したら、隠した形を出し直す
        try {
            connection.owned(names, connection.req(globals.relativePointerManager, WlProtocol.ZWP_RELATIVE_POINTER_MANAGER_V1_GET_RELATIVE_POINTER).n()
                    .o(pointer).create(WlProtocol.ZWP_RELATIVE_POINTER_V1, 1, this::onRelative), WlProtocol.ZWP_RELATIVE_POINTER_V1_DESTROY);
            connection.owned(names, connection.req(globals.pointerConstraints, WlProtocol.ZWP_POINTER_CONSTRAINTS_V1_LOCK_POINTER).n().o(w.surface())
                    .o(pointer).o(0L).u(WlProtocol.ZWP_POINTER_CONSTRAINTS_V1_LIFETIME_PERSISTENT)
                    .create(WlProtocol.ZWP_LOCKED_POINTER_V1, 1, this::onLocked), WlProtocol.ZWP_LOCKED_POINTER_V1_DESTROY);
            cursors.set(enterSerial, CursorShape.NONE, w.bufferScale());
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
        lockNames = mine.own(names);
        locked = w;
        return true;
    }

    /** 相対の移動の出来事（試験は出来事を組み立てて直に渡す）。 */
    void onRelative(long p, int opcode, WlEvent e) {
        if (opcode == WlProtocol.ZWP_RELATIVE_POINTER_V1_EV_RELATIVE_MOTION && locked != null) locked.pointerMovedBy(e.f(2), e.f(3), mods());
    }

    /** 留める物の出来事（試験は直に渡す）。留めるのは求めた少し後（{@code locked}）で、コンポジタはいつでも解いてよい。 */
    void onLocked(long p, int opcode, WlEvent e) {
        if (opcode == WlProtocol.ZWP_LOCKED_POINTER_V1_EV_UNLOCKED) lost();
    }

    /** 捕捉が窓の求めによらず終わった。 */
    private void lost() {
        WaylandWindow w = locked;
        if (w == null) return;
        OwnedResources end = new OwnedResources();
        end.own(() -> w.events().pointerLockLost());
        end.own(this::unlock);
        end.close();
    }

    private void unlock() {
        OwnedResources names = lockNames;
        locked = null;
        lockNames = null;
        mine.release(names);
    }

    /** 最後のボタンの押下の番号（窓の移動・大きさの変更・ドラッグ開始の求めに要る）。 */
    int buttonSerial() {
        return buttonSerial;
    }

    /** 現在の修飾キービット（{@code wl_data_device} のドラッグ通知へ渡す。BX-361G）。 */
    int mods() {
        return xkb != null ? xkb.mods() : 0;
    }

    // ------------------------------------------------------------------ キーボード

    void onKeyboard(long k, int opcode, WlEvent e) {
        switch (opcode) {
            case WlProtocol.WL_KEYBOARD_EV_KEYMAP -> keymap(e.i(0), e.i(1), e.i(2));
            case WlProtocol.WL_KEYBOARD_EV_ENTER -> keyboardFocus = windows.apply(e.o(1));
            case WlProtocol.WL_KEYBOARD_EV_LEAVE -> {
                keyboardFocus = null;
                repeatKey = -1;
            }
            case WlProtocol.WL_KEYBOARD_EV_KEY -> key(e.i(2), e.i(3) != WlProtocol.WL_KEYBOARD_KEY_STATE_RELEASED);
            case WlProtocol.WL_KEYBOARD_EV_MODIFIERS -> {
                if (xkb != null) xkb.updateMask(e.i(1), e.i(2), e.i(3), e.i(4));
            }
            case WlProtocol.WL_KEYBOARD_EV_REPEAT_INFO -> {
                repeatRate = Math.max(0, e.i(0));
                repeatDelay = Math.max(0, e.i(1));
            }
            default -> {
            }
        }
    }

    /** コンポジタが渡した配列（ファイル記述子の写し。受け取った側が閉じる）を読む。 */
    private void keymap(int format, int fd, int size) {
        OwnedResources given = new OwnedResources();
        given.own(() -> handles.closeDescriptor(fd));
        try {
            long at = format != WlProtocol.WL_KEYBOARD_KEYMAP_FORMAT_XKB_V1 || size <= 0 ? 0L : handles.map(fd, size, false);
            if (at != 0L) {
                given.own(() -> handles.unmap(at, size));
                useKeymap(Xkb.fromString(handles, MemorySegment.ofAddress(at).reinterpret(size).getString(0)));
            }
        } catch (RuntimeException | Error e) {
            given.closeAfter(e);
            throw e;
        }
        given.close();
    }

    /** 配列を替える（試験は名前から作った配列を渡す）。{@code next} の持ち主になる。 */
    void useKeymap(Xkb next) {
        Xkb old = xkb;
        xkb = mine.own(next);
        names = next.names();
        mine.release(old);
    }

    /** 印字キーの名前の表（配列が届く前は null を返す表）。 */
    java.util.function.IntFunction<String> keyNames() {
        return code -> names.apply(code); // 窓のスレッドが替えた表を論理のスレッドが読む
    }

    private void key(int evdev, boolean down) {
        WaylandWindow w = keyboardFocus;
        if (w == null) return;
        int key = WaylandKeys.toKey(evdev);
        int mods = xkb != null ? xkb.mods() : 0;
        if (key >= 0) w.events().key(key, mods, down);
        if (!down) {
            if (evdev == repeatKey) repeatKey = -1;
            return;
        }
        character(w, evdev);
        if (repeatRate > 0 && xkb != null && xkb.repeats(evdev)) {
            repeatKey = evdev;
            repeatAt = clock.getAsLong() + repeatDelay * 1_000_000L;
        }
    }

    private void character(WaylandWindow w, int evdev) {
        int cp = xkb != null ? xkb.codePoint(evdev) : 0;
        if (cp >= 0x20 && cp != 0x7F) w.events().character(cp); // 制御文字（Enter・Tab・Backspace・Ctrl+英字）はキーで届く
    }

    /** 押しっぱなしの繰り返しの時刻が来ていれば送る（遅れて呼ばれても 1 度だけ）。 */
    void repeat() {
        WaylandWindow w = keyboardFocus;
        if (repeatKey < 0 || w == null) return;
        long now = clock.getAsLong();
        if (now < repeatAt) return;
        int key = WaylandKeys.toKey(repeatKey);
        if (key >= 0) w.events().key(key, xkb != null ? xkb.mods() : 0, true);
        character(w, repeatKey);
        long interval = 1_000_000_000L / Math.max(1, repeatRate);
        repeatAt = Math.max(repeatAt + interval, now + interval / 2);
    }

    /** 次の繰り返しまでの ms（繰り返していなければ {@code Long.MAX_VALUE}）。 */
    long untilRepeatMs() {
        if (repeatKey < 0 || keyboardFocus == null) return Long.MAX_VALUE;
        return Math.max(0, (repeatAt - clock.getAsLong() + 999_999) / 1_000_000L);
    }

    /** 窓が閉じる: その窓へ向けていた入力を外す。 */
    void windowClosed(WaylandWindow w) {
        if (pointerFocus == w) pointerFocus = null;
        if (keyboardFocus == w) {
            keyboardFocus = null;
            repeatKey = -1;
        }
        if (locked == w) unlock();
    }

    /** 入力の物と配列を返す（窓は先に閉じている）。 */
    @Override
    public void close() {
        pointer = keyboard = 0L;
        cursors = null;
        pointerFocus = keyboardFocus = locked = null;
        repeatKey = -1;
        xkb = null;
        mine.close();
    }
}
