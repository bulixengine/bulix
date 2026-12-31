package io.github.bulixengine.core.l5_host.live_view;

/**
 * 画面更新の要求の段階（BX-003）。入口は変更台帳 1 本（BX-188）で、段階はフレームを予約する強さだけを表す。
 * {@link #REPAINT}・{@link #RESTYLE} は台帳に載った変化を増分で反映し、{@link #REPOSITION} はスクロール量だけの変化（中身の節を動かして
 * 済ませられるか先に試す）、{@link #RELAYOUT} は前回の木と記憶を捨てて全体を作り直す（台帳に載らない全体の変化）。
 */
public enum InvalidationLevel {
    NONE,
    REPAINT,
    REPOSITION,
    RESTYLE,
    RELAYOUT
}
