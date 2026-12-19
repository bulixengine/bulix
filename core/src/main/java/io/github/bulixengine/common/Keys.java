package io.github.bulixengine.common;

import java.util.function.IntFunction;

/**
 * 入力キーと修飾キーの、ウィンドウ API に依存しない定数。
 *
 * <p>値は GLFW / USB HID 風の事実上の標準（英字・数字は ASCII の大文字、特殊キーは 256 以降、修飾は 1 / 2 / 4 / 8 のビット）に
 * 意図して揃えてある。GLFW を使うウィンドウ（OpenGL でも Vulkan でも）は受け取ったコードをそのまま渡せ、
 * それ以外の環境（Swing・SDL・ゲームエンジン）はこの表へ変換して {@code StandaloneHost.keyDown} に渡す。
 * コア（L0）は GLFW を import しない。</p>
 */
public final class Keys {
    private Keys() {}

    public static final int SPACE = 32;
    public static final int A = 65, C = 67, V = 86, X = 88;
    public static final int ESCAPE = 256, ENTER = 257, TAB = 258, BACKSPACE = 259, DELETE = 261;
    public static final int RIGHT = 262, LEFT = 263, DOWN = 264, UP = 265;
    public static final int PAGE_UP = 266, PAGE_DOWN = 267, HOME = 268, END = 269;
    public static final int KP_ENTER = 335;
    public static final int F12 = 301;

    public static final int MOD_SHIFT = 1, MOD_CONTROL = 2, MOD_ALT = 4, MOD_SUPER = 8;

    /** キーコードの DOM の {@code key}。印字キーは {@code printableNames} に聞き、無ければ {@code Unidentified}。 */
    public static String domKey(int keyCode, IntFunction<String> printableNames) {
        return switch (keyCode) {
            case ENTER, KP_ENTER -> "Enter";
            case ESCAPE -> "Escape";
            case BACKSPACE -> "Backspace";
            case TAB -> "Tab";
            case SPACE -> " ";
            case UP -> "ArrowUp"; case DOWN -> "ArrowDown";
            case LEFT -> "ArrowLeft"; case RIGHT -> "ArrowRight";
            case PAGE_UP -> "PageUp"; case PAGE_DOWN -> "PageDown";
            case HOME -> "Home"; case END -> "End";
            case DELETE -> "Delete";
            default -> { String name = printableNames.apply(keyCode); yield (name != null && !name.isEmpty()) ? name : "Unidentified"; }
        };
    }

    /** キーコードの DOM の {@code code}（UI Events KeyboardEvent code の値。配列に依らない物理の位置の名前。知らないキーは {@code Unidentified}）。 */
    public static String domCode(int keyCode) {
        if (keyCode >= 'A' && keyCode <= 'Z') return "Key" + (char) keyCode;
        if (keyCode >= '0' && keyCode <= '9') return "Digit" + (char) keyCode;
        if (keyCode >= 290 && keyCode <= 314) return "F" + (keyCode - 289);
        if (keyCode >= 320 && keyCode <= 329) return "Numpad" + (keyCode - 320);
        return switch (keyCode) {
            case ENTER -> "Enter"; case KP_ENTER -> "NumpadEnter";
            case ESCAPE -> "Escape"; case BACKSPACE -> "Backspace";
            case TAB -> "Tab"; case SPACE -> "Space";
            case UP -> "ArrowUp"; case DOWN -> "ArrowDown";
            case LEFT -> "ArrowLeft"; case RIGHT -> "ArrowRight";
            case PAGE_UP -> "PageUp"; case PAGE_DOWN -> "PageDown";
            case HOME -> "Home"; case END -> "End";
            case DELETE -> "Delete"; case 260 -> "Insert";
            case 39 -> "Quote"; case 44 -> "Comma"; case 45 -> "Minus"; case 46 -> "Period"; case 47 -> "Slash";
            case 59 -> "Semicolon"; case 61 -> "Equal"; case 91 -> "BracketLeft"; case 92 -> "Backslash";
            case 93 -> "BracketRight"; case 96 -> "Backquote";
            case 280 -> "CapsLock"; case 281 -> "ScrollLock"; case 282 -> "NumLock"; case 283 -> "PrintScreen"; case 284 -> "Pause";
            case 330 -> "NumpadDecimal"; case 331 -> "NumpadDivide"; case 332 -> "NumpadMultiply";
            case 333 -> "NumpadSubtract"; case 334 -> "NumpadAdd"; case 336 -> "NumpadEqual";
            case 340 -> "ShiftLeft"; case 341 -> "ControlLeft"; case 342 -> "AltLeft"; case 343 -> "MetaLeft";
            case 344 -> "ShiftRight"; case 345 -> "ControlRight"; case 346 -> "AltRight"; case 347 -> "MetaRight";
            case 348 -> "ContextMenu";
            default -> "Unidentified";
        };
    }

