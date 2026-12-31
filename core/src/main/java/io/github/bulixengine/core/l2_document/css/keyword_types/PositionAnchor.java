package io.github.bulixengine.core.l2_document.css.keyword_types;

/**
 * {@code position-anchor} の算出の値（BX-326 ④。以前は宣言の文字列のまま持ち、アンカーを探すたびに {@code auto} を照らしていた）。
 *
 * @param text 宣言の書き方（算出値の直列化）
 * @param name 既定のアンカーの名前（{@code --} で始まる。{@code auto} なら null）
 */
public record PositionAnchor(String text, String name) {
    /** {@code auto}（ポップオーバーの呼び出し元などの暗黙のアンカー）。 */
    public static final PositionAnchor AUTO = new PositionAnchor("auto", null);

    /** 値 {@code value}（文法で確かめた字句）。 */
    public static PositionAnchor parse(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        if (v.equalsIgnoreCase("auto")) return AUTO;
        return new PositionAnchor(v, v);
    }

    /** CSS の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }
}
