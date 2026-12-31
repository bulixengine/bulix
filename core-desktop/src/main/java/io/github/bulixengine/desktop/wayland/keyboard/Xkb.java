package io.github.bulixengine.desktop.wayland.keyboard;
import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.KeyCodes;



import java.util.function.IntFunction;
import java.util.function.LongUnaryOperator;

/**
 * キーボードの配列（{@code libxkbcommon}。FFM。計画書 §3.8 BX-258）: コンポジタが {@code wl_keyboard.keymap} で渡す配列を読み、押したキーの
 * 文字・修飾キー・押しっぱなしで繰り返すか・印字キーの名前を答える。1 つの配列と、修飾キーを追う状態を持つ。窓の系のスレッドだけが触る。
 */
public final class Xkb implements AutoCloseable {
    /** evdev の番号と xkb のキーの番号の差（X の名残）。 */
    private static final int EVDEV_OFFSET = 8;

    private final WaylandHandles handles;
    private final OwnedResources mine = new OwnedResources();
    private final long keymap, state;
    private final int shift, control, alt, superMod;
    private final IntFunction<String> names;

    /** {@code read} が文脈から読む配列（読めなければ 0 を返し、{@code wrong} と言って投げる）。 */
    private Xkb(WaylandHandles handles, LongUnaryOperator read, String wrong) {
        this.handles = handles;
        try {
            long context = handles.newKeyContext();
            if (context == 0L) throw new IllegalStateException("xkb の文脈を作れない");
            mine.own(() -> handles.freeKeyContext(context));
            long k = keymap = read.applyAsLong(context);
            if (k == 0L) throw new IllegalArgumentException(wrong);
            mine.own(() -> handles.freeKeymap(k));
            this.state = newState(mine);
            this.shift = handles.modIndex(k, "Shift");
            this.control = handles.modIndex(k, "Control");
            this.alt = handles.modIndex(k, "Mod1");
            this.superMod = handles.modIndex(k, "Mod4");
            this.names = printableNames();
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** コンポジタが渡した配列（XKB の文字の形）から作る。 */
    public static Xkb fromString(WaylandHandles handles, String keymapText) {
        return new Xkb(handles, context -> handles.newKeymap(context, keymapText), "キーボードの配列を読めない");
    }

    /** 配列の名前（例 {@code us}・{@code jp}）から作る（試験と、配列を渡さないコンポジタ）。 */
    public static Xkb fromLayout(WaylandHandles handles, String layout) {
        return new Xkb(handles, context -> handles.newKeymapOfLayout(context, layout), "キーボードの配列 " + layout + " を作れない");
    }

    /** 修飾なしの状態。{@code owner} が消す。 */
    private long newState(OwnedResources owner) {
        long s = handles.newKeyState(keymap);
        if (s == 0L) throw new IllegalStateException("xkb の状態を作れない");
        owner.own(() -> handles.freeKeyState(s));
        return s;
    }

    /** {@code wl_keyboard.modifiers} を写す。 */
    public void updateMask(int depressed, int latched, int locked, int group) {
        handles.updateMods(state, depressed, latched, locked, group);
    }

    /** 今の修飾キー（{@link KeyCodes#MOD_SHIFT} ほかの和）。 */
    public int mods() {
        return (active(shift) ? KeyCodes.MOD_SHIFT : 0) | (active(control) ? KeyCodes.MOD_CONTROL : 0)
                | (active(alt) ? KeyCodes.MOD_ALT : 0) | (active(superMod) ? KeyCodes.MOD_SUPER : 0);
    }

    private boolean active(int index) {
        return index >= 0 && handles.modActive(state, index);
    }

    /** evdev の番号のキーが今の修飾で打つ文字（無ければ 0）。 */
    public int codePoint(int evdev) {
        return handles.codePoint(state, evdev + EVDEV_OFFSET);
    }

    /** 押しっぱなしで繰り返すキーか（修飾キーは繰り返さない）。 */
    public boolean repeats(int evdev) {
        return handles.keyRepeats(keymap, evdev + EVDEV_OFFSET);
    }

    /** 印字キーの表示名の不変の表（修飾なしで打つ文字。論理のスレッドから読んでよい）。 */
    public IntFunction<String> names() {
        return names;
    }

    private IntFunction<String> printableNames() {
        String[] table = new String[349];
        OwnedResources temporary = new OwnedResources();
        try {
            long clean = newState(temporary); // 修飾なしの状態で引く
            for (int key = 0; key < table.length; key++) {
                if (!WaylandKeys.printable(key)) continue;
                int evdev = WaylandKeys.toEvdev(key);
                if (evdev < 0) continue;
                int cp = handles.codePoint(clean, evdev + EVDEV_OFFSET);
                if (cp >= 0x20 && cp != 0x7F) table[key] = new String(Character.toChars(cp));
            }
        } catch (RuntimeException | Error e) {
            temporary.closeAfter(e);
            throw e;
        }
        temporary.close();
        return code -> code >= 0 && code < table.length ? table[code] : null;
    }

    @Override
    public void close() {
        mine.close();
    }
}