    /** 物理の位置の名前 {@code code} の DOM の {@code location}（UI Events §5.6）。 */
    public static int domLocation(String code) {
        if (code.startsWith("Numpad")) return 3;
        if (code.endsWith("Left") && !code.startsWith("Arrow") && !code.startsWith("Bracket")) return 1;
        if (code.endsWith("Right") && !code.startsWith("Arrow") && !code.startsWith("Bracket")) return 2;
        return 0;
    }

    /** {@link #domCode} の逆引き（名前から最初のキーコード。表は変わらない）。 */
    private static final java.util.Map<String, Integer> CODES;
    static {
        java.util.Map<String, Integer> m = new java.util.HashMap<>();
        for (int k = 1; k < 400; k++) {
            String c = domCode(k);
            if (!c.equals("Unidentified")) m.putIfAbsent(c, k);
        }
        CODES = java.util.Map.copyOf(m);
    }

    /**
     * DOM の {@code key}・{@code code} の名前から、既定動作の判定に使うキーコード（公開の {@code View#input} の入力。M6f-4B）。英字・数字・
     * 空白の 1 文字は配列で決まる {@code key} から（Ctrl+C などの近道は配列の文字で決まる）、名前のあるキー（{@code Enter}・{@code ArrowUp} ほか）は
     * {@code key} から、ほかは物理の位置 {@code code} から。分からなければ 0（既定動作の無いキー）。
     */
    public static int fromDom(String key, String code) {
        if (key.length() == 1) {
            char ch = key.charAt(0);
            if (ch >= 'a' && ch <= 'z') return ch - 'a' + 'A';
            if ((ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')) return ch;
            if (ch == ' ') return SPACE;
        }
        int named = switch (key) {
            case "Enter" -> "NumpadEnter".equals(code) ? KP_ENTER : ENTER;
            case "Escape" -> ESCAPE;
            case "Backspace" -> BACKSPACE;
            case "Tab" -> TAB;
            case "Delete" -> DELETE;
            case "ArrowUp" -> UP;
            case "ArrowDown" -> DOWN;
            case "ArrowLeft" -> LEFT;
            case "ArrowRight" -> RIGHT;
            case "PageUp" -> PAGE_UP;
            case "PageDown" -> PAGE_DOWN;
            case "Home" -> HOME;
            case "End" -> END;
            default -> 0;
        };
        if (named != 0) return named;
        if (key.length() > 1 && key.charAt(0) == 'F') {
            try {
                int n = Integer.parseInt(key.substring(1));
                if (n >= 1 && n <= 25) return 289 + n;
            } catch (NumberFormatException ignored) {
                // F で始まる別の名前
            }
        }
        Integer k = CODES.get(code);
        return k != null ? k : 0;
    }

    /** キーコードの DOM の {@code location}（UI Events §5.6: 0 標準・1 左・2 右・3 テンキー）。 */
    public static int domLocation(int keyCode) {
        if (keyCode >= 320 && keyCode <= 336) return 3;
        if (keyCode >= 340 && keyCode <= 343) return 1;
        if (keyCode >= 344 && keyCode <= 347) return 2;
        return 0;
    }
}
