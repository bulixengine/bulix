package io.github.bulixengine.core.l2_document.css.keyword_types;

/**
 * 揃えの {@code <overflow-position>}（CSS Box Alignment 3 §4.4）: 修飾なし・{@code safe}・{@code unsafe}。算出値に残し（BX-325 ③。以前は
 * {@code safe} だけを {@code justify-content}・{@code align-content} で真偽値に持ち、{@code unsafe} と自分・項目の揃えの修飾を落とした）、
 * レイアウトは {@link #SAFE} で溢れる揃えを始まりへ寄せる。
 */
public enum OverflowPosition {
    NONE(""), SAFE("safe "), UNSAFE("unsafe ");

    private final String prefix;

    OverflowPosition(String prefix) {
        this.prefix = prefix;
    }

    /** 値の前に書く語（空白込み。修飾なしは空）。 */
    public String prefix() {
        return prefix;
    }
}
