package io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter;

import java.util.Locale;
import java.util.Set;

/**
 * {@code will-change}（CSS Will Change 1。BX-297。計画書 §3.5d）の構文と、挙げた名前が求める効果。値は {@code auto} か、
 * {@code <animateable-feature>}（{@code scroll-position} | {@code contents} | {@code <custom-ident>}）のコンマ区切りの列。
 * {@code <custom-ident>} は CSS 全域のキーワード・{@code default}・{@code will-change}・{@code none}・{@code all} を除く。
 * 算出値は書いた名前の列（大文字小文字も保つ）。
 *
 * <p>効果（§3.1）: 挙げたプロパティが初期値でない値を取ると重ねの文脈を作るなら重ねの文脈を作り（{@link #STACKING}。{@code z-index} は
 * 位置指定の箱か flex・grid の項目でだけ {@link #Z_INDEX}）、流れの外の子孫の包含ブロックを作るなら包含ブロックを作る（{@code fixed} と
 * {@code absolute} の両方は {@link #CONTAINS_FIXED}、{@code absolute} だけは {@link #CONTAINS_ABSOLUTE}）。ほかの描く結果は変えない。
 * 描画器は {@code transform}・{@code opacity} の系の名前（{@link #COMPOSITE}）を層にする理由に使う（Chrome と同じく補間が無くても層に
 * する）。プロパティの名前は ASCII の大文字小文字を区別しない。</p>
 */
public final class WillChange {
    /** 重ねの文脈を作る。 */
    public static final int STACKING = 1;
    /** 位置指定の箱か flex・grid の項目なら重ねの文脈を作る（{@code z-index}）。 */
    public static final int Z_INDEX = 2;
    /** {@code fixed} と {@code absolute} の子孫の包含ブロックを作る。 */
    public static final int CONTAINS_FIXED = 4;
    /** {@code absolute} の子孫の包含ブロックを作る（{@code position}）。 */
    public static final int CONTAINS_ABSOLUTE = 8;
    /** 変形・不透明度を変える印（描画器が層にする理由。BX-297）。 */
    public static final int COMPOSITE = 16;

    /** 背景のフィルターが読む範囲の根を作る（Filter Effects 2 §2.1 の Backdrop Root。変形・{@code isolation} は作らない）。 */
    public static final int BACKDROP_ROOT = 32;

    private static final Set<String> EXCLUDED = Set.of("initial", "inherit", "unset", "revert", "revert-layer", "revert-rule", "default",
            "will-change", "none", "all", "auto");
    private static final Set<String> TRANSFORMS = Set.of("transform", "translate", "rotate", "scale");
    /** 重ねの文脈も包含ブロックも作る名前（変形の系・遠近・フィルター・containment・モーションの道）。 */
    private static final Set<String> CONTAINERS = Set.of("perspective", "-webkit-perspective", "transform-style", "filter",
            "backdrop-filter", "-webkit-backdrop-filter", "contain", "offset-path");
    /** 重ねの文脈だけを作る名前。 */
    private static final Set<String> STACKERS = Set.of("opacity", "clip-path", "-webkit-clip-path", "mask", "mask-image", "-webkit-mask",
            "-webkit-mask-image", "mask-border", "isolation", "mix-blend-mode", "view-transition-name");

    /** {@link #BACKDROP_ROOT} を作る名前（初期値でない値が層へまとめて描く効果）。 */
    private static final Set<String> BACKDROP_ROOTS = Set.of("opacity", "filter", "backdrop-filter", "-webkit-backdrop-filter", "clip-path",
            "-webkit-clip-path", "mask", "mask-image", "-webkit-mask", "-webkit-mask-image", "mask-border", "mix-blend-mode");

    private WillChange() {
    }

    /** 値 {@code value}（CSS 全域のキーワードと {@code var()} は呼び手が先に受け取る）が構文に合うか。 */
    public static boolean accepts(String value) {
        String v = value.trim();
        if (v.equalsIgnoreCase("auto")) return true;
        if (v.isEmpty()) return false;
        int start = 0;
        while (true) {
            int comma = v.indexOf(',', start);
            String item = (comma < 0 ? v.substring(start) : v.substring(start, comma)).trim();
            if (!ident(item) || EXCLUDED.contains(item.toLowerCase(Locale.ROOT))) return false;
            if (comma < 0) return true;
            start = comma + 1;
        }
    }

    /** 受け取った値の算出値（名前をコンマと空白 1 つで区切る。{@code auto} は小文字）。 */
    public static String normalize(String value) {
        String v = value.trim();
        if (v.equalsIgnoreCase("auto")) return "auto";
        StringBuilder out = new StringBuilder(v.length());
        for (String item : v.split(",")) {
            if (!out.isEmpty()) out.append(", ");
            out.append(item.trim());
        }
        return out.toString();
    }

    /** 算出値 {@code value}（null・{@code auto} は 0）が求める効果の印（{@link #STACKING} ほかの和）。 */
    public static int bits(String value) {
        if (value == null || value.isEmpty() || value.equals("auto")) return 0;
        int bits = 0;
        for (String item : value.split(",")) {
            String n = item.trim().toLowerCase(Locale.ROOT);
            if (BACKDROP_ROOTS.contains(n)) bits |= BACKDROP_ROOT;
            if (TRANSFORMS.contains(n)) bits |= STACKING | CONTAINS_FIXED | COMPOSITE;
            else if (n.equals("opacity")) bits |= STACKING | COMPOSITE;
            else if (CONTAINERS.contains(n)) bits |= STACKING | CONTAINS_FIXED;
            else if (STACKERS.contains(n)) bits |= STACKING;
            else if (n.equals("position")) bits |= STACKING | CONTAINS_ABSOLUTE;
            else if (n.equals("z-index")) bits |= Z_INDEX;
        }
        return bits;
    }

    /** {@code s} が 1 つの識別子か（CSS Syntax 3 の ident。逃がし文字は使わない名前だけ）。 */
    private static boolean ident(String s) {
        int n = s.length(), i = 0;
        if (n == 0) return false;
        if (s.charAt(0) == '-') {
            i = 1;
            if (n == 1) return false;
            if (s.charAt(1) == '-') return n > 2 && rest(s, 2);
        }
        char c = s.charAt(i);
        if (!(Character.isLetter(c) || c == '_' || c > 0x7F)) return false;
        return rest(s, i + 1);
    }

    private static boolean rest(String s, int from) {
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c > 0x7F)) return false;
        }
        return true;
    }
}
