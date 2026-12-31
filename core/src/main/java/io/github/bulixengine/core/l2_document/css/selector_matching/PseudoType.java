package io.github.bulixengine.core.l2_document.css.selector_matching;

import java.util.List;

/**
 * 要素に付く疑似要素。{@code BEFORE} / {@code AFTER} は箱を作り（{@link #GENERATED}）、
 * {@code MARKER} はリスト項目のマーカーの、{@code PLACEHOLDER} は入力欄のプレースホルダーの、
 * {@code SELECTION} は選択範囲の、見た目の規則を受け取る。
 */
public enum PseudoType {
    BEFORE, AFTER, MARKER, PLACEHOLDER, SELECTION, BACKDROP, FIRST_LINE, FIRST_LETTER,
    /** {@code ::before::marker}・{@code ::after::marker}（{@code list-item} の疑似要素のマーカー。CSS Pseudo 4 §4.1）。 */
    BEFORE_MARKER, AFTER_MARKER;

    public boolean marker() {
        return this == MARKER || this == BEFORE_MARKER || this == AFTER_MARKER;
    }

    /** 持ち主の子として箱を作る疑似要素（{@code content} が箱を生む）。 */
    public static final List<PseudoType> GENERATED = List.of(BEFORE, AFTER);

}
