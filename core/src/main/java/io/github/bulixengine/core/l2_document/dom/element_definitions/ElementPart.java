package io.github.bulixengine.core.l2_document.dom.element_definitions;

/** 見た目の部品（描画が部品の関数を引く鍵。部品の関数は原始的な描画命令だけを出す）。 */
public enum ElementPart {
    NONE,
    /** 画像・動画・音声とホストの画像（{@code img}・{@code video}・{@code audio}）。 */
    MEDIA,
    /** 数値の表示部品（{@code progress}・{@code meter}）。 */
    GAUGE,
    SVG,
    CANVAS,
    SELECT,
    /** {@code input}（型と {@code appearance} で描き分ける）。 */
    INPUT,
    /** {@code fieldset}（描画される {@code legend} の所で枠を切る）。 */
    FIELDSET,
    /** 3D の場面とホストの場面。 */
    SCENE
}
