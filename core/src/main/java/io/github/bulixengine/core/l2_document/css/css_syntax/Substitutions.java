package io.github.bulixengine.core.l2_document.css.css_syntax;

/**
 * 算出のときに置き換える関数（{@code var()}・{@code env()}・{@code attr()}）を値が含むかの判定（BX-317A）。含む値は置き換えるまで
 * 文法に合うか分からないので、解析のときには受け取る（CSS Variables 1 §3・CSS Environment Variables 1 §3）。
 *
 * <p>関数名は ASCII の大文字小文字を区別しない（{@code VAR(--x)} も参照。CSS Syntax 3 §4.3.4）。以前は {@code "var("} の
 * 部分文字列だけを見ていたので、大文字の参照を普通の値として読んで捨てていた。</p>
 */
public final class Substitutions {
    private Substitutions() {}

    /** 値が {@code var(} / {@code env(} / {@code attr(} を含むか（大文字小文字を区別しない）。null は偽。 */
    public static boolean pending(String value) {
        return value != null && (indexOf(value, "var", 0) >= 0 || indexOf(value, "env", 0) >= 0 || indexOf(value, "attr", 0) >= 0);
    }

    /** 値が要素ごとに置き換える {@code var(} か {@code env(} を含むか（大文字小文字を区別しない。{@code VarResolver} が解く）。 */
    public static boolean resolvable(String value) {
        return value != null && (indexOf(value, "var", 0) >= 0 || indexOf(value, "env", 0) >= 0);
    }

    /**
     * {@code from} 以降で、関数 {@code name(}（大文字小文字を区別しない）が始まる位置。識別子の途中（{@code --my-var(} など）は除く。
     * 無ければ -1。
     */
    public static int indexOf(String s, String name, int from) {
        int n = name.length();
        for (int i = s.indexOf('(', from + n); i >= 0; i = s.indexOf('(', i + 1)) {
            int start = i - n;
            if (start < from || !s.regionMatches(true, start, name, 0, n)) continue;
            if (start > 0) {
                char prev = s.charAt(start - 1);
                if (Character.isLetterOrDigit(prev) || prev == '-' || prev == '_' || prev == '\\') continue;
            }
            return start;
        }
        return -1;
    }
}
