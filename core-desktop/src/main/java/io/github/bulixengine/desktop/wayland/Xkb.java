package io.github.bulixengine.desktop.wayland;
import io.github.bulixengine.platform.window.KeyCodes;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;


import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.function.IntFunction;

/**
 * キーボードの配列（{@code libxkbcommon}。FFM。計画書 §3.8 M6j）: コンポジタが {@code wl_keyboard.keymap} で渡す配列を読み、押したキーの
 * 文字・修飾キー・押しっぱなしで繰り返すか・印字キーの名前を答える。1 つの配列と、修飾キーを追う状態を持つ。窓の系のスレッドだけが触る。
 */
final class Xkb implements AutoCloseable {
    private static final SymbolLookup LIB = SymbolLookup.libraryLookup("libxkbcommon.so.0", Arena.global());

    private static MethodHandle fn(String name, FunctionDescriptor d) {
        return Wl.fn(LIB, name, d);
    }

    private static final MethodHandle xkb_context_new = fn("xkb_context_new", Wl.j(JAVA_INT));
    private static final MethodHandle xkb_context_unref = fn("xkb_context_unref", Wl.v(JAVA_LONG));
    private static final MethodHandle xkb_keymap_new_from_string = fn("xkb_keymap_new_from_string", Wl.j(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT));
    private static final MethodHandle xkb_keymap_new_from_names = fn("xkb_keymap_new_from_names", Wl.j(JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle xkb_keymap_unref = fn("xkb_keymap_unref", Wl.v(JAVA_LONG));
    private static final MethodHandle xkb_keymap_key_repeats = fn("xkb_keymap_key_repeats", Wl.i(JAVA_LONG, JAVA_INT));
    private static final MethodHandle xkb_keymap_mod_get_index = fn("xkb_keymap_mod_get_index", Wl.i(JAVA_LONG, JAVA_LONG));
    private static final MethodHandle xkb_state_new = fn("xkb_state_new", Wl.j(JAVA_LONG));
    private static final MethodHandle xkb_state_unref = fn("xkb_state_unref", Wl.v(JAVA_LONG));
    private static final MethodHandle xkb_state_update_mask = fn("xkb_state_update_mask",
            Wl.i(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle xkb_state_key_get_utf32 = fn("xkb_state_key_get_utf32", Wl.i(JAVA_LONG, JAVA_INT));
    private static final MethodHandle xkb_state_mod_index_is_active = fn("xkb_state_mod_index_is_active", Wl.i(JAVA_LONG, JAVA_INT, JAVA_INT));

    private static final int KEYMAP_FORMAT_TEXT_V1 = 1, STATE_MODS_EFFECTIVE = 1 << 3;
    /** evdev の番号と xkb のキーの番号の差（X の名残）。 */
    private static final int EVDEV_OFFSET = 8;

    private final long context, keymap, state;
    private final int shift, control, alt, superMod;
    private final IntFunction<String> names;
    private boolean closed;

    private Xkb(long context, long keymap) {
        this.context = context;
        this.keymap = keymap;
        try {
            this.state = (long) xkb_state_new.invokeExact(keymap);
            if (state == 0L) throw new IllegalStateException("xkb の状態を作れない");
            this.shift = modIndex("Shift");
            this.control = modIndex("Control");
            this.alt = modIndex("Mod1");
            this.superMod = modIndex("Mod4");
        } catch (Throwable t) {
            free(context, keymap, 0L);
            throw Wl.rethrow(t);
        }
        this.names = printableNames();
    }

    /** コンポジタが渡した配列（XKB の文字の形）から作る。 */
    static Xkb fromString(String keymapText) {
        long ctx = newContext();
        try (Arena a = Arena.ofConfined()) {
            long km = (long) xkb_keymap_new_from_string.invokeExact(ctx, a.allocateFrom(keymapText).address(), KEYMAP_FORMAT_TEXT_V1, 0);
            if (km == 0L) throw new IllegalArgumentException("キーボードの配列を読めない");
            return new Xkb(ctx, km);
        } catch (Throwable t) {
            free(ctx, 0L, 0L);
            throw Wl.rethrow(t);
        }
    }

    /** 配列の名前（例 {@code us}・{@code jp}）から作る（試験と、配列を渡さないコンポジタ）。 */
    static Xkb fromLayout(String layout) {
        long ctx = newContext();
        try (Arena a = Arena.ofConfined()) {
            MemorySegment names = a.allocate(40, 8); // struct xkb_rule_names { rules, model, layout, variant, options }
            names.set(JAVA_LONG, 16, a.allocateFrom(layout).address());
            long km = (long) xkb_keymap_new_from_names.invokeExact(ctx, names.address(), 0);
            if (km == 0L) throw new IllegalArgumentException("キーボードの配列 " + layout + " を作れない");
            return new Xkb(ctx, km);
        } catch (Throwable t) {
            free(ctx, 0L, 0L);
            throw Wl.rethrow(t);
        }
    }

    private static long newContext() {
        try {
            long ctx = (long) xkb_context_new.invokeExact(0);
            if (ctx == 0L) throw new IllegalStateException("xkb の文脈を作れない");
            return ctx;
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    private int modIndex(String name) throws Throwable {
        try (Arena a = Arena.ofConfined()) {
            return (int) xkb_keymap_mod_get_index.invokeExact(keymap, a.allocateFrom(name).address());
        }
    }

    /** {@code wl_keyboard.modifiers} を写す。 */
    void updateMask(int depressed, int latched, int locked, int group) {
        try {
            int changed = (int) xkb_state_update_mask.invokeExact(state, depressed, latched, locked, 0, 0, group);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 今の修飾キー（{@link KeyCodes#MOD_SHIFT} ほかの和）。 */
    int mods() {
        return (active(shift) ? KeyCodes.MOD_SHIFT : 0) | (active(control) ? KeyCodes.MOD_CONTROL : 0)
                | (active(alt) ? KeyCodes.MOD_ALT : 0) | (active(superMod) ? KeyCodes.MOD_SUPER : 0);
    }

    private boolean active(int index) {
        if (index < 0) return false;
        try {
            return (int) xkb_state_mod_index_is_active.invokeExact(state, index, STATE_MODS_EFFECTIVE) > 0;
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** evdev の番号のキーが今の修飾で打つ文字（無ければ 0）。 */
    int codePoint(int evdev) {
        try {
            return (int) xkb_state_key_get_utf32.invokeExact(state, evdev + EVDEV_OFFSET);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 押しっぱなしで繰り返すキーか（修飾キーは繰り返さない）。 */
    boolean repeats(int evdev) {
        try {
            return (int) xkb_keymap_key_repeats.invokeExact(keymap, evdev + EVDEV_OFFSET) != 0;
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    /** 印字キーの表示名の不変の表（修飾なしで打つ文字。論理のスレッドから読んでよい）。 */
    IntFunction<String> names() {
        return names;
    }

    private IntFunction<String> printableNames() {
        String[] table = new String[349];
        long clean;
        try {
            clean = (long) xkb_state_new.invokeExact(keymap); // 修飾なしの状態で引く
            try {
                for (int key = 0; key < table.length; key++) {
                    if (!WaylandKeys.printable(key)) continue;
                    int evdev = WaylandKeys.toEvdev(key);
                    if (evdev < 0) continue;
                    int cp = (int) xkb_state_key_get_utf32.invokeExact(clean, evdev + EVDEV_OFFSET);
                    if (cp >= 0x20 && cp != 0x7F) table[key] = new String(Character.toChars(cp));
                }
            } finally {
                xkb_state_unref.invokeExact(clean);
            }
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
        return code -> code >= 0 && code < table.length ? table[code] : null;
    }

    private static void free(long context, long keymap, long state) {
        try {
            if (state != 0L) xkb_state_unref.invokeExact(state);
            if (keymap != 0L) xkb_keymap_unref.invokeExact(keymap);
            if (context != 0L) xkb_context_unref.invokeExact(context);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        free(context, keymap, state);
    }
}
