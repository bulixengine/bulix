package io.github.bulixengine.core.l2_document.dom.element_definitions;

/** フォームの部品の種類（送信・検証・値・キャレット・チェック）。 */
public enum ControlKind {
    NONE,
    /** {@code button} 要素（送信・検証の対象で、値は持たない）。 */
    BUTTON,
    /** キャレットを持つ 1 行の入力（{@code type} が text・search・url・email・tel・number か省略）。 */
    TEXT,
    /** 値を伏せて見せる、キャレットを持つ 1 行の入力（{@code type=password}。BX-410）。 */
    PASSWORD,
    TEXTAREA,
    SELECT,
    CHECKBOX,
    RADIO,
    RANGE,
    COLOR,
    HIDDEN,
    /** 他の {@code input}（submit・reset・button・image・file・日付ほか、読めない型）。 */
    OTHER
}
