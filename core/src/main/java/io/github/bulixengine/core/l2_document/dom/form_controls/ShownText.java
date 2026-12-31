package io.github.bulixengine.core.l2_document.dom.form_controls;

/**
 * {@code <textarea>} に見えている文字（BX-345 ⑳）: 値の {@code [from, to)} を、変換中の未確定の文字 {@code composed} に替えたもの（変換中でなければ値のまま）。
 * 未確定の文字は値に入らないので、位置は値の中のもの（{@link #index}）と見えている文字の中のもの（{@link #shown(int)}）を写し合う。
 */
public record ShownText(String value, int from, int to, String composed) {
    /** 見えている文字列。 */
    public String text() {
        return composed.isEmpty() ? value : value.substring(0, from) + composed + value.substring(to);
    }

    /** 未確定の文字の、見えている文字の中の終わり（始まりは {@link #from}）。 */
    public int composedEnd() {
        return from + composed.length();
    }

    /** 値の位置 {@code index} の、見えている文字の中の位置（替えた範囲の中は、その始め）。 */
    public int shown(int index) {
        return composed.isEmpty() || index <= from ? index : index < to ? from : index - to + composedEnd();
    }

    /** 見えている文字の位置 {@code shown} の、値の中の位置（未確定の文字の中は、入る所の始め。値の終わりは越えない）。 */
    public int index(int shown) {
        int at = composed.isEmpty() || shown <= from ? shown : shown < composedEnd() ? from : shown - composedEnd() + to;
        return Math.min(at, value.length());
    }
}
